package com.deepak.videolibrary.player

import com.deepak.videolibrary.server.ServerReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** How long the player waits for a piece of a smaller copy that isn't made yet, and when it gives up (Phase 5B, D-153). */
class ConvertedRetryTest {
    private fun delay(reply: ServerReply?, errors: Int = 1, loadingFor: Long = 0) = convertedRetryDelayMs(reply, errors, loadingFor)
    private fun notReady(after: Long?) = ServerReply(503, after, "unavailable")

    @Test fun notReadyWaitsAsAsked() {
        assertEquals(2_000L, delay(notReady(2)))
        assertEquals("the first ask alone can take 25 s", 2_000L, delay(notReady(2), errors = 9, loadingFor = 44_999))
        assertEquals(5_000L, delay(notReady(5)))
    }

    @Test fun notReadyForTooLongGivesUp() = assertNull(delay(notReady(2), loadingFor = 45_000))

    /** Two other devices convert: full size at once. */
    @Test fun busyGivesUpAtOnce() = assertNull(delay(ServerReply(503, 15, "conversion_busy")))

    @Test fun aStoppingServerGivesUp() = assertNull(delay(notReady(30)))

    @Test fun tooManyRequestsWaitsToo() = assertEquals(2_000L, delay(ServerReply(429, 2, "too_many_requests")))

    @Test fun noTimeToWaitGivesUp() = assertNull(delay(notReady(null)))

    @Test fun aFailedCopyGivesUp() {
        assertNull(delay(ServerReply(502, null, "unreadable")))
        assertNull(delay(ServerReply(404, null, "not_found")))
        assertNull(delay(ServerReply(404)))
        assertNull(delay(ServerReply(502, 2, "unreadable")))
    }

    /** The server starts again behind its front door (D-173): the film plays what is loaded, and the piece is asked for until the server is back. */
    @Test fun aServerThatStartsAgainIsWaitedFor() {
        for (status in 502..504) assertEquals("$status", 2_000L, delay(ServerReply(status)))
        assertEquals(2_000L, delay(ServerReply(502), errors = 22, loadingFor = 44_000))
        assertNull("not for ever", delay(ServerReply(502), errors = 23, loadingFor = 45_000))
    }

    /** No reply at all: Media3's own numbers. */
    @Test fun aDropTriesThreeTimes() = assertEquals(listOf(0L, 1_000L, 2_000L, null), (1..4).map { delay(null, errors = it) })
}
