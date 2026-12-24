package com.deepak.videolibrary.server

import android.database.sqlite.SQLiteBlobTooBigException
import android.util.Log
import androidx.room.withTransaction
import com.deepak.videolibrary.data.FolderLists
import com.deepak.videolibrary.data.HiddenItem
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.ME
import com.deepak.videolibrary.data.ON_THE_PHONE
import com.deepak.videolibrary.data.UserFolderEntity
import com.deepak.videolibrary.data.VIRTUAL
import com.deepak.videolibrary.data.WaitingFilingEntity
import com.skywing.api.FiledFilm
import com.skywing.api.HiddenGroup
import com.skywing.api.LeftOut
import com.skywing.api.SharedEdits
import com.skywing.api.SharedFolderChanges
import com.skywing.api.SharedImportResult
import com.skywing.client.skywing.LocalFiling
import com.skywing.client.skywing.LocalFolder
import com.skywing.client.skywing.LocalFolders
import com.skywing.client.skywing.LocalShared
import com.skywing.client.skywing.PathMapping
import com.skywing.client.skywing.PendingShared
import com.skywing.client.skywing.PendingSharedEdits
import com.skywing.client.skywing.SharedFolderSink
import com.skywing.client.skywing.sharedEditsOf
import com.skywing.client.skywing.toJson
import com.skywing.client.skywing.SharedFolderSyncResult
import com.skywing.client.skywing.withIds
import kotlinx.coroutines.CancellationException

/**
 * The library's side of the shared folders (Phase 6C, D-203, D-207): the kit's queue and sink over the app's own tables.
 * The rules are the kit's; this loads, spells paths as the library's rows are, and saves. Each call is one transaction.
 * [keepCopy] puts this device's folders aside before they first go, when there are any; when it fails, nothing goes. [onImported] is told
 * when they went for the first time, if there were any, and which of them another device had deleted. [onVirtualFolders] is
 * told which Virtual folders went and came with what the server sent.
 */
class RoomSharedFolders(
    private val db: LibraryDatabase,
    private val lists: FolderLists,
    private val connectionKey: String,
    private val mapping: PathMapping,
    private val scope: suspend () -> ServerScope,
    private val keepCopy: suspend () -> Unit,
    private val onImported: (FirstShare?, gone: List<LeftOut>) -> Unit = { _, _ -> },
    private val onVirtualFolders: suspend (gone: List<Pair<String, String>>, made: List<Pair<String, String>>) -> Unit = { _, _ -> },
    private val person: String = ME,
) : SharedFolderSink,
    PendingSharedEdits {
    private val dao = db.userFolders()
    private val state = db.libraryState()

    // ---- The queue ----

    /** Each entry by itself: one that Android can't read any more, as it is too large, must not hold up the others for good. */
    override suspend fun all(): List<PendingShared> = dao.queue(person).mapNotNull { number ->
        val edits = try {
            dao.queuedEdits(number)?.let(::sharedEditsOf)
        } catch (e: SQLiteBlobTooBigException) {
            null
        }
        if (edits == null) {
            Log.w("SharedFolders", "An entry of the queue could not be read")
            dao.removeQueued(number)
        }
        edits?.let { PendingShared(number, it) }
    }

    override suspend fun remove(key: Long) = dao.removeQueued(key)

    // ---- The lists ----

    override suspend fun cursor(): String? {
        lists.takeOver()
        return dao.state(person)?.cursor
    }

    /** This device's folders, groups or names go for the first time. */
    private var firstShare = false

    override suspend fun local(): LocalShared {
        val first = cursor() == null
        return db.withTransaction {
            LocalShared(
                folders = lists.shared(),
                hiddenGroups = lists.hiddenGroups().toList(),
                filed = db.dao().manuallyGroupedVideos().filterNot { it.relativePath.startsWith(ON_THE_PHONE) }
                    .mapNotNull { video -> video.customGroup?.takeIf { it.isNotBlank() }?.let { LocalFiling(video.relativePath, video.size, it) } },
            )
        }.also {
            firstShare = first && (it.folders.isNotEmpty() || it.hiddenGroups.isNotEmpty() || it.filed.isNotEmpty())
            if (firstShare) keepCopy()
        }
    }

    override suspend fun applyImport(result: SharedImportResult) {
        var deleted = emptyList<LeftOut>()
        val written = db.withTransaction {
            lists.takeOver()
            val removed = result.removed.toSet()
            deleted = lists.shared().filter { it.id in removed && it.parentId !in removed }.map { LeftOut("folder", DELETED, it.id, it.name) }
            val written = lists.giveIds(result.ids, result.removed)
            for (waiting in all()) {
                val edits = waiting.edits.withIds(result.ids)
                when (edits) {
                    waiting.edits -> Unit
                    SharedEdits() -> remove(waiting.key)
                    else -> dao.setQueued(waiting.key, edits.toJson())
                }
            }
            dao.setCursor(person, "0")
            written
        }
        if (firstShare || deleted.isNotEmpty()) onImported(if (firstShare) FirstShare(result.ids.size) else null, deleted)
        moveCovers(written)
        firstShare = false
    }

    /** [left] with the names this device knows them by, for the note: the server sends a folder's id, and a film's. */
    suspend fun named(left: List<LeftOut>): List<LeftOut> {
        if (left.isEmpty()) return left
        val folders = db.withTransaction { lists.shared() }.associate { it.id to it.name }
        return left.map { item ->
            when {
                item.what == "folder" && item.name == null -> item.copy(name = folders[item.id])
                item.what == "film" && item.path == null -> item.copy(path = item.id?.let { db.serverDao().videoByServerId(it) }?.relativePath)
                else -> item
            }
        }
    }

    override suspend fun applyPage(page: SharedFolderChanges) {
        val library = scope()
        val written = db.withTransaction {
            lists.takeOver()
            // What the queue has a change for goes to the server first, and then the server sends it again.
            val waiting = all().map { it.edits }
            val written = folders(page, library, waiting.flatMap { it.folders }.mapTo(HashSet()) { it.id })
            groups(page.groups, waiting.flatMap { it.groups }.mapTo(HashSet()) { it.name })
            films(page.filed, waiting.flatMap { it.filed }.mapTo(HashSet()) { it.itemId })
            dao.setCursor(person, page.nextCursor)
            written
        }
        written?.let { moveCovers(it) }
    }

    /** After the step that wrote the folders. A cover that can't be moved is no reason to stop the sync. */
    private suspend fun moveCovers(written: FolderLists.Written) {
        fun List<UserFolderEntity>.virtual() = filter { it.kind == VIRTUAL }.map { it.id to it.name }
        val gone = written.gone.virtual()
        val made = written.made.virtual()
        if (gone.isEmpty() && made.isEmpty()) return
        try {
            onVirtualFolders(gone, made)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SharedFolders", "A cover was not moved: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun folders(page: SharedFolderChanges, library: ServerScope, waiting: Set<String>): FolderLists.Written? {
        if (page.folders.isEmpty()) return null
        val mine = lists.shared()
        val came = page.folders.filterNot { it.removed || it.id in waiting }.mapTo(HashSet()) { it.id }
        val after = LocalFolders(mapping).afterPage(mine, page.folders, waiting).map { if (it.id in came) library.spelled(it) else it }
        val gone = page.folders.filter { it.removed && it.id !in waiting }.mapTo(HashSet()) { it.id }
        // A folder that goes takes what is in it along, also what never went to the server.
        do {
            val inside = after.filter { it.parentId in gone && it.id !in waiting && it.id !in came }.map { it.id }
        } while (gone.addAll(inside))
        return lists.write(mine, after.filterNot { it.id in gone })
    }

    /** The lists compare paths letter by letter, so a member is spelled as the library's rows are, where the library has it. */
    private fun ServerScope.spelled(folder: LocalFolder): LocalFolder {
        fun here(path: String) = if (path.isEmpty()) path else mapping.toServer(path)?.let(::appPathOf) ?: path
        return folder.copy(folders = folder.folders.map(::here).distinct(), files = folder.files.map(::here).distinct(), source = folder.source?.let(::here))
    }

    private suspend fun groups(groups: List<HiddenGroup>, waiting: Set<String>) {
        val hidden = lists.hiddenGroups()
        for (group in groups) {
            if (group.name in waiting || group.hidden == (group.name in hidden)) continue
            val item = HiddenItem(connectionKey, "GROUP", group.name, group.name)
            if (group.hidden) state.hide(item) else state.unhide(item)
        }
    }

    /** By the film's id only: a film that isn't here yet, or has no id yet, gets its name when it comes ([FolderLists.WaitingNames]). */
    private suspend fun films(films: List<FiledFilm>, waiting: Set<String>) {
        val later = ArrayList<WaitingFilingEntity>()
        for (film in films) {
            if (film.itemId in waiting) continue
            val row = db.serverDao().videoByServerId(film.itemId)
            when {
                row == null -> later += WaitingFilingEntity(person, fromServer = true, film = film.itemId, name = film.name, at = film.updatedAt)
                row.customGroup != film.name -> dao.setFilmsName(row.relativePath, film.name)
            }
        }
        if (later.isNotEmpty()) dao.putWaiting(later)
    }
}

/** The folders' step of a sync ([sync]), and what is still in their queue. */
class FoldersStep(db: LibraryDatabase, private val person: String = ME, private val sync: suspend () -> SharedFolderSyncResult) {
    private val dao = db.userFolders()
    @Volatile private var last = 0L

    suspend fun run(): SharedFolderSyncResult {
        last = dao.lastQueued(person) ?: 0
        return sync()
    }

    /** Of what waited when the last run began. A change made since has a sync job of its own, so it is no reason to try this one again. */
    suspend fun left(): Int = dao.queuedUpTo(person, last)

    suspend fun waiting(): Int = dao.queued(person)
}
