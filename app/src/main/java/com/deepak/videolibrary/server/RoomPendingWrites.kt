package com.deepak.videolibrary.server

import androidx.room.withTransaction
import com.deepak.videolibrary.data.LibraryDatabase
import com.skywing.client.skywing.HiddenKind
import com.skywing.client.skywing.PendingWrite
import com.skywing.client.skywing.PendingWrites

/**
 * The hides and unhides waiting for the server (the kit's queue, D-082), in the library database so the sinks check
 * them in their own transactions. One row per target; a replacing tap moves to the end; sent oldest first.
 */
class RoomPendingWrites(private val db: LibraryDatabase) : PendingWrites {
    private val dao = db.serverDao()

    override suspend fun all(): List<PendingWrite> = dao.pendingHides().mapNotNull { row ->
        kindOf(row.kind)?.let { PendingWrite(it, row.targetId, row.hidden, row.updatedAt) }
    }

    override suspend fun put(write: PendingWrite) {
        db.withTransaction {
            val next = (dao.lastQueuedAt() ?: 0) + 1
            dao.putPendingHide(PendingHideEntity(write.kind.wire, write.targetId, write.hidden, write.updatedAt, next))
        }
    }

    override suspend fun removeIfSame(write: PendingWrite) {
        dao.deletePendingHideIfSame(write.kind.wire, write.targetId, write.hidden, write.updatedAt)
    }

    suspend fun count(): Int = dao.pendingHideCount()

    /** The pending write for one target, or null. */
    suspend fun forTarget(kind: HiddenKind, targetId: String): PendingWrite? =
        dao.pendingHide(kind.wire, targetId)?.let { PendingWrite(kind, it.targetId, it.hidden, it.updatedAt) }

    companion object {
        fun kindOf(wire: String): HiddenKind? = HiddenKind.entries.firstOrNull { it.wire == wire }
    }
}
