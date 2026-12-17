package com.deepak.videolibrary.server

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

/** When positions go to the server (Phase 4B, rule 4, D-127): the test moves the clock and ends each send itself. */
class ProgressSenderTest {
    private var now = 1_000_000L
    private var ready = true
    private var sends = 0
    private var fallbacks = 0
    private var send: suspend () -> Boolean = { true }
    private val sender = ProgressSender(
        CoroutineScope(Dispatchers.Unconfined),
        ready = { ready },
        send = { sends++; send() },
        fallback = { fallbacks++ },
        now = { now },
    )

    @Test fun whilePlayingItSendsEveryThirtySeconds() {
        repeat(24) { // Two minutes of saves, 5 s apart.
            now += 5_000
            sender.saved()
        }
        assertEquals(4, sends)
        assertEquals(0, fallbacks)
    }

    @Test fun twoCallsDuringASendMakeOneMore() {
        val gate = CompletableDeferred<Unit>()
        send = { gate.await(); true }
        sender.atOnce()
        sender.atOnce()
        sender.atOnce()
        assertEquals("one at a time", 1, sends)
        gate.complete(Unit)
        assertEquals(2, sends)
        assertEquals(0, fallbacks)
    }

    @Test fun withoutTheServerTheSyncJobTakesOver() {
        ready = false
        sender.atOnce()
        assertEquals(0, sends)
        assertEquals(1, fallbacks)
    }

    /** Review Focus 2: the server goes just as the player closes; the sync job tries again. */
    @Test fun aSendThatFailedLeavesItToTheSyncJob() {
        send = { false }
        sender.atOnce()
        assertEquals(1, sends)
        assertEquals(1, fallbacks)
    }

    @Test fun aSendThatThrewLeavesItToTheSyncJob() {
        send = { throw IllegalStateException() }
        sender.atOnce()
        assertEquals(1, fallbacks)
        send = { true }
        sender.atOnce()
        assertEquals("it still works afterwards", 2, sends)
        assertEquals(1, fallbacks)
    }

    @Test fun aFailedSendWhilePlayingWaitsForTheNext() {
        send = { false }
        sender.saved()
        assertEquals(1, sends)
        assertEquals(0, fallbacks)
    }

    /** A pause during a send that fails: the pause asked for it, so the job takes over, once. */
    @Test fun aPauseDuringAFailingSendIsNotForgotten() {
        val gate = CompletableDeferred<Unit>()
        send = { gate.await(); false }
        sender.saved()
        sender.atOnce()
        gate.complete(Unit)
        assertEquals(2, sends)
        assertEquals(1, fallbacks)
    }

    @Test fun aSaveWithoutTheServerAsksForNothing() {
        ready = false
        sender.saved()
        assertEquals(0, sends)
        assertEquals(0, fallbacks)
    }

    /** Review Focus 7: the last save fell within the 30 s; a pause right after it sends it though nothing new was saved. */
    @Test fun aPauseRightAfterASaveSendsIt() {
        sender.saved()
        now += 5_000
        sender.saved()
        assertEquals(1, sends)
        sender.atOnce()
        assertEquals(2, sends)
    }
}
