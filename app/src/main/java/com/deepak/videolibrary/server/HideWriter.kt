package com.deepak.videolibrary.server

import androidx.room.withTransaction
import com.deepak.videolibrary.data.HiddenItem
import com.deepak.videolibrary.data.LibraryDatabase
import com.skywing.client.skywing.HiddenKind
import com.skywing.client.skywing.PendingWrite

/**
 * The attached library's hides and unhides (D-082): the app's own row and, for a file or folder the server knows, the
 * pending write, in one transaction. The device clock decides a tap's time (D-073). Hides of whole groups
 * and Custom folders go with the folders (Phase 6C, [com.deepak.videolibrary.data.FolderLists]).
 */
class HideWriter(private val db: LibraryDatabase, private val connectionKey: String, private val clock: () -> Long) {
    private val server = db.serverDao()
    private val state = db.libraryState()
    private val pending = RoomPendingWrites(db)

    /** True when a pending write was queued. */
    suspend fun hide(path: String, directory: Boolean): Boolean = db.withTransaction {
        val item = HiddenItem(connectionKey, if (directory) "DIRECTORY" else "FILE", path, path.substringAfterLast('/'))
        state.hide(item)
        queue(item, hidden = true)
    }

    suspend fun unhide(item: HiddenItem): Boolean = db.withTransaction {
        state.unhide(item)
        queue(item, hidden = false)
    }

    /** Every hide of this library goes, as today; each file or folder the server knows gets a pending unhide. */
    suspend fun unhideAll(): Int = db.withTransaction {
        val queued = server.fileAndFolderHides(connectionKey).count { queue(it, hidden = false) }
        state.unhideAll(connectionKey)
        queued
    }

    /** After a backup restore: every file and folder hide the server knows goes up as a hide at [clock]. */
    suspend fun queueAllHides(): Int = db.withTransaction {
        server.fileAndFolderHides(connectionKey).count { queue(it, hidden = true) }
    }

    private suspend fun queue(item: HiddenItem, hidden: Boolean): Boolean {
        val target = when (item.kind) {
            "FILE" -> db.dao().findVideo(item.target)?.serverId?.let { HiddenKind.ITEM to it }
            "DIRECTORY" -> server.folderAt(item.target)?.id?.let { HiddenKind.FOLDER to it }
            else -> null
        } ?: return false
        pending.put(PendingWrite(target.first, target.second, hidden, clock()))
        return true
    }
}
