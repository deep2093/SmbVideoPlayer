package com.deepak.videolibrary.server

import androidx.room.withTransaction
import com.deepak.videolibrary.data.HiddenItem
import com.deepak.videolibrary.data.LibraryDatabase
import com.skywing.api.HiddenEntry
import com.skywing.api.UserDataChanges
import com.skywing.client.skywing.HiddenKind
import com.skywing.client.skywing.PendingWrite
import com.skywing.client.skywing.SyncPoint
import com.skywing.client.skywing.UserDataSink

/**
 * Keeps the library's file and folder hides in step with the server's user-data feed (D-082). A target with a hide or
 * unhide still waiting to be sent is never overwritten by the feed. Hides of whole groups and Custom folders
 * come with the folders ([RoomSharedFolders]).
 */
class RoomUserDataSink(
    private val db: LibraryDatabase,
    private val scope: suspend () -> ServerScope,
    private val connectionKey: String,
) : UserDataSink {
    private val server = db.serverDao()
    private val videos = db.dao()
    private val pending = RoomPendingWrites(db)

    override suspend fun syncPoint(): SyncPoint = db.withTransaction {
        val saved = savedState()
        SyncPoint(saved.cursor, saved.resyncing)
    }

    override suspend fun startResync(keepLocalHides: Boolean) {
        db.withTransaction {
            val saved = savedState()
            server.putSyncState(
                saved.copy(cursor = null, resyncing = true, keepLocalHides = keepLocalHides, generation = saved.generation + 1),
            )
        }
    }

    override suspend fun applyPage(page: UserDataChanges, resyncing: Boolean) {
        val current = scope()
        db.withTransaction {
            val saved = savedState()
            for (entry in page.hidden) {
                val kind = RoomPendingWrites.kindOf(entry.kind) ?: continue
                if (server.pendingHide(kind.wire, entry.targetId) != null) continue
                write(entry, kind, current, if (resyncing) saved.generation else null)
            }
            server.putSyncState(saved.copy(cursor = page.nextCursor))
        }
    }

    override suspend fun applyEntry(entry: HiddenEntry) {
        val kind = RoomPendingWrites.kindOf(entry.kind) ?: return
        val current = scope()
        db.withTransaction {
            val waiting = server.pendingHide(kind.wire, entry.targetId)
            if (waiting != null && waiting.updatedAt > entry.updatedAt) return@withTransaction
            write(entry, kind, current, mark = null)
        }
    }

    override suspend fun finishResync() {
        db.withTransaction {
            val saved = savedState()
            for (hide in server.fileAndFolderHidesNotMarked(connectionKey, saved.generation)) {
                val (kind, targetId) = targetOf(hide) ?: continue
                if (server.pendingHide(kind.wire, targetId) != null) continue
                if (saved.keepLocalHides) {
                    pending.put(PendingWrite(kind, targetId, hidden = true, updatedAt = 0))
                } else {
                    db.libraryState().unhide(hide)
                }
            }
            server.putSyncState(saved.copy(resyncing = false))
        }
    }

    /** Writes one entry as the app's row; [mark] is the resync generation while resyncing, else the row keeps its own. */
    private suspend fun write(entry: HiddenEntry, kind: HiddenKind, scope: ServerScope, mark: Long?) {
        val (appKind, path) = localOf(entry, kind, scope) ?: return
        if (entry.hidden) {
            val old = server.hideAt(connectionKey, appKind, path)
            val label = entry.label.ifBlank { path.substringAfterLast('/') }
            server.putHide(HiddenItem(connectionKey, appKind, path, label, syncMark = mark ?: old?.syncMark ?: 0))
        } else {
            server.deleteHideAt(connectionKey, appKind, path)
        }
    }

    /** The app's hide kind and path of a server entry, or null when it has no place in this library. */
    private suspend fun localOf(entry: HiddenEntry, kind: HiddenKind, scope: ServerScope): Pair<String, String>? = when (kind) {
        HiddenKind.ITEM -> (server.videoByServerId(entry.targetId)?.relativePath ?: scope.appPathOf(entry.sharePath))?.let { "FILE" to it }
        HiddenKind.FOLDER -> (server.folder(entry.targetId)?.appPath ?: scope.appPathOf(entry.sharePath))?.let { "DIRECTORY" to it }
    }

    /** The server's kind and id of a file or folder hide, or null when the server does not know its target. */
    private suspend fun targetOf(hide: HiddenItem): Pair<HiddenKind, String>? = when (hide.kind) {
        "FILE" -> videos.findVideo(hide.target)?.serverId?.let { HiddenKind.ITEM to it }
        "DIRECTORY" -> server.folderAt(hide.target)?.id?.let { HiddenKind.FOLDER to it }
        else -> null
    }

    private suspend fun savedState(): ServerSyncEntity = server.syncState(FEED_USER_DATA)
        ?: ServerSyncEntity(FEED_USER_DATA, cursor = null, resyncing = false, keepLocalHides = false, generation = 1, scopeKey = null)
}
