package com.deepak.videolibrary.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Later" on the review pop-up keeps it away for four hours (owner, 2026-12-14). */
class ReviewPromptTimingTest {
    private val now = 1_000_000_000L

    @Test fun laterKeepsThePopUpAwayForFourHoursEvenWithNewMatches() {
        val quietUntil = now + REVIEW_LATER_MS
        assertFalse(reviewPromptDue(forced = false, settled = true, waiting = 9, askedAt = 3, now = now + 60_000, quietUntil = quietUntil))
        assertTrue(reviewPromptDue(forced = false, settled = true, waiting = 9, askedAt = 3, now = quietUntil, quietUntil = quietUntil))
        assertTrue(REVIEW_LATER_MS == 4 * 60 * 60 * 1000L)
    }

    @Test fun reviewAllInSettingsStillOpensItAtOnce() {
        assertTrue(reviewPromptDue(forced = true, settled = false, waiting = 0, askedAt = 0, now = now, quietUntil = now + REVIEW_LATER_MS))
    }

    @Test fun withoutLaterItAsksWhenMoreAreWaiting() {
        assertTrue(reviewPromptDue(forced = false, settled = true, waiting = 2, askedAt = 1, now = now, quietUntil = 0))
        assertFalse(reviewPromptDue(forced = false, settled = true, waiting = 1, askedAt = 1, now = now, quietUntil = 0))
        assertFalse(reviewPromptDue(forced = false, settled = false, waiting = 2, askedAt = 1, now = now, quietUntil = 0))
    }
}
