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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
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
 * [background] is the server's own scope. [calls] is null until the library is attached. [beforePlay] says where the server
 * is, as for the player itself: an old answer is checked again. [firstCheck] waits for the very first check of an app that has
 * just opened. [fallback] starts the sync job. [uptime] is a clock that never jumps.
 */
class ServerProgress(
    val writer: ProgressWriter,
    val rows: RoomProgress,
    private val background: CoroutineScope,
    private val calls: () -> ProgressCalls?,
    private val server: () -> ConnectionState?,
    private val beforePlay: suspend () -> ConnectionState?,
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

    /** Films about to start ([look]). */
    private val looks = MutableStateFlow(0)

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

    /**
     * The queue out, then the other devices' positions in. A failure of the app's own table is a failed sync too.
     *
     * A film about to start goes first: the kit lets one call through at a time, and away from home a sync asks the home
     * address before each of its calls, so the film's [look] would wait in vain. The sync stops and starts again after it;
     * what it sent or fetched until then stays.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun sync(): ProgressSyncResult = try {
        looks.map { it > 0 }.distinctUntilChanged().transformLatest { filmStarts ->
            if (!filmStarts) {
                val result = calls()?.sync() ?: ProgressSyncResult.Failed(ApiResult.NotFound)
                (result as? ProgressSyncResult.Synced)?.imported?.let(onHistorySent)
                emit(result)
            }
        }.first()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logged("Positions not synced", e)
        ProgressSyncResult.Failed(ApiResult.ServerError(0, null))
    }

    /**
     * Before "Stop using SkyWing Server": what waits goes once. Also before the job's first sync (right after a restore or a
     * new id): the device leaves, so no later sync would send it.
     */
    suspend fun flush() {
        if (rows.synced() || rows.waiting() > 0) sync()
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
     *
     * The call runs in the server's scope and is only waited for: a reply that stalls half way is a blocking read, which
     * cancelling does not end.
     */
    suspend fun look(itemId: String) {
        val known = beforePlay()
        if (known != null && !known.isUsableServer()) return
        val began = uptime()
        looks.update { it + 1 }
        val call = background.launch {
            try {
                val state = known ?: firstCheck()
                if (state is ConnectionState.Server && state.isUsableServer()) calls()?.pull(itemId, state.address)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logged("No look before the film", e)
            }
        }
        try {
            withTimeoutOrNull(if (known == null) FIRST_LOOK_MS else LOOK_MS) { call.join() }
        } finally {
            call.cancel()
            looks.update { it - 1 }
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
