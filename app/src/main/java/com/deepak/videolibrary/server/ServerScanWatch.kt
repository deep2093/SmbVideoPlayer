package com.deepak.videolibrary.server

import com.skywing.api.ScanReport
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Follows the server's scan while the Sync screen is open (doc 06 section 4): every 5 s while it runs, for at most 30
 * minutes; once it has ended, [onDone] (the sync job) once. No answer stops quietly; the next Refresh catches up.
 */
class ServerScanWatch(
    private val latest: suspend () -> ApiResult<ScanReport>,
    private val wait: suspend (Duration) -> Unit,
    private val onDone: () -> Unit,
) {
    private val current = MutableStateFlow<ScanReport?>(null)
    val report: StateFlow<ScanReport?> = current.asStateFlow()

    suspend fun follow() {
        var waited = Duration.ZERO
        while (true) {
            val answer = latest() as? ApiResult.Ok ?: return
            current.value = answer.value
            if (answer.value.state != RUNNING) {
                onDone()
                return
            }
            if (waited >= LONGEST) return
            wait(EVERY)
            waited += EVERY
        }
    }

    companion object {
        const val RUNNING = "running"
        const val IDLE = "idle"
        val EVERY = 5.seconds
        val LONGEST = 30.minutes
    }
}

/** What the Sync screen says when the server did not start a scan: its refusal code, or what went wrong. */
fun scanNotStarted(result: ApiResult<*>): String {
    val why = (result as? ApiResult.Refused)?.code ?: result::class.simpleName.orEmpty().lowercase()
    return "The server didn't start a scan ($why)."
}
