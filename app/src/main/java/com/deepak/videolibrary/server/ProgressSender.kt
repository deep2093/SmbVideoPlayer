package com.deepak.videolibrary.server

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * When this device's positions go to the server (Phase 4B, D-127): at most every [EVERY_MS] while a film plays, at once on
 * a pause, a change of film and leaving. One [send] at a time; what is asked for during one makes one more after it.
 * [send] says whether everything that waited has gone; if not, or with no server there ([ready]), [fallback] (the sync job)
 * takes over what was asked for at once. [now] must never jump: the device's uptime, not its clock.
 */
class ProgressSender(
    private val scope: CoroutineScope,
    private val ready: () -> Boolean,
    private val send: suspend () -> Boolean,
    private val fallback: () -> Unit,
    private val now: () -> Long,
) {
    private val lock = Any()
    private var running = false
    private var again = false
    private var mustGo = false
    private var lastStart: Long? = null

    /** A position was saved while playing. */
    fun saved() {
        val due = synchronized(lock) { lastStart.let { it == null || now() - it >= EVERY_MS } }
        if (due && ready()) request(atOnce = false)
    }

    /** What waits must go now. */
    fun atOnce() = if (ready()) request(atOnce = true) else fallback()

    private fun request(atOnce: Boolean) {
        synchronized(lock) {
            mustGo = mustGo || atOnce
            if (running) {
                again = true
                return
            }
            running = true
            lastStart = now()
        }
        scope.launch { sendUntilDone() }
    }

    private suspend fun sendUntilDone() {
        while (true) {
            val must = synchronized(lock) { mustGo.also { mustGo = false } }
            val gone = try {
                send()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (!gone && must) fallback()
            synchronized(lock) {
                if (!again) {
                    running = false
                    return
                }
                again = false
                lastStart = now()
            }
        }
    }

    companion object {
        const val EVERY_MS = 30_000L
    }
}
