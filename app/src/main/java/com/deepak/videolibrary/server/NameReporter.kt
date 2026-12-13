package com.deepak.videolibrary.server

import androidx.room.withTransaction
import com.deepak.videolibrary.artwork.online.NameCleaner
import com.deepak.videolibrary.data.LibraryDatabase
import com.skywing.api.NameIds
import com.skywing.api.NameMoved
import com.skywing.api.NameReport
import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.ArtworkApi

/** The two name calls of the kit's [ArtworkApi] the reporter uses. */
interface NameCalls {
    suspend fun report(names: List<NameReport>): ApiResult<NameIds>

    suspend fun move(fromId: String, toName: String, updatedAt: Long): ApiResult<NameMoved>
}

/** [NameStore] over the library database (the ids) and the attachment's preferences (the rest). */
class RoomNameStore(private val db: LibraryDatabase, private val attachment: AttachmentStore) : NameStore {
    private val dao = db.serverArtDao()

    override fun reportedHash(): String? = attachment.namesHash()

    override fun reportedAt(): Long = attachment.namesReportedAt()

    override fun saveReported(hash: String, at: Long) = attachment.saveNamesReported(hash, at)

    override fun moves(): List<WaitingMove> = attachment.nameMoves()

    override fun saveMoves(moves: List<WaitingMove>) = attachment.saveNameMoves(moves)

    override suspend fun nameIdOf(appKey: String): String? = dao.name(appKey)?.nameId

    override suspend fun replaceIds(ids: Map<String, Pair<String, String>>) {
        db.withTransaction {
            dao.deleteAllNames()
            ids.forEach { (appKey, value) -> dao.putName(ServerNameEntity(appKey, value.first, value.second)) }
        }
    }
}

/** [NameCalls] over the kit. */
class ArtworkNameCalls(private val api: ArtworkApi) : NameCalls {
    override suspend fun report(names: List<NameReport>): ApiResult<NameIds> = api.reportNames(names)

    override suspend fun move(fromId: String, toName: String, updatedAt: Long): ApiResult<NameMoved> =
        api.moveName(fromId, toName, updatedAt)
}

/** A folder renamed in the app while attached, waiting to be sent: its key before the rename, its new label, when. */
data class WaitingMove(val appKey: String, val toLabel: String, val updatedAt: Long)

/** Where the reporter keeps what it sent last, the waiting renames, and the names' ids. */
interface NameStore {
    fun reportedHash(): String?

    fun reportedAt(): Long

    fun saveReported(hash: String, at: Long)

    /** The waiting renames, oldest first. */
    fun moves(): List<WaitingMove>

    fun saveMoves(moves: List<WaitingMove>)

    suspend fun nameIdOf(appKey: String): String?

    /** Replaces every app key's (name id, section), in one transaction. */
    suspend fun replaceIds(ids: Map<String, Pair<String, String>>)
}

/**
 * Reports the app's Virtual and Custom folders to the server as names (D-109): the waiting renames first (a rename
 * moves the name's choices to its new name), then the list when it changed or the last accepted report is over 7 days
 * old, as the server forgets a name no device reported for 90 days. The reply's ids are kept by app key.
 */
class NameReporter(private val api: NameCalls, private val store: NameStore, private val clock: () -> Long) {
    /** Sends the waiting renames, then the list if it is due. The first failure stops it; what is left waits. */
    suspend fun report(targets: List<NameTarget>): ApiResult<Unit> {
        sendMoves()?.let { return it }
        val hash = namesHash(targets)
        val now = clock()
        if (hash == store.reportedHash() && now - store.reportedAt() <= RESEND_AFTER_MS) return ApiResult.Ok(Unit)
        return when (val reply = api.report(targets.map { NameReport(it.label, it.section, it.itemIds) })) {
            is ApiResult.Ok -> {
                val byName = reply.value.ids.associate { NameCleaner.normalize(it.name) to it.id }
                store.replaceIds(
                    targets.mapNotNull { target ->
                        byName[NameCleaner.normalize(target.label)]?.let { target.appKey to (it to target.section) }
                    }.toMap(),
                )
                store.saveReported(hash, now)
                ApiResult.Ok(Unit)
            }
            else -> reply.failure()
        }
    }

    /** Renames are queued on the main thread while a sync sends them: one change of the list at a time. */
    private val movesLock = Any()

    /** A folder of [appKey] was renamed to [toLabel] at [updatedAt]: sent before the next report. */
    fun queueMove(appKey: String, toLabel: String, updatedAt: Long) {
        synchronized(movesLock) { store.saveMoves(store.moves() + WaitingMove(appKey, toLabel, updatedAt)) }
    }

    /** Null when every waiting rename went (or was dropped); else the failure that stopped them. */
    private suspend fun sendMoves(): ApiResult<Unit>? {
        var left = store.moves()
        while (left.isNotEmpty()) {
            val move = left.first()
            val from = store.nameIdOf(move.appKey)
            if (from != null) {
                when (val reply = api.move(from, move.toLabel, move.updatedAt)) {
                    is ApiResult.Ok, is ApiResult.Refused, is ApiResult.BadRequest, ApiResult.NotFound -> Unit // done, or it never will be
                    else -> return reply.failure()
                }
            }
            left = synchronized(movesLock) {
                val now = store.moves()
                val index = now.indexOf(move)
                (if (index < 0) now else now.filterIndexed { i, _ -> i != index }).also(store::saveMoves)
            }
        }
        return null
    }

    private fun <T> ApiResult<T>.failure(): ApiResult<Unit> {
        @Suppress("UNCHECKED_CAST")
        return this as ApiResult<Unit>
    }

    private companion object {
        const val RESEND_AFTER_MS = 7L * 24 * 60 * 60 * 1000
    }
}
