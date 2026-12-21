package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** How long the player waits for a piece of a smaller copy that isn't made yet, and when it gives up (Phase 5B, D-153). */
class ConvertedRetryTest {
    private fun delay(status: Int?, after: Long? = null, errors: Int = 1, loadingFor: Long = 0) = convertedRetryDelayMs(status, after, errors, loadingFor)

    @Test fun notReadyWaitsAsAsked() {
        assertEquals(2_000L, delay(503, 2))
        assertEquals("the first ask alone can take 25 s", 2_000L, delay(503, 2, errors = 9, loadingFor = 44_999))
        assertEquals(5_000L, delay(503, 5))
    }

    @Test fun notReadyForTooLongGivesUp() = assertNull(delay(503, 2, loadingFor = 45_000))

    /** Two other devices convert: full size at once. */
    @Test fun busyGivesUpAtOnce() = assertNull(delay(503, 15))

    @Test fun aStoppingServerGivesUp() = assertNull(delay(503, 30))

    @Test fun tooManyRequestsWaitsToo() = assertEquals(2_000L, delay(429, 2))

    @Test fun noTimeToWaitGivesUp() = assertNull(delay(503, null))

    @Test fun aFailedCopyGivesUp() {
        assertNull(delay(502))
        assertNull(delay(404))
        assertNull(delay(502, 2))
    }

    /** No reply at all: Media3's own numbers. */
    @Test fun aDropTriesThreeTimes() = assertEquals(listOf(0L, 1_000L, 2_000L, null), (1..4).map { delay(null, errors = it) })
}
