package com.deepak.videolibrary.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * The one place that reads and changes a library's Virtual folders and its Custom folders filled by hand (Phase 6C,
 * D-203, D-204). [old] is where an earlier version kept them.
 */
class FolderLists(
    private val db: LibraryDatabase,
    private val old: OldFolderLists,
    private val person: String = ME,
) {
    private val dao get() = db.userFolders()

    /** The folders to show, in the order they were made. One whose outer folder isn't here yet is left out (D-207). */
    val virtual: Flow<List<VirtualSet>> = watch(::virtualSets)
    val custom: Flow<List<OwnFolder>> = watch(::ownFolders)

    suspend fun virtualNow(): List<VirtualSet> = virtualSets(now())
    suspend fun customNow(): List<OwnFolder> = ownFolders(now())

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
            old.virtual()?.let { sets ->
                add(VIRTUAL, sets.map { Made(it.id, it.parentId, it.name, true, it.members(), it.renames, it.hidden) })
            }
            old.custom()?.let { folders -> add(CUSTOM, folders.map { Made(it.id, it.parentId, it.name, it.grouped, it.members()) }) }
            dao.putState(SharedStateEntity(person, cursor = null))
        }
    }

    /** A folder with this device's ids. */
    private class Made(
        val id: String,
        val parentId: String?,
        val name: String,
        val grouped: Boolean,
        val members: FolderMembers,
        val titles: Map<String, String> = emptyMap(),
        val out: Set<String> = emptySet(),
    )

    private suspend fun add(kind: String, folders: List<Made>) {
        val made = folders.distinctBy { it.id }
        val sharedIds = made.associate { it.id to UUID.randomUUID().toString() }
        for (folder in made) {
            val place = dao.add(
                UserFolderEntity(
                    person = person, kind = kind, id = folder.id, sharedId = sharedIds.getValue(folder.id),
                    // A folder whose outer one is gone comes to the top, where it can be seen.
                    parentSharedId = sharedIds[folder.parentId], name = folder.name, grouped = folder.grouped,
                ),
            )
            dao.addEntries(
                folder.members.folders.distinct().map { UserFolderEntryEntity(folder = place, what = FOLDER, value = it) } +
                    folder.members.files.distinct().map { UserFolderEntryEntity(folder = place, what = FILE, value = it) } +
                    folder.titles.map { (name, title) -> UserFolderEntryEntity(folder = place, what = TITLE, value = name, title = title) } +
                    folder.out.map { UserFolderEntryEntity(folder = place, what = OUT, value = it) },
            )
        }
    }
}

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

private fun virtualSets(folders: List<UserFolder>): List<VirtualSet> = folders.shown(VIRTUAL) { folder, parentId ->
    VirtualSet(
        id = folder.folder.id, name = folder.folder.name, folders = folder.values(FOLDER), files = folder.values(FILE),
        renames = folder.entries.filter { it.what == TITLE }.sortedBy { it.place }.associate { it.value to it.title.orEmpty() },
        hidden = folder.values(OUT).toSet(), parentId = parentId,
    )
}

private fun ownFolders(folders: List<UserFolder>): List<OwnFolder> = folders.shown(CUSTOM) { folder, parentId ->
    OwnFolder(
        id = folder.folder.id, name = folder.folder.name, folders = folder.values(FOLDER), files = folder.values(FILE),
        parentId = parentId, grouped = folder.folder.grouped,
    )
}
