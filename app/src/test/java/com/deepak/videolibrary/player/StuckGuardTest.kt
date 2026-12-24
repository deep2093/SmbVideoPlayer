package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What follows when a film with smoothing sticks ([StuckWatch] says when): the player is built anew. At once where
 * the film loads and loads after a jump; where the picture stands, only when it still stands two seconds later.
 */
class StuckGuardTest {
    private val guard = StuckGuard()

    @Test fun aFilmThatLoadsAndLoadsAfterAJumpIsBuiltAnewAtOnce() {
        assertEquals("loading", guard.second(nowMs = 10_000, stuck = "loading", shown = 0, playing = false))
    }

    /** A finished picture that only waits for its time comes within about three seconds: the guard gives it two more than the four the watch waited. */
    @Test fun aPictureThatStandsIsGivenTwoMoreSeconds() {
        assertNull(guard.second(nowMs = 10_000, stuck = "standing", shown = 0, playing = true))
        assertNull(guard.second(nowMs = 11_000, stuck = null, shown = 0, playing = true))
        assertEquals("standing", guard.second(nowMs = 12_000, stuck = null, shown = 0, playing = true))
    }

    @Test fun aPictureThatComesInBetweenEndsIt() {
        assertNull(guard.second(nowMs = 10_000, stuck = "standing", shown = 0, playing = true))
        assertNull(guard.second(nowMs = 11_000, stuck = null, shown = 1, playing = true))
        repeat(10) { assertNull(guard.second(nowMs = 12_000 + it * 1000L, stuck = null, shown = 0, playing = true)) }
    }

    @Test fun aPauseInBetweenEndsIt() {
        assertNull(guard.second(nowMs = 10_000, stuck = "standing", shown = 0, playing = true))
        assertNull(guard.second(nowMs = 11_000, stuck = null, shown = 0, playing = false))
        repeat(10) { assertNull(guard.second(nowMs = 12_000 + it * 1000L, stuck = null, shown = 0, playing = true)) }
    }

    @Test fun itSaysSoOnce() {
        guard.second(nowMs = 10_000, stuck = "standing", shown = 0, playing = true)
        guard.second(nowMs = 11_000, stuck = null, shown = 0, playing = true)
        assertEquals("standing", guard.second(nowMs = 12_000, stuck = null, shown = 0, playing = true))
        repeat(10) { assertNull(guard.second(nowMs = 13_000 + it * 1000L, stuck = null, shown = 0, playing = true)) }
    }

    @Test fun withoutAWordFromTheWatchNothingFollows() {
        repeat(30) { assertNull(guard.second(nowMs = it * 1000L, stuck = null, shown = 0, playing = true)) }
    }
}
