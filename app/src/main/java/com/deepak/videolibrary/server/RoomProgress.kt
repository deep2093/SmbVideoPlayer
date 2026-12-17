package com.deepak.videolibrary.server

import androidx.room.withTransaction
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.PlaybackStateEntity
import com.skywing.api.ProgressChanges
import com.skywing.api.ProgressEntry
import com.skywing.client.skywing.LocalProgress
import com.skywing.client.skywing.PendingProgress
import com.skywing.client.skywing.PendingProgressWrites
import com.skywing.client.skywing.ProgressSink

/**
 * The kit's positions and their queue over the app's own table (Phase 4B, D-124). A row's marks say what the server has
 * not taken yet, so the queue is the marked rows whose film the server knows; a film without an id waits by itself.
 */
class RoomProgress(
    private val db: LibraryDatabase,
    private val scope: suspend () -> ServerScope,
    private val connectionKey: String,
) : ProgressSink, PendingProgressWrites {
    private val server = db.serverDao()
    private val state = db.libraryState()

    /** The generation of the cursor the running sync goes on from: see [ServerDao.forgetProgressCursor] (D-129). */
    @Volatile private var generation = 0L

    // The queue.

    override suspend fun all(): List<PendingProgress> = server.unsentProgress(connectionKey).flatMap { row ->
        listOfNotNull(
            PendingProgress.Position(row.itemId, row.positionMs, row.durationMs, row.updatedAt).takeIf { row.saveUnsent },
            PendingProgress.Removal(row.itemId, row.removedAt).takeIf { row.removalUnsent },
        )
    }.sortedBy { it.at }

    /** How many writes made before [before] the server could take now. */
    suspend fun waiting(before: Long = Long.MAX_VALUE): Int = all().count { it.at < before }

    /** The kit never asks for this; [ProgressWriter] is the only way in. */
    override suspend fun put(write: PendingProgress): Unit = throw UnsupportedOperationException("ProgressWriter marks the row itself")

    override suspend fun removeIfSame(write: PendingProgress) {
        db.withTransaction {
            val path = server.videoByServerId(write.itemId)?.relativePath ?: return@withTransaction
            val row = state.progress(connectionKey, path) ?: return@withTransaction
            val without = row.without(write)
            if (without != row) state.putProgress(without)
        }
    }

    // The positions.

    /** Null before the first sync, and once after the library's folders or path mapping changed (rule 10). */
    override suspend fun cursor(): String? {
        val key = scope().key
        return db.withTransaction {
            val saved = server.syncState(FEED_PROGRESS)
            val now = when {
                saved == null -> ServerSyncEntity(FEED_PROGRESS, cursor = null, resyncing = false, keepLocalHides = false, generation = 1, scopeKey = key)
                saved.scopeKey != key -> saved.copy(cursor = null, generation = saved.generation + 1, scopeKey = key)
                else -> saved
            }
            if (now != saved) server.putSyncState(now)
            generation = now.generation
            now.cursor
        }
    }

    /** The first sync has been: a look only, as [cursor] is for the sync that goes on from it. */
    suspend fun synced(): Boolean = server.syncState(FEED_PROGRESS)?.cursor != null

    /** The running sync itself starts over, so it may save the cursor it ends with. */
    override suspend fun forgetCursor() {
        db.withTransaction {
            server.forgetProgressCursor()
            server.syncState(FEED_PROGRESS)?.let { generation = it.generation }
        }
    }

    /** Only films still in the library (rule 6), and no row that says nothing. */
    override suspend fun local(): List<LocalProgress> = server.filmProgress(connectionKey).map {
        LocalProgress(it.path, it.size, it.positionMs, it.durationMs, removed = it.hidden, updatedAt = it.updatedAt)
    }

    override suspend fun applyPage(page: ProgressChanges) {
        val current = scope()
        db.withTransaction {
            for (entry in page.progress) write(entry, current, sent = null)
            // Forgotten since this sync began: it stays forgotten (D-129).
            server.syncState(FEED_PROGRESS)?.takeIf { it.generation == generation }?.let {
                server.putSyncState(it.copy(cursor = page.nextCursor))
            }
        }
    }

    /**
     * Takes the mark of [sent] itself: the kit asks for that only afterwards ([removeIfSame]), and then the row has the
     * server's time, so it would no longer look like the same write and would be sent for ever.
     */
    override suspend fun applyEntry(entry: ProgressEntry, sent: PendingProgress) {
        val current = scope()
        db.withTransaction { write(entry, current, sent) }
    }

    /** Where the film is here, or where it will be (rule 10); a row with a write that still waits keeps its values. */
    private suspend fun write(entry: ProgressEntry, scope: ServerScope, sent: PendingProgress?) {
        val path = server.videoByServerId(entry.itemId)?.relativePath
            // Empty: the film left the library. Mapped, that would be the library's top folder.
            ?: entry.sharePath.takeIf { it.isNotEmpty() }?.let(scope::appPathOf)
            ?: return
        val old = state.progress(connectionKey, path) ?: PlaybackStateEntity(connectionKey, path)
        val left = if (sent == null) old else old.without(sent)
        val row = if (left.saveUnsent || left.removalUnsent) left else left.taking(entry)
        if (row != old) state.putProgress(row)
    }

    /** The row without the mark of [write], if it still is that same write. */
    private fun PlaybackStateEntity.without(write: PendingProgress): PlaybackStateEntity = when (write) {
        is PendingProgress.Position ->
            if (positionMs == write.positionMs && durationMs == write.durationMs && updatedAt == write.at) copy(saveUnsent = false) else this
        is PendingProgress.Removal -> if (removedAt == write.at) copy(removalUnsent = false) else this
    }

    /**
     * The row as the server has it. Position 0 at time 0 says "no place known here", so this device's place stays: a film
     * removed before its place ever went up gets just that. (Time 0 alone isn't enough: very old places have none.)
     */
    private fun PlaybackStateEntity.taking(entry: ProgressEntry): PlaybackStateEntity =
        if (entry.positionMs == 0L && entry.updatedAt == 0L) {
            copy(hidden = entry.removed)
        } else {
            copy(positionMs = entry.positionMs, durationMs = entry.durationMs, hidden = entry.removed, updatedAt = entry.updatedAt)
        }
}
