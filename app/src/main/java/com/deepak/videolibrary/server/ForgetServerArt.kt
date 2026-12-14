package com.deepak.videolibrary.server

import androidx.room.withTransaction
import com.deepak.videolibrary.data.LibraryDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val CHUNK = 500

/**
 * Stop using SkyWing Server, the artwork part (Phase 3B, D-106): the four server artwork tables are emptied and [dir]
 * (`server-art/`) goes; a video marked done whose thumbnail is not on the device ([hasLocalThumb]) goes back to
 * pending, so the app's own SMB job makes it. The device's own artwork rows and files are never touched; the artwork
 * feed's cursor goes with the other `server_sync` rows.
 */
suspend fun forgetServerArtwork(db: LibraryDatabase, dir: File, hasLocalThumb: (Long) -> Boolean) {
    val art = db.serverArtDao()
    val missing = withContext(Dispatchers.IO) { art.doneThumbIds().filterNot(hasLocalThumb) }
    db.withTransaction {
        art.clearOwners()
        art.clearFiles()
        art.deleteAllNames()
        art.clearChoices()
        missing.chunked(CHUNK).forEach { art.thumbsPending(it) }
    }
    withContext(Dispatchers.IO) { dir.deleteRecursively() }
}
