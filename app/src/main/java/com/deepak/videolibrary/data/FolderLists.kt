package com.deepak.videolibrary.data

import androidx.room.withTransaction
import com.skywing.api.FiledFilmEdit
import com.skywing.api.HiddenGroupEdit
import com.skywing.api.SharedEdits
import com.skywing.client.skywing.LocalFolder
import com.skywing.client.skywing.LocalFolders
import com.skywing.client.skywing.PathMapping
import com.skywing.client.skywing.toJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * The one place that reads and changes a library's Virtual folders and its Custom folders filled by hand (Phase 6C,
 * D-203, D-204). Every change of a folder, of a Custom folder made of a rule, of a hidden group and of a film's name runs
 * inside [change], also one that writes its own tables.
 *
 * @param old where an earlier version kept the lists.
 * @param scope where [later] runs: a change outlives the screen it was asked for on.
 * @param mapping how the library's paths are on its server; null without one, and then nothing is written down for it.
 * @param onQueued something waits for the server now.
 */
class FolderLists(
    private val db: LibraryDatabase,
    private val connectionKey: String,
    private val old: OldFolderLists,
    private val scope: CoroutineScope,
    private val mapping: () -> PathMapping? = { null },
    private val onQueued: () -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    private val person: String = ME,
) {
    private val dao get() = db.userFolders()

    /** Fair: who asked first is first. */
    private val turn = Mutex()

    /** The folders to show, in the order they were made. One whose outer folder isn't here yet is left out (D-207). */
    val virtual: Flow<List<VirtualSet>> = watch(::virtualSets)
    val custom: Flow<List<OwnFolder>> = watch(::ownFolders)

    suspend fun virtualNow(): List<VirtualSet> = virtualSets(now())
    suspend fun customNow(): List<OwnFolder> = ownFolders(now())

    /** The drive folders of everything the folders hold: the library has to cover them. For a single film, the folder it is in. */
    suspend fun roots(): List<String> =
        now().flatMap { folder -> folder.values(FOLDER) + folder.values(FILE).map { it.substringBeforeLast('/', "") } }.distinct()

    /**
     * Runs [block] as one step: everything it changes is saved, or nothing. What is different after it is written down for
     * the server in the same step, so nobody has to say what they changed (D-204). One inside another is part of that one.
     */
    suspend fun <T> change(block: suspend () -> T): T {
        if (currentCoroutineContext()[Changing]?.lists === this) return block()
        takeOver()
        val changing = Changing(this, mapping())
        val result = withContext(changing) {
            db.withTransaction {
                val rules = db.libraryState().savedCollections(connectionKey)
                val before = if (changing.mapping == null) null else shared() to hiddenGroups()
                val result = block()
                newRulesAreNewFolders(rules)
                if (changing.mapping != null && before != null) {
                    val at = clock()
                    val folders = LocalFolders(changing.mapping).edits(before.first, shared(), at)
                    folders.forEach { enqueue(changing, SharedEdits(folders = listOf(it))) }
                    val groups = hiddenGroups()
                    val edits = (groups - before.second).map { HiddenGroupEdit(it, true, at) } + (before.second - groups).map { HiddenGroupEdit(it, false, at) }
                    if (edits.isNotEmpty()) enqueue(changing, SharedEdits(groups = edits))
                }
                result
            }
        }
        if (changing.queued) onQueued()
        return result
    }

    /** Set while [change] runs, for what is asked for inside it. */
    private class Changing(val lists: FolderLists, val mapping: PathMapping?) : AbstractCoroutineContextElement(Changing) {
        var queued = false

        companion object Key : CoroutineContext.Key<Changing>
    }

    private suspend fun enqueue(changing: Changing, edits: SharedEdits) {
        dao.enqueue(SharedQueueEntity(person = person, edits = edits.toJson()))
        changing.queued = true
    }

    /**
     * What a Custom folder looks for never changes on the server (D-196). So one that was given another rule is a new folder
     * for the other devices, and the same card here (D-205). Without a server too: it may be attached again later.
     */
    private suspend fun newRulesAreNewFolders(before: List<MatchFolderEntity>) {
        fun MatchFolderEntity.rule() = Triple(term, sourcePath, includeSubfolders)
        val rules = before.associate { it.id to it.rule() }
        for (folder in db.libraryState().savedCollections(connectionKey)) {
            if (rules[folder.id].let { it != null && it != folder.rule() }) dao.setMatchSharedId(folder.id, UUID.randomUUID().toString())
        }
    }

    /** Every folder of both tables as all devices have it: by its shared id, also one that isn't shown yet. */
    internal suspend fun shared(): List<LocalFolder> {
        val hidden = db.libraryState().savedHidden(connectionKey).filter { it.kind == "MATCH" }.mapTo(HashSet()) { it.target }
        val rules = db.libraryState().savedCollections(connectionKey).map {
            LocalFolder(
                id = it.sharedId, kind = MATCH, name = it.name, text = it.term.takeIf { _ -> it.sourcePath == null }, source = it.sourcePath,
                subfolders = it.includeSubfolders, hidden = it.id.toString() in hidden,
            )
        }
        return dao.all(person).map { it.shared() } + rules
    }

    private suspend fun hiddenGroups(): Set<String> =
        db.libraryState().savedHidden(connectionKey).filter { it.kind == "GROUP" }.mapTo(LinkedHashSet()) { it.target }

    /** Changes the Virtual folders as they are by now. A folder that is left out goes with everything in it. */
    suspend fun changeVirtual(change: (List<VirtualSet>) -> List<VirtualSet>) = change {
        val mine = dao.all(person)
        write(VIRTUAL, mine, virtualSets(mine), change, VirtualSet::made)
    }

    suspend fun changeCustom(change: (List<OwnFolder>) -> List<OwnFolder>) = change {
        val mine = dao.all(person)
        write(CUSTOM, mine, ownFolders(mine), change, OwnFolder::made)
    }

    /**
     * Films filed by hand under [name], wherever they are shown. The server knows a film by its id: one without waits for
     * it ([filmIs]), but not one that is stored on the phone, which never gets one.
     */
    suspend fun file(paths: Collection<String>, name: String) = change {
        val films = paths.distinct().chunked(500).flatMap { db.dao().videosByPaths(it) }.filter { it.customGroup != name }
        films.map { it.relativePath }.chunked(500).forEach { db.dao().assignPaths(it, name) }
        val changing = currentCoroutineContext()[Changing]
        if (changing?.mapping != null) {
            val at = clock()
            films.mapNotNull { it.serverId }.map { FiledFilmEdit(it, name, at) }.chunked(MAX_FILED).forEach { enqueue(changing, SharedEdits(filed = it)) }
            dao.putWaiting(
                films.filter { it.serverId == null && !it.relativePath.startsWith(ON_THE_PHONE) }
                    .map { WaitingFilingEntity(person, fromServer = false, film = it.relativePath, name = name, at = at) },
            )
        }
    }

    /** The app moved or renamed [from] on the drive to [to]: the folders that hold it follow. */
    suspend fun moved(from: String, to: String) = change {
        for (folder in dao.all(person)) {
            for (what in listOf(FOLDER, FILE)) putEntries(folder, what, folder.values(what).map { movedPath(it, from, to) to null })
        }
        val waiting = dao.waitingFilings(person).filter { !it.fromServer && movedPath(it.film, from, to) != it.film }
        dao.removeWaiting(waiting)
        dao.putWaiting(waiting.map { it.copy(film = movedPath(it.film, from, to)) })
    }

    /**
     * Runs [task] after everything that was asked for before it, and also when the screen that asked is gone. A fault
     * comes out of the result's `await`.
     */
    fun <T> later(task: suspend () -> T): Deferred<T> = scope.async(start = CoroutineStart.UNDISPATCHED) {
        turn.withLock {
            try {
                task()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The class only: a message could hold a folder's name.
                android.util.Log.w("FolderLists", "A change failed: ${e.javaClass.simpleName}")
                throw e
            }
        }
    }

    private fun <T> watch(read: (List<UserFolder>) -> T): Flow<T> = flow {
        takeOver()
        emitAll(dao.watch(person).map(read))
    }.distinctUntilChanged()

    private suspend fun now(): List<UserFolder> {
        takeOver()
        return dao.all(person)
    }

    /**
     * The lists of an earlier version come over from the preferences, once and in one step: when it breaks off, nothing
     * is there and the next call does it again. No lock of its own: a scan asks for the folders inside its transaction.
     */
    internal suspend fun takeOver() {
        if (dao.state(person) != null) return
        db.withTransaction {
            if (dao.state(person) != null) return@withTransaction
            old.virtual()?.let { sets -> add(VIRTUAL, sets.map { it.made() }) }
            old.custom()?.let { folders -> add(CUSTOM, folders.map { it.made() }) }
            dao.putState(SharedStateEntity(person, cursor = null))
        }
    }

    /** Saves what [change] made of [shown], the folders of [kind] among [mine]; only what differs is written. */
    private suspend fun <T> write(kind: String, mine: List<UserFolder>, shown: List<T>, change: (List<T>) -> List<T>, made: T.() -> Made) {
        val before = shown.map { it.made() }.associateBy { it.id }
        val after = change(shown).map { it.made() }
        val rows = mine.filter { it.folder.kind == kind }
        val byId = rows.associateBy { it.folder.id }

        val gone = (before.keys - after.mapTo(HashSet()) { it.id }).mapTo(HashSet()) { byId.getValue(it).folder.sharedId }
        // What is in a folder goes with it, however deep, also what isn't shown yet.
        do {
            val inside = rows.filter { it.folder.parentSharedId in gone }.map { it.folder.sharedId }
        } while (gone.addAll(inside))
        rows.filter { it.folder.sharedId in gone }.forEach { dao.remove(it) }

        for (folder in after) {
            val was = before[folder.id]
            if (was == null || was == folder) continue
            val row = byId.getValue(folder.id)
            if (row.folder.sharedId in gone) continue
            if (row.folder.name != folder.name || row.folder.grouped != folder.grouped) dao.update(row.folder.copy(name = folder.name, grouped = folder.grouped))
            folder.entries().forEach { (what, entries) -> putEntries(row, what, entries) }
        }
        add(kind, after.filter { it.id !in before }, rows)
    }

    /** The entries of one sort become [now]. Rows that stay keep their place; a new order writes them all again. */
    private suspend fun putEntries(folder: UserFolder, what: String, now: List<Pair<String, String?>>) {
        val wanted = now.toMap(LinkedHashMap())
        val rows = folder.entries.filter { it.what == what }.sortedBy { it.place }
        val (kept, gone) = rows.partition { it.value in wanted }
        val had = rows.mapTo(HashSet()) { it.value }
        val sameOrder = kept.map { it.value } + wanted.keys.filter { it !in had } == wanted.keys.toList()
        fun new(values: Collection<String>) = values.map { UserFolderEntryEntity(folder = folder.folder.place, what = what, value = it, title = wanted[it]) }
        if (sameOrder) {
            if (gone.isNotEmpty()) dao.removeEntries(gone)
            kept.filter { it.title != wanted[it.value] }.let { if (it.isNotEmpty()) dao.updateEntries(it.map { row -> row.copy(title = wanted[row.value]) }) }
            dao.addEntries(new(wanted.keys.filter { it !in had }))
        } else {
            dao.removeEntries(rows)
            dao.addEntries(new(wanted.keys))
        }
    }

    /** New folders of [kind], beside [there]. */
    private suspend fun add(kind: String, folders: List<Made>, there: List<UserFolder> = emptyList()) {
        val made = folders.distinctBy { it.id }
        val sharedIds = there.associate { it.folder.id to it.folder.sharedId } + made.associate { it.id to UUID.randomUUID().toString() }
        for (folder in made) {
            val row = UserFolderEntity(
                person = person, kind = kind, id = folder.id, sharedId = sharedIds.getValue(folder.id),
                // A folder whose outer one is gone comes to the top, where it can be seen.
                parentSharedId = sharedIds[folder.parentId], name = folder.name, grouped = folder.grouped,
            )
            val place = dao.add(row)
            folder.entries().forEach { (what, entries) -> putEntries(UserFolder(row.copy(place = place), emptyList()), what, entries) }
        }
    }
}

/** The server's limit for the filed films of one entry (D-196). */
private const val MAX_FILED = 5_000

/** How the path of a film that is stored on the phone starts. */
internal const val ON_THE_PHONE = "content://"

/** What the two kinds of folders have in common, with this device's ids. */
private data class Made(
    val id: String,
    val parentId: String?,
    val name: String,
    val grouped: Boolean,
    val members: FolderMembers,
    val titles: Map<String, String> = emptyMap(),
    val out: Set<String> = emptySet(),
) {
    /** Everything in it, by its sort. */
    fun entries(): Map<String, List<Pair<String, String?>>> = mapOf(
        FOLDER to members.folders.map { it to null }, FILE to members.files.map { it to null },
        TITLE to titles.toList(), OUT to out.map { it to null },
    )
}

private fun VirtualSet.made() = Made(id, parentId, name, true, members(), renames, hidden)
private fun OwnFolder.made() = Made(id, parentId, name, grouped, members())

/** The folders of [kind] that can be shown, each with its outer folder's id on this device. */
private fun <T> List<UserFolder>.shown(kind: String, make: (UserFolder, parentId: String?) -> T): List<T> {
    val byShared = filter { it.folder.kind == kind }.associateBy { it.folder.sharedId }
    fun complete(folder: UserFolder): Boolean {
        var outer = folder.folder.parentSharedId
        repeat(byShared.size) { outer = (byShared[outer ?: return true] ?: return false).folder.parentSharedId }
        return outer == null
    }
    return byShared.values.filter(::complete).map { make(it, it.folder.parentSharedId?.let(byShared::getValue)?.folder?.id) }
}

private fun UserFolder.values(what: String): List<String> = entries.filter { it.what == what }.sortedBy { it.place }.map { it.value }

private fun UserFolder.titles(): Map<String, String> = entries.filter { it.what == TITLE }.sortedBy { it.place }.associate { it.value to it.title.orEmpty() }

private fun virtualSets(folders: List<UserFolder>): List<VirtualSet> = folders.shown(VIRTUAL) { folder, parentId ->
    VirtualSet(
        id = folder.folder.id, name = folder.folder.name, folders = folder.values(FOLDER), files = folder.values(FILE),
        renames = folder.titles(), hidden = folder.values(OUT).toSet(), parentId = parentId,
    )
}

private fun ownFolders(folders: List<UserFolder>): List<OwnFolder> = folders.shown(CUSTOM) { folder, parentId ->
    OwnFolder(
        id = folder.folder.id, name = folder.folder.name, folders = folder.values(FOLDER), files = folder.values(FILE),
        parentId = parentId, grouped = folder.folder.grouped,
    )
}

private fun UserFolder.shared() = LocalFolder(
    id = folder.sharedId, kind = folder.kind, name = folder.name, parentId = folder.parentSharedId,
    folders = values(FOLDER), files = values(FILE), titles = titles(), takenOut = values(OUT).toSet(), grouped = folder.grouped,
)
