package com.deepak.videolibrary.server

import androidx.room.withTransaction
import com.deepak.videolibrary.data.LibraryDatabase
import com.skywing.api.ArtworkChanges
import com.skywing.api.ArtworkEntry
import com.skywing.api.ReviewCounts
import com.skywing.client.skywing.ArtworkSink
import com.skywing.client.skywing.SyncPoint

/**
 * The server's artwork feed in the library database (D-106): every entry stored exactly as the server sent it, one page
 * a transaction with its cursor, so a sync cut off goes on from the last page kept. Choices this device has not yet
 * seen confirmed are laid over the stored entries when they are read ([ServerArtwork]), never written into them.
 * [counts] gets each page's review counts and [onChanged] runs, both after the commit.
 */
class RoomArtworkSink(
    private val db: LibraryDatabase,
    private val counts: (ReviewCounts) -> Unit,
    private val onChanged: () -> Unit,
) : ArtworkSink {
    private val sync = db.serverDao()
    private val art = db.serverArtDao()

    override suspend fun syncPoint(): SyncPoint = db.withTransaction {
        val saved = savedState()
        SyncPoint(saved.cursor, saved.resyncing)
    }

    override suspend fun startResync() {
        db.withTransaction {
            val saved = savedState()
            sync.putSyncState(saved.copy(cursor = null, resyncing = true, generation = saved.generation + 1))
        }
    }

    override suspend fun applyPage(page: ArtworkChanges, resyncing: Boolean) {
        db.withTransaction {
            val saved = savedState()
            for (entry in page.entries) {
                if (entry.removed) {
                    art.deleteOwner(entry.ownerKind, entry.ownerId)
                    art.deleteFilesOf(entry.ownerKind, entry.ownerId)
                    continue
                }
                val mark = if (resyncing) saved.generation else art.owner(entry.ownerKind, entry.ownerId)?.mark ?: saved.generation
                art.putOwner(ServerArtOwnerEntity(entry.ownerKind, entry.ownerId, encode(entry), entry.changeSeq, mark))
            }
            sync.putSyncState(saved.copy(cursor = page.nextCursor))
        }
        counts(page.reviewCounts)
        onChanged()
    }

    override suspend fun finishResync() {
        db.withTransaction {
            val saved = savedState()
            art.deleteOwnersNotMarked(saved.generation)
            art.deleteFilesWithoutOwner()
            sync.putSyncState(saved.copy(resyncing = false))
        }
        onChanged()
    }

    private suspend fun savedState(): ServerSyncEntity = sync.syncState(FEED_ARTWORK)
        ?: ServerSyncEntity(FEED_ARTWORK, cursor = null, resyncing = true, keepLocalHides = false, generation = 1, scopeKey = null)

    private fun encode(entry: ArtworkEntry): String = artJson.encodeToString(ArtworkEntry.serializer(), entry)
}
