package com.deepak.videolibrary.server

import androidx.room.withTransaction
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.PlaybackStateEntity
import com.deepak.videolibrary.data.placeTime

/**
 * The attached library's positions and removals from Continue watching (Phase 4B): each writes the film's row and its
 * queue mark in one transaction (D-124). A film the server doesn't know yet is marked all the same and waits for its id.
 */
class ProgressWriter(private val db: LibraryDatabase, private val connectionKey: String, private val clock: () -> Long) {
    private val state = db.libraryState()

    /** The film is at [positionMs]; a [durationMs] of 0 (not known) keeps the one it has. Watched again, so it is back in the row. */
    suspend fun save(path: String, positionMs: Long, durationMs: Long) = change(path) { row, at ->
        row.copy(
            positionMs = positionMs.coerceAtLeast(0),
            durationMs = if (durationMs > 0) durationMs else row.durationMs,
            hidden = false,
            updatedAt = at,
            saveUnsent = true,
            removalUnsent = false,
        )
    }

    /** "Play from start": the beginning is the film's place now, on every device. */
    suspend fun startOver(path: String) = save(path, 0, 0)

    /** Takes the film out of Continue watching; its place stays. */
    suspend fun remove(path: String) = change(path) { row, at ->
        row.copy(hidden = true, removedAt = at, removalUnsent = true)
    }

    private suspend fun change(path: String, to: (row: PlaybackStateEntity, at: Long) -> PlaybackStateEntity) = db.withTransaction {
        val row = state.progress(connectionKey, path) ?: PlaybackStateEntity(connectionKey, path)
        state.putProgress(to(row, placeTime(clock(), row.updatedAt, row.removedAt)))
    }
}
