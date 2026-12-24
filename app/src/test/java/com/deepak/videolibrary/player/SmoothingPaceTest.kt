package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which finished picture the smoothing's worker makes next: one whose time can no longer be reached is left out, and
 * the worker goes on with the first that can be, so that no work is done for pictures nobody will see.
 */
class SmoothingPaceTest {
    private val pace = SmoothingPace()

    /** Outputs lie a beat apart, the first one at one second. */
    private fun timeOf(index: Int) = 1_000_000L + index * 1_000_000L / 60

    /** One decision: the worker would make [index] now, the player's place is [placeUs], a picture takes [costUs]. */
    private fun next(index: Int, placeUs: Long, costUs: Long = 15_000, lastHeld: Int = 1_000, lastOfFilm: Int? = null) =
        pace.next(index, placeUs, costUs, lastHeld, lastOfFilm, ::timeOf)

    /** The decision before, so that the place is seen to move. */
    private fun moving(placeUs: Long) { next(1, placeUs - 10_000) }

    @Test fun anOutputThatCanStillBeReachedIsMade() {
        moving(1_150_000)
        assertEquals(10, next(10, placeUs = 1_150_000)) // done at 1,165,000, due at 1,166,667
    }

    @Test fun eightMillisecondsLateIsStillMade() {
        moving(1_159_666)
        assertEquals(10, next(10, placeUs = 1_159_666)) // done at 1,174,666, due at 1,166,666: 8.0 ms late
        moving(1_159_667)
        assertEquals(11, next(10, placeUs = 1_159_667, lastHeld = 11)) // a millionth of a second more: left out
    }

    /** It is left out, and the worker goes on with the first output that lies a beat after the moment it would be done. */
    @Test fun anOutputThatWouldComeTooLateIsLeftOutForTheFirstThatIsInTime() {
        moving(1_170_000)
        assertEquals(13, next(10, placeUs = 1_170_000)) // done at 1,185,000; with a beat's margin 1,201,667; output 13 is due at 1,216,667
    }

    /**
     * More than a second late is not this rule's business: Media3 then skips to a key picture itself. It also means
     * that a place that were told on another clock than the outputs' times could do no harm.
     */
    @Test fun anOutputMoreThanASecondLateIsLeftToMedia3() {
        moving(2_100_000)
        assertEquals(13, next(10, placeUs = 2_100_000, lastHeld = 13)) // 0.95 s late: left out
        moving(2_200_000)
        assertEquals(10, next(10, placeUs = 2_200_000, lastHeld = 13)) // 1.05 s late: made
    }

    /** For the log: by how much the output would have come late. */
    @Test fun itTellsHowLateTheOutputWouldHaveCome() {
        moving(1_170_000)
        next(10, placeUs = 1_170_000)
        assertEquals(18_334, pace.lateUs) // done at 1,185,000, due at 1,166,666
    }

    @Test fun theFirstOutputOfARunIsNeverLeftOut() {
        moving(5_000_000)
        assertEquals(0, next(0, placeUs = 5_000_000))
    }

    @Test fun nothingIsLeftOutPastWhatTheEngineHolds() {
        moving(1_170_000)
        assertEquals(11, next(10, placeUs = 1_170_000, lastHeld = 11))
        moving(1_170_000)
        assertEquals(10, next(10, placeUs = 1_170_000, lastHeld = 9)) // it holds nothing further: the next one is made
    }

    @Test fun nothingIsLeftOutPastTheFilmsEnd() {
        moving(1_170_000)
        assertEquals(12, next(10, placeUs = 1_170_000, lastOfFilm = 12))
    }

    /** A pause, or a film that loads: the place is where it was at the decision before. */
    @Test fun whileThePlayersPlaceStandsNothingIsLeftOut() {
        next(9, placeUs = 1_170_000)
        assertEquals(10, next(10, placeUs = 1_170_000))
    }

    @Test fun beforeThePlayerHasToldAPlaceNothingIsLeftOut() {
        assertEquals(10, next(10, placeUs = Long.MIN_VALUE))
        assertEquals(10, next(10, placeUs = 1_170_000)) // the first place told: not yet seen to move
    }

    /**
     * A worker that needs 15 ms for a picture, a little less than a beat, and has fallen 100 ms behind: it leaves a run
     * of outputs out once, and every picture after that is in time.
     */
    @Test fun aDelayIsShedOnceAndThenEveryPictureIsInTime() {
        var nowUs = timeOf(1) + 100_000
        var index = 1
        var timesLeftOut = 0
        var leftOut = 0
        var lateAfterwards = 0L
        moving(nowUs)
        repeat(200) {
            val to = next(index, placeUs = nowUs)
            if (to > index) { timesLeftOut++; leftOut += to - index }
            nowUs += 15_000 // the picture is made
            if (timesLeftOut > 0) lateAfterwards = maxOf(lateAfterwards, nowUs - timeOf(to))
            index = to + 1
            nowUs = maxOf(nowUs, timeOf(index) - 30_000) // ahead of time it waits, as for a free texture
        }
        assertEquals(1, timesLeftOut)
        assertTrue("left out $leftOut", leftOut in 6..8)
        assertTrue("late afterwards by $lateAfterwards us", lateAfterwards <= 8_000)
    }

    /** What a picture takes at the moment: the first one as it is, then each new one moves it by an eighth. */
    @Test fun whatAPictureTakesFollowsTheLastOnes() {
        assertEquals(16_000, SmoothingPace.cost(before = 0, tookUs = 16_000))
        assertEquals(9_000, SmoothingPace.cost(before = 8_000, tookUs = 16_000))
        var cost = 16_000L
        repeat(40) { cost = SmoothingPace.cost(cost, 8_000) }
        assertTrue("after forty quick ones $cost", cost in 8_000..8_100)
    }

    /**
     * The engine keeps its last 32 film pictures and refuses one that was overwritten. Film pictures are let in while
     * fewer than the path's limit lie ahead of the one the worker's output is at. However far the worker goes on at
     * once, the film pictures the engine may still be reading for the outputs before stay in the store, eight to spare.
     */
    @Test fun leavingOutNeverLetsAFilmPictureBeOverwrittenThatTheEngineMayStillRead() {
        val paths = listOf(
            NativeSvpTuning.GPU_CREDIT to NativeSvpTuning.GPU_AHEAD,
            NativeSvpTuning.ADRENO_GPU_CREDIT to NativeSvpTuning.ADRENO_GPU_AHEAD,
            NativeSvpTuning.CPU_CREDIT to NativeSvpTuning.CPU_AHEAD,
        )
        var reached = 0
        for ((credit, ahead) in paths) for ((num, den) in listOf(24L to 1L, 24000L to 1001L, 25L to 1L, 30L to 1L, 50L to 1L)) {
            for (index in 1..400) {
                val at = (index * num / (60 * den)).toInt() // the film picture the output lies at
                val count = at + credit // as many film pictures as can be in
                val last = SmoothingPace.lastHeld(count, num, den, ahead)
                if (last <= index) continue
                reached++
                val atThen = ((last + 1) * num / (60 * den)).toInt() // after the output gone on with is handed over
                val oldestKept = atThen + credit - NativeSvpStream.SLOTS // older ones can be overwritten from now on
                assertTrue("credit=$credit rate=$num/$den output=$index: kept from $oldestKept, read from $at", oldestKept <= at - 8)
            }
        }
        assertTrue("no case could go on at all", reached > 1_000)
    }

    @Test fun theLastOutputTheEngineHoldsThePicturesFor() {
        // A film of 24: with 5 film pictures (4 steps of 2.5 outputs) and 2 outputs read ahead, output 8 is the last.
        assertEquals(8, SmoothingPace.lastHeld(count = 5, fpsNum = 24, fpsDen = 1, ahead = 2))
        assertEquals(7, SmoothingPace.lastHeld(count = 5, fpsNum = 24000, fpsDen = 1001, ahead = 3))
        assertEquals(-3, SmoothingPace.lastHeld(count = 1, fpsNum = 24, fpsDen = 1, ahead = 3)) // one picture: none
    }
}
