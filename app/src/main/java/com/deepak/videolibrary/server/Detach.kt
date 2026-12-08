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
) {
    /** The local clean-up always runs; the result says whether the server heard the device leave. */
    suspend fun run(): LeaveResult {
        val left = try {
            quietly { flush() }
            leave()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LeaveResult.ServerNotReached
        }
        forgetKey()
        clearSecrets()
        clearAttachment()
        clearServerData()
        close()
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
