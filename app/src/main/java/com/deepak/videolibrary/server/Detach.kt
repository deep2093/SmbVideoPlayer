package com.deepak.videolibrary.server

import com.skywing.client.connect.LeaveResult
import kotlinx.coroutines.CancellationException

/**
 * Stop using SkyWing Server (doc 06 section 3.3): unsent taps are sent once if the server answers, the device leaves
 * the server, then this device forgets the key, the token, the attachment and the server's data. The library's rows,
 * hides, progress and folders stay; the app's own scans are back.
 */
class Detach(
    private val flush: suspend () -> Unit,
    private val leave: suspend () -> LeaveResult,
    private val forgetKey: () -> Unit,
    private val clearSecrets: () -> Unit,
    private val clearAttachment: () -> Unit,
    private val clearServerData: suspend () -> Unit,
    private val close: () -> Unit,
    /**
     * Phase 4C (D-133): a server-only device has no drive to keep its rows for, so its videos go too and the first-run
     * choice comes back. Null for a drive library, whose rows stay.
     */
    private val forgetVideos: (suspend () -> Unit)? = null,
) {
    /**
     * Every local step runs even when one fails (the first failure is thrown at the end); the result says whether the
     * server heard the device leave. The server's data goes first: a stop cut short there comes back attached with
     * empty server tables (a full resync), never detached with an old cursor.
     */
    suspend fun run(): LeaveResult {
        val left = try {
            quietly { flush() }
            leave()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LeaveResult.ServerNotReached
        }
        var failure: Exception? = null
        suspend fun step(block: suspend () -> Unit) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (failure == null) failure = e
            }
        }
        step { clearServerData() }
        // Before the attachment goes: a stop cut short here comes back attached (and resyncs), never detached with rows.
        forgetVideos?.let { forget -> step { forget() } }
        step { forgetKey() }
        step { clearSecrets() }
        step { clearAttachment() }
        step { close() }
        failure?.let { throw it }
        return left
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A failed flush only means the taps stay unsent.
        }
    }
}

/** Runs each of [steps] once, in order; a failed one only means what it sends stays unsent (Phase 3B: taps, then choices). */
suspend fun flushEach(vararg steps: suspend () -> Unit) {
    for (step in steps) {
        try {
            step()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Left unsent.
        }
    }
}
