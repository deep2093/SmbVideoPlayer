package com.deepak.videolibrary.server

import androidx.room.withTransaction
import com.deepak.videolibrary.data.AssignmentRow
import com.deepak.videolibrary.data.FolderLists
import com.deepak.videolibrary.data.KeptAssignments
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.data.VideoIdPath
import com.deepak.videolibrary.scan.GroupKey
import com.skywing.api.FolderEntry
import com.skywing.api.ItemEntry
import com.skywing.api.LibraryChanges
import com.skywing.client.skywing.LibrarySink
import com.skywing.client.skywing.SyncPoint
import java.util.concurrent.atomic.AtomicInteger

/**
 * Fills the library's `videos` from the server's change feed (D-081). Rows the server matched carry its item id; rows it
 * never matched stay as the drive scan left them. Each call is one transaction: a page that fails changes nothing.
 */
class RoomLibrarySink(
    private val db: LibraryDatabase,
    private val scope: suspend () -> ServerScope,
    private val kept: KeptAssignments,
    private val connectionKey: String,
    /** Where a film's name waits until the film is here (Phase 6C, D-207). */
    private val folders: FolderLists? = null,
) : LibrarySink {
    private val server = db.serverDao()
    private val videos = db.dao()
    private val state = db.libraryState()
    private val newRows = AtomicInteger()

    /** Rows added, or whose thumbnail must be made again, since the last call (for the thumbnail job). */
    fun takeNewRows(): Int = newRows.getAndSet(0)

    override suspend fun syncPoint(): SyncPoint {
        val key = scope().key
        return db.withTransaction {
            val saved = savedState()
            if (saved.scopeKey != key) {
                server.putSyncState(saved.copy(cursor = null, resyncing = true, generation = saved.generation + 1, scopeKey = key))
                SyncPoint(null, true)
            } else {
                SyncPoint(saved.cursor, saved.resyncing)
            }
        }
    }

    override suspend fun startResync() {
        db.withTransaction {
            val saved = savedState()
            server.putSyncState(saved.copy(cursor = null, resyncing = true, generation = saved.generation + 1))
        }
    }

    override suspend fun applyPage(page: LibraryChanges, resyncing: Boolean) {
        val current = scope()
        lateinit var work: Page
        db.withTransaction {
            val saved = savedState()
            work = Page(current, saved.generation, resyncing, folders?.waitingNames())
            work.folders(page.folders)
            for (id in page.removed.items) server.videoByServerId(id)?.let { work.remove(it) }
            for (id in page.removed.folders) server.deleteFolder(id)
            work.items(page.items)
            server.putSyncState(saved.copy(cursor = page.nextCursor))
        }
        kept.settle(work.removed, work.claimed)
        newRows.addAndGet(work.thumbnailsDue)
        if (work.namesQueued) folders?.askForSync()
    }

    override suspend fun finishResync() {
        val removed = mutableListOf<AssignmentRow>()
        db.withTransaction {
            val saved = savedState()
            for (row in server.linkedVideosNotMarked(saved.generation)) {
                noteRemoval(row, removed)
                server.deleteVideo(row.id)
            }
            server.deleteFoldersNotMarked(saved.generation)
            server.putSyncState(saved.copy(resyncing = false))
        }
        kept.settle(removed, emptyList())
    }

    private suspend fun savedState(): ServerSyncEntity = server.syncState(FEED_LIBRARY)
        ?: ServerSyncEntity(FEED_LIBRARY, cursor = null, resyncing = true, keepLocalHides = false, generation = 1, scopeKey = null)

    private fun noteRemoval(row: VideoEntity, into: MutableList<AssignmentRow>) {
        row.customGroup?.takeIf { it.isNotBlank() }?.let { into += AssignmentRow(row.relativePath, row.name, row.size, it) }
    }

    /** One item of a page: where it goes, and the row that holds it. */
    private class Placed(val item: ItemEntry, val app: String, var row: VideoEntity?, val linkedBefore: Boolean) {
        var adopted = false
        var parked = false
    }

    /** The work of one page, inside its transaction. */
    private inner class Page(
        private val scope: ServerScope,
        private val generation: Long,
        private val resyncing: Boolean,
        private val waitingNames: FolderLists.WaitingNames?,
    ) {
        /** Custom folders of rows this page removed: remembered after the commit. */
        val removed = mutableListOf<AssignmentRow>()
        /** Remembered paths whose folders this page gave out: used up after the commit. */
        val claimed = mutableListOf<String>()
        var thumbnailsDue = 0
        /** A name given here can go to the server now that it knows the film. */
        var namesQueued = false
        private val takenRowIds = HashSet<Long>()
        private var placesForgotten = false
        private var unlinkedByKey: Map<String, List<VideoIdPath>>? = null

        private fun mark(own: Long) = if (resyncing) generation else own

        suspend fun remove(row: VideoEntity) {
            noteRemoval(row, removed)
            server.deleteVideo(row.id)
        }

        suspend fun folders(entries: List<FolderEntry>) {
            for (folder in entries) {
                val app = scope.appPathOf(folder.sharePath)
                if (app == null) {
                    server.deleteFolder(folder.id)
                    continue
                }
                val old = server.folder(folder.id)
                if (old != null && old.appPath != app) moveHideExactly("DIRECTORY", old.appPath, app)
                server.putFolder(ServerFolderEntity(folder.id, app, mark(old?.serverMark ?: 0)))
            }
        }

        suspend fun items(entries: List<ItemEntry>) {
            val placed = ArrayList<Placed>(entries.size)
            for (item in entries) {
                val app = scope.appPathOf(item.sharePath)
                val linked = server.videoByServerId(item.id)
                if (app == null) {
                    linked?.let { remove(it) }
                    continue
                }
                linked?.let { takenRowIds += it.id }
                placed += Placed(item, app, linked, linkedBefore = linked != null)
            }
            // Rows the server never matched are adopted: at the exact path first (for every item), then the only row
            // whose path is the same in other letters.
            for (p in placed) if (p.row == null) {
                videos.findVideo(p.app)?.takeIf { it.serverId == null && it.id !in takenRowIds }?.let { adopt(p, it) }
            }
            for (p in placed) if (p.row == null) unlinkedFitting(p.app)?.let { adopt(p, it) }
            // Linked rows that moved step aside first, so a swap or a chain of renames in one page never collides.
            for (p in placed) {
                val row = p.row ?: continue
                if (!p.adopted && row.relativePath != p.app) park(p, row)
            }
            for (p in placed) write(p)
        }

        private fun adopt(p: Placed, row: VideoEntity) {
            p.row = row
            p.adopted = true
            takenRowIds += row.id
        }

        private suspend fun unlinkedFitting(app: String): VideoEntity? {
            val index = unlinkedByKey ?: server.unlinkedVideoPaths().groupBy { pathKey(it.relativePath) }.also { unlinkedByKey = it }
            val fits = index[pathKey(app)].orEmpty().filter { it.id !in takenRowIds }
            return fits.singleOrNull()?.let { videos.findVideoById(it.id) }?.takeIf { it.serverId == null }
        }

        private suspend fun park(p: Placed, row: VideoEntity) {
            val parking = PARKING + p.item.id
            state.moveVideo(row.id, parking, row.parentDir, row.name, row.groupKey)
            state.moveProgress(connectionKey, row.relativePath, parking)
            state.moveHidden(connectionKey, row.relativePath, parking)
            p.row = row.copy(relativePath = parking)
            p.parked = true
        }

        private suspend fun write(p: Placed) {
            val item = p.item
            val current = p.row
            // An adopted row keeps the path the drive scan stored; every other row goes where the server says.
            val target = if (p.adopted && current != null) current.relativePath else p.app
            videos.findVideo(target)?.takeIf { it.id != current?.id }?.let { remove(it) }
            val name = target.substringAfterLast('/')
            val parent = target.substringBeforeLast('/', "")
            val group = GroupKey.fromFileName(name, scope.groupingRule)
            if (current == null) {
                videos.insertVideo(
                    VideoEntity(
                        relativePath = target, name = name, parentDir = parent, size = item.size, modified = item.modifiedAt,
                        groupKey = group, customGroup = claimFor(target, name, item.size), thumbStatus = "PENDING",
                        lastSeenSession = 0, addedAt = item.addedAt, serverId = item.id, serverDurationMs = item.durationMs,
                        serverMark = mark(0),
                    ),
                )
                thumbnailsDue++
                newIdAt(target)
                filmIs(item.id, target)
                return
            }
            if (p.parked) {
                val parking = current.relativePath
                // The film brings its own position and hide: whatever a removed file left at the new path makes way.
                if (state.progress(connectionKey, parking) != null) server.deleteProgressAt(connectionKey, target)
                if (server.hideCount(connectionKey, "FILE", parking) > 0) server.deleteHideAt(connectionKey, "FILE", target)
                state.moveProgress(connectionKey, parking, target)
                state.moveHidden(connectionKey, parking, target)
            }
            val remake = current.size != item.size || (p.linkedBefore && current.modified != item.modifiedAt)
            val updated = current.copy(
                relativePath = target, name = name, parentDir = parent, size = item.size, modified = item.modifiedAt,
                groupKey = group, thumbStatus = if (remake) "PENDING" else current.thumbStatus,
                serverId = item.id, serverDurationMs = item.durationMs, serverMark = mark(current.serverMark),
            )
            if (updated != current) videos.updateVideo(updated)
            if (remake) thumbnailsDue++
            if (current.serverId != item.id) {
                newIdAt(target)
                filmIs(item.id, target)
            }
        }

        private suspend fun filmIs(itemId: String, path: String) {
            if (waitingNames?.filmIs(itemId, path) == true) namesQueued = true
        }

        /**
         * The film at [path] has an id of the server it didn't have before. If its place is known here, the next positions
         * sync sends every place once more, with its own time and whether it was removed (Phase 4B, rule 5): the server
         * may not have this one. Not a mark on the row: the kit would shift its old time, and a removal would stay behind.
         */
        private suspend fun newIdAt(path: String) {
            if (placesForgotten || state.progress(connectionKey, path) == null) return
            server.forgetProgressCursor()
            placesForgotten = true
        }

        /** The custom folder of a file that comes back: a row this page removed first, else one a scan or sync kept. */
        private fun claimFor(path: String, name: String, size: Long): String? {
            val lower = path.lowercase()
            val here = removed.firstOrNull { it.relativePath == path }
                ?: removed.firstOrNull { it.relativePath.lowercase() == lower }
                ?: removed.filter { it.name.equals(name, ignoreCase = true) && it.size == size }.singleOrNull()
            if (here != null) {
                removed.remove(here)
                return here.customGroup
            }
            val (keptPath, group) = kept.peek(path, name, size) ?: return null
            if (keptPath in claimed) return null
            claimed += keptPath
            return group
        }

        /** Moves one hide of exactly [source] (not what lies under it); a hide already at [destination] makes way. */
        private suspend fun moveHideExactly(kind: String, source: String, destination: String) {
            if (server.hideCount(connectionKey, kind, source) == 0) return
            server.deleteHideAt(connectionKey, kind, destination)
            server.renameHide(connectionKey, kind, source, destination)
        }
    }

    private companion object {
        /**
         * Where a moving row waits during a page. No drive path starts with a control character (SMB names cannot hold
         * one). Not NUL: SQLite's length() stops at a NUL, which the prefix moves of progress and hides rely on.
         */
        const val PARKING = "\u0001move/"
    }
}
