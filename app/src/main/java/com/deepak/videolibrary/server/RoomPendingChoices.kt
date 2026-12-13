package com.deepak.videolibrary.server

import androidx.room.withTransaction
import com.deepak.videolibrary.data.LibraryDatabase
import com.skywing.api.CoverChoice
import com.skywing.client.skywing.PendingChoice
import com.skywing.client.skywing.PendingChoices
import java.io.File
import java.nio.file.Path

/**
 * This device's hand choices waiting for the server (the kit's queue, D-097), in the library database: one row per
 * owner and slot, a newer choice replaces the older and goes last; their pictures are files in [pendingDir]. A choice
 * the server answered is marked sent, not deleted: it still shows ([ServerArtwork]) until [dropConfirmed] sees the feed
 * confirm it (D-106).
 */
class RoomPendingChoices(private val db: LibraryDatabase, private val pendingDir: File) : PendingChoices {
    private val art = db.serverArtDao()

    override suspend fun all(): List<PendingChoice> = art.waitingChoices().map { it.toChoice() }

    override suspend fun put(choice: PendingChoice) {
        val unused = db.withTransaction { putInTransaction(choice) }
        unused.forEach { it.delete() }
    }

    /**
     * [put] inside the caller's Room transaction (Task 10: the choice and the queue in one). Returns the files of the
     * choice it replaced that the new one does not use: the caller deletes them after the commit.
     */
    suspend fun putInTransaction(choice: PendingChoice): List<File> {
        val replaced = art.pendingChoice(choice.ownerKind, choice.ownerId, choice.slot)
        val row = rowOf(choice, (art.lastChoiceQueuedAt() ?: 0) + 1)
        art.putChoice(row)
        return replaced?.let { old -> filesOf(old) - filesOf(row).toSet() }.orEmpty()
    }

    override suspend fun removeIfSame(choice: PendingChoice) {
        db.withTransaction {
            val row = art.pendingChoice(choice.ownerKind, choice.ownerId, choice.slot) ?: return@withTransaction
            if (!row.sent && row == rowOf(choice, row.queuedAt)) art.markChoiceSent(row.ownerKind, row.ownerId, row.slot)
        }
    }

    /** Choices not yet handed to the server. */
    suspend fun count(): Int = art.waitingChoiceCount()

    /**
     * Drops the sent choices the feed has settled, and their files: the owner's stored entry has the slot's choice at
     * the choice's time and its picture is on the device, or a newer choice (the server kept another), or the owner is
     * gone. Call it right after a sync of the artwork feed: the entries then show the server at least as it was when
     * the choices were sent. Returns how many it dropped.
     */
    suspend fun dropConfirmed(): Int {
        val dropped = mutableListOf<PendingChoiceEntity>()
        db.withTransaction {
            for (row in art.sentChoices()) {
                if (settled(row)) {
                    art.deleteChoice(row.ownerKind, row.ownerId, row.slot)
                    dropped += row
                }
            }
        }
        dropped.forEach { row -> filesOf(row).forEach { it.delete() } }
        return dropped.size
    }

    private suspend fun settled(row: PendingChoiceEntity): Boolean {
        val entry = art.ownerEntry(row.ownerKind, row.ownerId) ?: return true
        val picture = if (row.slot == PendingChoice.FRAME) entry.frame else entry.cover
        val at = if (row.slot == PendingChoice.FRAME) picture?.choiceUpdatedAt else entry.coverUpdatedAt
        return when {
            // The server has no frame: a reset (ours, or a later one of another device's) is what it holds.
            at == null -> true
            at > row.updatedAt -> true
            at < row.updatedAt -> false
            picture == null -> true
            else -> art.file(row.ownerKind, row.ownerId, row.slot, false)?.version == picture.version
        }
    }

    private fun filesOf(row: PendingChoiceEntity): List<File> =
        listOfNotNull(row.wide, row.tall, row.moving, row.frame).map { File(pendingDir, it) }

    private fun rowOf(choice: PendingChoice, queuedAt: Long) = PendingChoiceEntity(
        ownerKind = choice.ownerKind,
        ownerId = choice.ownerId,
        slot = choice.slot,
        updatedAt = choice.updatedAt,
        cover = choice.cover?.let { artJson.encodeToString(CoverChoice.serializer(), it) },
        wide = nameOf(choice.wide),
        tall = nameOf(choice.tall),
        moving = nameOf(choice.moving),
        frame = nameOf(choice.frame),
        queuedAt = queuedAt,
    )

    private fun PendingChoiceEntity.toChoice() = PendingChoice(
        ownerKind = ownerKind,
        ownerId = ownerId,
        slot = slot,
        updatedAt = updatedAt,
        cover = cover?.let { artJson.decodeFromString(CoverChoice.serializer(), it) },
        wide = wide?.let { File(pendingDir, it).toPath() },
        tall = tall?.let { File(pendingDir, it).toPath() },
        moving = moving?.let { File(pendingDir, it).toPath() },
        frame = frame?.let { File(pendingDir, it).toPath() },
    )

    /** A choice's picture is a file in [pendingDir]; only its name is kept. */
    private fun nameOf(path: Path?): String? = path?.let {
        require(it.toAbsolutePath().parent == pendingDir.toPath().toAbsolutePath()) { "a waiting picture lives in the pending folder" }
        it.fileName.toString()
    }
}
