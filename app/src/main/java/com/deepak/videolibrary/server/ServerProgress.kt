package com.deepak.videolibrary.server

import android.util.Log
import com.skywing.client.connect.Address
import com.skywing.client.connect.ApiResult
import com.skywing.client.connect.ConnectionState
import com.skywing.client.skywing.ImportSummary
import com.skywing.client.skywing.ProgressSyncResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** The kit's `ProgressSync`, as a seam for tests. */
interface ProgressCalls {
    suspend fun sync(): ProgressSyncResult
    suspend fun pull(itemId: String, via: Address): ProgressSyncResult
}

/**
 * Watch progress of one attached library (Phase 4B): the way in for saves and removals ([writer], through [keep]), the
 * table they and the server's positions share ([rows]), when they go ([sender]), and the look before a film starts.
 *
 * [background] is the server's own scope. [calls] is null until the library is attached. [firstCheck] asks where the server
 * is, for an app that has just opened. [fallback] starts the sync job. [uptime] is a clock that never jumps.
 */
class ServerProgress(
    val writer: ProgressWriter,
    val rows: RoomProgress,
    private val background: CoroutineScope,
    private val calls: () -> ProgressCalls?,
    private val server: () -> ConnectionState?,
    private val firstCheck: suspend () -> ConnectionState,
    private val closing: () -> Boolean,
    fallback: () -> Unit,
    private val clock: () -> Long,
    private val uptime: () -> Long,
    private val lookTook: (ms: Long) -> Unit,
    /** Every place of this device went to the server: the first sync, and after a restore there or here. */
    private val onHistorySent: (ImportSummary) -> Unit,
) {
    private val inOrder = Mutex()

    val sender = ProgressSender(background, ready = { server().isUsableServer() }, send = ::send, fallback = fallback, now = uptime)

    /**
     * Runs [write] in the server's scope, one at a time in the order of the calls: closing the app's window ends the
     * screen and its scope, and the last save with it. Undispatched, so a later call can't overtake an earlier one.
     */
    fun keep(write: suspend () -> Unit): Job = background.launch(start = CoroutineStart.UNDISPATCHED) {
        inOrder.withLock {
            try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logged("A position was not kept", e)
            }
        }
    }

    suspend fun remove(path: String) {
        writer.remove(path)
        sender.atOnce()
    }

    suspend fun startOver(path: String) {
        writer.startOver(path)
        sender.atOnce()
    }

    /** The queue out, then the other devices' positions in. A failure of the app's own table is a failed sync too. */
    suspend fun sync(): ProgressSyncResult = try {
        val result = calls()?.sync() ?: ProgressSyncResult.Failed(ApiResult.NotFound)
        (result as? ProgressSyncResult.Synced)?.imported?.let(onHistorySent)
        result
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logged("Positions not synced", e)
        ProgressSyncResult.Failed(ApiResult.ServerError(0, null))
    }

    /** Before "Stop using SkyWing Server": what waits goes once. */
    suspend fun flush() {
        if (rows.synced()) sync()
    }

    /** True when everything that waited has gone. The first sync belongs to the job: the server must know the films first. */
    private suspend fun send(): Boolean {
        if (closing()) return true
        if (!rows.synced()) return false
        val started = clock()
        return sync() is ProgressSyncResult.Synced && rows.waiting(before = started) == 0
    }

    /**
     * Before the film [itemId] plays: fetches a newer place from another device, for [LOOK_MS] at most, or [FIRST_LOOK_MS]
     * while the app does not know yet where the server is. Whatever happens, the film then starts at the place in [rows].
     */
    suspend fun look(itemId: String) {
        val known = server()
        if (known != null && !known.isUsableServer()) return
        val began = uptime()
        withTimeoutOrNull(if (known == null) FIRST_LOOK_MS else LOOK_MS) {
            try {
                val state = known ?: firstCheck()
                if (state is ConnectionState.Server && state.isUsableServer()) calls()?.pull(itemId, state.address)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logged("No look before the film", e)
            }
        }
        lookTook(uptime() - began)
    }

    /** The class only: a message can name a path or an address. */
    private fun logged(what: String, e: Exception) {
        Log.w("ServerProgress", "$what: ${e.javaClass.simpleName}")
    }

    companion object {
        const val LOOK_MS = 1_500L

        /** Away from home the first check tries the home address for 1.5 s before the outside one. */
        const val FIRST_LOOK_MS = 3_000L
    }
}
