package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /** One decision: the worker would make [index] now; the player's place was [placeUs] when it last moved, [agoUs] ago. */
    private fun next(index: Int, placeUs: Long, agoUs: Long = 0, costUs: Long = 15_000, last: Int = 1_000, lastOfFilm: Int? = null) =
        pace.next(index, placeUs, agoUs, costUs, last, lastOfFilm, ::timeOf)

    @Test fun anOutputThatCanStillBeReachedIsMade() =
        assertEquals(10, next(10, placeUs = 1_150_000)) // done at 1,165,000, due at 1,166,666

    @Test fun eightMillisecondsLateIsStillMade() {
        assertEquals(10, next(10, placeUs = 1_159_666)) // done at 1,174,666: 8.0 ms late
        assertEquals(11, next(10, placeUs = 1_159_667, last = 11)) // a millionth of a second more: left out
    }

    /** It is left out, and the worker goes on with the first output that lies a beat after the moment it would be done. */
    @Test fun anOutputThatWouldComeTooLateIsLeftOutForTheFirstThatIsInTime() =
        assertEquals(13, next(10, placeUs = 1_170_000)) // done at 1,185,000; a beat on 1,201,667; output 13 is due at 1,216,666

    /** The place is told every hundredth of a second or so, and has moved on by the time since. */
    @Test fun thePlaceHasMovedOnSinceItWasTold() {
        assertEquals(10, next(10, placeUs = 1_150_000))
        assertEquals(12, next(10, placeUs = 1_150_000, agoUs = 10_000)) // done at 1,175,000: 8.3 ms late; output 12 is due at 1,200,000
    }

    /** A pause, or a film that loads: the place has not moved for more than a twentieth of a second. */
    @Test fun whileThePlayersPlaceStandsNothingIsLeftOut() {
        assertTrue(next(10, placeUs = 1_130_000, agoUs = 50_000) > 10)
        assertEquals(10, next(10, placeUs = 1_130_000, agoUs = 50_001))
        assertEquals(10, next(10, placeUs = 1_170_000, agoUs = 3_000_000))
    }

    @Test fun beforeThePlayerHasToldAPlaceNothingIsLeftOut() =
        assertEquals(10, next(10, placeUs = Long.MIN_VALUE))

    /** Media3 waits for the first picture of a run after a jump, however late it is. */
    @Test fun theFirstOutputOfARunIsNeverLeftOut() =
        assertEquals(0, next(0, placeUs = 1_170_000)) // 185 ms after it was due

    @Test fun nothingIsLeftOutPastTheLastOutputTheWorkerMayGoOnWith() {
        assertEquals(11, next(10, placeUs = 1_170_000, last = 11))
        assertEquals(10, next(10, placeUs = 1_170_000, last = 9)) // none further: the next one is made
    }

    @Test fun nothingIsLeftOutPastTheFilmsEnd() =
        assertEquals(12, next(10, placeUs = 1_170_000, lastOfFilm = 12))

    /**
     * More than five seconds late is not this rule's business: the film is then far from its place for another reason.
     * It also means that a place that were told on another clock than the outputs' times could do no harm.
     */
    @Test fun anOutputFarBehindIsMadeAllTheSame() {
        assertEquals(13, next(10, placeUs = 6_100_000, last = 13)) // 4.95 s late: left out
        assertEquals(10, next(10, placeUs = 6_200_000, last = 13)) // 5.05 s late: made
    }

    /** For the log: by how much the output would have come late. */
    @Test fun itTellsHowLateTheOutputWouldHaveCome() {
        next(10, placeUs = 1_170_000)
        assertEquals(18_334, pace.lateUs) // done at 1,185,000, due at 1,166,666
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

    // ---- How late the worker would be had it left nothing out: what the watch judges such a second by ----

    /** The work it saves itself by leaving out is what it would be behind by: three pictures of 15 ms each. */
    @Test fun leavingOutSavesTheWorkOfThePicturesLeftOut() {
        assertEquals(13, next(10, placeUs = 1_170_000))
        assertEquals(45_000L, pace.savedUs)
        // Output 13 is done at 1,185,000 and due at 1,216,666: 31.7 ms early. Without leaving out it came 13.3 ms late.
        assertEquals(13_334L, pace.lateWithoutUs)
        assertTrue(pace.lateWithout)
    }

    @Test fun aWorkerThatLeftNothingOutIsAsLateAsItIs() {
        assertEquals(10, next(10, placeUs = 1_150_000)) // done at 1,165,000, due at 1,166,666
        assertEquals(0L, pace.savedUs)
        assertEquals(-1_666L, pace.lateWithoutUs)
        assertFalse(pace.lateWithout)
    }

    /** While it waits for a free texture it has time to spare: without leaving out it would have made up for it then. */
    @Test fun waitingForAFreeTextureMakesUpForWhatWasLeftOut() {
        next(10, placeUs = 1_170_000)
        pace.waited(30_000)
        assertEquals(15_000L, pace.savedUs)
        pace.waited(30_000)
        assertEquals(0L, pace.savedUs)
        assertEquals(14, next(14, placeUs = 1_200_000)) // done at 1,215,000, due at 1,233,333
        assertFalse(pace.lateWithout)
    }

    /** A worker that never has time to spare stays behind by all it has left out: every picture would have come late. */
    @Test fun withoutTimeToSpareEveryPictureAfterwardsWouldHaveComeLate() {
        next(10, placeUs = 1_170_000)
        assertEquals(14, next(14, placeUs = 1_215_000)) // done at 1,230,000, due at 1,233,333: in time as it is
        assertEquals(41_667L, pace.lateWithoutUs)
        assertTrue(pace.lateWithout)
    }

    /** A worker that has kept up for a second, nothing left out, has made up for it in all that matters: it is forgotten. */
    @Test fun afterASecondOfKeepingUpWhatWasSavedIsForgotten() {
        next(10, placeUs = 1_170_000)
        for (i in 14 until 14 + SmoothingPace.KEPT_UP - 1) {
            assertEquals(i, next(i, placeUs = timeOf(i) - 20_000)) // done 5 ms before its time
            assertEquals(45_000L, pace.savedUs)
        }
        next(14 + SmoothingPace.KEPT_UP - 1, placeUs = timeOf(14 + SmoothingPace.KEPT_UP - 1) - 20_000)
        assertEquals(0L, pace.savedUs)
        assertFalse(pace.lateWithout)
    }

    /** Where it has to leave out again before a second is over, nothing is forgotten: the size is still too much. */
    @Test fun whileItGoesOnLeavingOutNothingIsForgotten() {
        next(10, placeUs = 1_170_000)
        for (i in 14 until 50) next(i, placeUs = timeOf(i) - 20_000)
        assertTrue(next(50, placeUs = timeOf(50) + 5_000) > 50)
        val saved = pace.savedUs
        assertTrue("saved $saved", saved > 45_000L)
        for (i in 60 until 60 + SmoothingPace.KEPT_UP - 1) next(i, placeUs = timeOf(i) - 20_000)
        assertEquals(saved, pace.savedUs)
    }

    /** What one decision counts for the watch: the outputs left out, and the one made now if it would have come late without that. */
    @Test fun aDecisionCountsWhatItLeftOutAndWhatWouldHaveComeLate() {
        next(10, placeUs = 1_170_000) // three left out, and output 13 would have come 13 ms late
        assertEquals(4, pace.lateNow)
        next(14, placeUs = 1_215_000) // nothing left out; behind by what was saved
        assertEquals(1, pace.lateNow)
        assertEquals(0, SmoothingPace().also { it.next(10, 1_150_000, 0, 15_000, 1_000, null, ::timeOf) }.lateNow)
    }

    /** The two counts are kept as one, so that the player's screen reads both from the same moment. */
    @Test fun whatWasLeftOutAndWhatWouldHaveComeLateAreReadTogether() {
        val count = LeftOutCount()
        val before = count.now()
        count.add(leftOut = 3, late = 4)
        count.add(leftOut = 0, late = 1)
        count.add(leftOut = 0, late = 0)
        val now = count.now()
        assertEquals(3, LeftOutCount.leftOut(before, now))
        assertEquals(5, LeftOutCount.late(before, now))
        assertEquals(0, LeftOutCount.leftOut(now, count.now()))
        assertEquals(0, LeftOutCount.late(now, count.now()))
    }

    /** The first output of a run, and one whose lateness can't be told, would not have come late for all the worker knows. */
    @Test fun whereTheLatenessCannotBeToldNothingWouldHaveComeLate() {
        next(0, placeUs = 9_000_000)
        assertFalse(pace.lateWithout)
        next(10, placeUs = Long.MIN_VALUE)
        assertFalse(pace.lateWithout)
    }

    /** What a picture takes at the moment: the first one as it is, then each new one moves it by an eighth. */
    @Test fun whatAPictureTakesFollowsTheLastOnes() {
        assertEquals(16_000, SmoothingPace.cost(before = 0, tookUs = 16_000))
        assertEquals(9_000, SmoothingPace.cost(before = 8_000, tookUs = 16_000))
        var cost = 16_000L
        repeat(40) { cost = SmoothingPace.cost(cost, 8_000) }
        assertTrue("after forty quick ones $cost", cost in 8_000..8_100)
    }

    /** The engine's call can wait for a film picture; that is not work, and counts as two beats at most. */
    @Test fun aLongWaitInsideAPictureCountsAsTwoBeatsAtMost() {
        assertEquals(33_333, SmoothingPace.cost(before = 0, tookUs = 500_000))
        assertEquals(11_166, SmoothingPace.cost(before = 8_000, tookUs = 500_000))
    }

    @Test fun theLastOutputTheEngineHoldsThePicturesFor() {
        // A film of 24: with 5 film pictures (4 steps of 2.5 outputs) and 2 outputs read ahead, output 8 is the last.
        assertEquals(8, SmoothingPace.lastHeld(count = 5, fpsNum = 24, fpsDen = 1, ahead = 2))
        assertEquals(7, SmoothingPace.lastHeld(count = 5, fpsNum = 24000, fpsDen = 1001, ahead = 3))
        assertEquals(-3, SmoothingPace.lastHeld(count = 1, fpsNum = 24, fpsDen = 1, ahead = 3)) // one picture: none
    }

    /** How far the worker may go on at once so that the engine's store stays in order: by 4, 6 or 8 film pictures. */
    @Test fun theLastOutputThatKeepsTheStoreInOrder() {
        // A film of 24, output 10 lies at film picture 4. With 12 let in at most it may move on to film picture 8: output 21.
        assertEquals(21, SmoothingPace.lastSafe(index = 10, fpsNum = 24, fpsDen = 1, credit = 12))
        assertEquals(26, SmoothingPace.lastSafe(index = 10, fpsNum = 24, fpsDen = 1, credit = 10))
        assertEquals(31, SmoothingPace.lastSafe(index = 10, fpsNum = 24, fpsDen = 1, credit = 8))
    }

    /**
     * The engine keeps its last 32 film pictures and refuses one that was overwritten. Film pictures are let in while
     * fewer than the path's limit lie ahead of the one the worker's output is at, and one arrival can bring 16 (a film
     * picture and the beats it fills). Worked out for the most that can be in, before and after: however far the worker
     * goes on at once, the film picture its output lay at, and the one before, are still in the store. The engine may
     * still be reading those on its own threads for the outputs it had begun.
     */
    @Test fun leavingOutNeverLetsAFilmPictureBeOverwrittenThatTheEngineMayStillRead() {
        val paths = listOf(
            NativeSvpTuning.GPU_CREDIT to NativeSvpTuning.GPU_AHEAD,
            NativeSvpTuning.ADRENO_GPU_CREDIT to NativeSvpTuning.ADRENO_GPU_AHEAD,
            NativeSvpTuning.CPU_CREDIT to NativeSvpTuning.CPU_AHEAD,
        )
        var reached = 0
        var furthest = 0
        for ((credit, ahead) in paths) for ((num, den) in listOf(24L to 1L, 24000L to 1001L, 25L to 1L, 30L to 1L, 50L to 1L)) {
            for (index in 1..400) for (filled in listOf(0, SmoothingPace.MAX_PUSH - 1)) {
                val at = (index * num / (60 * den)).toInt() // the film picture the output lies at
                val count = at + credit + filled // what can be in: the limit, and an arrival that filled missed beats
                val last = minOf(SmoothingPace.lastHeld(count, num, den, ahead), SmoothingPace.lastSafe(index, num, den, credit))
                if (last <= index) continue
                reached++
                furthest = maxOf(furthest, last - index)
                val atThen = ((last + 1) * num / (60 * den)).toInt() // once the output gone on with is handed over
                val countThen = atThen + credit - 1 + SmoothingPace.MAX_PUSH // the most that can be in after that
                val oldestKept = countThen - NativeSvpStream.SLOTS
                assertTrue("credit=$credit rate=$num/$den output=$index to=$last: kept from $oldestKept, read from ${at - 1}", oldestKept <= at - 1)
            }
        }
        assertTrue("no case could go on at all", reached > 1_000)
        assertTrue("the furthest was $furthest outputs", furthest >= 15)
    }

    /** The renderer tells the place at each of its rounds. It counts as moving from its second value on. */
    @Test fun thePlaceCountsAsMovingFromItsSecondValueOn() {
        val first = PlaceSeen.UNKNOWN.then(placeUs = 1_000_000, nowNs = 7_000_000_000)
        assertEquals(Long.MAX_VALUE, first.ageUs(nowNs = 7_000_001_000)) // told once: not yet seen to move
        assertTrue(first.then(placeUs = 1_000_000, nowNs = 7_010_000_000) === first) // the same place again: nothing new
        val second = first.then(placeUs = 1_010_000, nowNs = 7_010_000_000)
        assertEquals(1_010_000, second.us)
        assertEquals(3_000, second.ageUs(nowNs = 7_013_000_000))
        assertEquals(0, second.ageUs(nowNs = 7_009_000_000)) // never before its time
        assertEquals(10, next(10, placeUs = first.us + 170_000, agoUs = first.ageUs(7_000_001_000))) // not seen to move: nothing is left out
    }

    /** Something due from an output on is done once: also when that very output was left out, and not again when nothing came of it. */
    @Test fun whatIsDueFromAnOutputOnIsDoneOnce() {
        val once = OnceFrom(30)
        assertFalse(once.now(29))
        assertTrue(once.now(34))
        assertFalse(once.now(35))
        assertFalse(once.now(30))
    }
}
