package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** When a film is over although the player doesn't say so (D-178), looked at twice a second as the player's screen does. */
class PastItsEndTest {
    private val end = PastItsEnd()
    private var now = 10_000L

    /** Whether the film is past its length, and how much has been decoded and shown so far. */
    private fun past(done: Int) = true to done
    private fun before(done: Int) = false to done

    /** The numbers of the [looks], from 0, at which the film was over. */
    private fun over(vararg looks: Pair<Boolean, Int>): List<Int> = looks.indices.filter { i ->
        now += 500
        end.look(now, looks[i].first, looks[i].second)
    }

    @Test fun aSecondInWhichNothingComesIsTheEnd() {
        assertEquals(listOf(3), over(before(100), past(110), past(110), past(110)))
    }

    @Test fun itIsSaidOnce() {
        assertEquals(listOf(2), over(past(110), past(110), past(110), past(110), past(110), past(110), past(110)))
    }

    @Test fun picturesThatStillComePutItOff() {
        assertEquals(listOf(4), over(past(110), past(111), past(112), past(112), past(112)))
    }

    /** Its file names a length that is too short. */
    @Test fun aFilmThatGoesOnPastItsLengthIsNotOver() {
        assertEquals(emptyList<Int>(), over(*Array(200) { past(100 + it) }))
    }

    /** Paused, or it waits for the line. */
    @Test fun beforeItsEndAFilmMayStandStill() {
        assertEquals(emptyList<Int>(), over(*Array(200) { before(100) }))
    }

    @Test fun aPauseStartsTheSecondAnew() {
        assertEquals(listOf(5), over(past(110), past(110), before(110), past(110), past(110), past(110)))
    }

    @Test fun theNextFilmHasAnEndOfItsOwn() {
        assertEquals(listOf(2, 7), over(past(110), past(110), past(110), before(111), before(200), past(300), past(300), past(300)))
    }
}
