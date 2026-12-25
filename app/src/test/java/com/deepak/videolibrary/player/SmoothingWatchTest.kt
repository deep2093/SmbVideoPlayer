package com.deepak.videolibrary.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The watch over the smoothing while a film plays: when its level goes down a step, when it comes up again, which
 * size it calls failed, and what heat allows. Asked once a second by the player's screen.
 */
class SmoothingWatchTest {
    private var watch = SmoothingWatch()
    private var now = 100_000L
    private var position = 0L
    private var run = 1

    /**
     * One second of a film of 24 pictures that plays at its own speed, [fps] pictures shown. Unless said otherwise
     * the engine got the film's pictures at their rate and its worker had no time to spare.
     */
    private fun second(
        fps: Float, level: Int = 2, target: Int = 2, playing: Boolean = true, speed: Float = 1f, fed: Boolean = true,
        canLeaveTheChip: Boolean = false, moved: Long = 1000L, film: Pair<Int, Int> = 0 to 0, failed: Long = 0, fullSize: Boolean = true,
        settledSize: Boolean = false, inputs: Int = 24, filmFps: Float = 24f, workerWaitMs: Float = 0f, panelOpen: Boolean = false,
        hdr: Boolean = false, asking: Boolean = false, engine: Pair<Int, Int> = 0 to 0, leftOut: Int = 0, lateWithout: Float = 0f,
    ): SmoothingWatch.Step? {
        now += 1000L
        position += moved
        return watch.second(SmoothingWatch.Second(now, playing, speed, fed, position, fps, level, target, canLeaveTheChip,
            film.first, film.second, failed, fullSize, settledSize, run, inputs, filmFps, workerWaitMs, panelOpen,
            hdr, asking, engine.first, engine.second, leftOut, lateWithout))
    }

    /** The three seconds after a start in which nothing is judged. */
    private fun waited() = repeat(3) { assertNull(second(60f)) }

    // ---- When the level goes down ----

    @Test fun twoSecondsInARowWithMoreThanTenPicturesMissingTakeTheLevelDownAStep() {
        waited()
        assertNull(second(49f))
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 39), second(30.9f))
    }

    @Test fun fiftyPicturesASecondAreNoHardSecond() {
        waited()
        assertNull(second(50f)); assertNull(second(50f))
    }

    /**
     * The worker left pictures out and so showed 52 of 60; without that every picture of the second would have come
     * too late. The second is judged as it had been then, and two of them in a row take the level down.
     */
    @Test fun whereTheWorkerLeftPicturesOutTheSecondIsJudgedAsItHadBeenWithoutThat() {
        waited()
        assertNull(second(52f, leftOut = 8, lateWithout = 60f))
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 52), second(52f, leftOut = 8, lateWithout = 60f))
    }

    /** A few left out once, and what followed them in time: no hard second, whichever way it is counted. */
    @Test fun aFewPicturesLeftOutAreNoHardSecond() {
        waited()
        repeat(5) { assertNull(second(54f, leftOut = 6, lateWithout = 9f)) }
    }

    /** The worker keeps up again and shows every picture: what would have been without leaving out no longer counts. */
    @Test fun aSecondInWhichNothingWasLeftOutIsJudgedByWhatWasShown() {
        waited()
        assertNull(second(52f, leftOut = 8, lateWithout = 60f))
        repeat(30) { assertNull(second(60f, leftOut = 0, lateWithout = 60f)) }
    }

    /** More than was shown can't be missing: a second with pictures left out is never judged better than by what was shown. */
    @Test fun leavingOutNeverMakesASecondBetterThanWhatWasShown() {
        waited()
        assertNull(second(30f, leftOut = 3, lateWithout = 4f))
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 30), second(30f, leftOut = 3, lateWithout = 4f))
    }

    /** The size that failed is told as without leaving out: the engine's own doing, at the size it worked in. */
    @Test fun aStepDownWithPicturesLeftOutSaysWhichSizeFailed() {
        waited()
        assertNull(second(50f, level = 3, target = 3, film = fourK, leftOut = 10, lateWithout = 60f))
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 50, failedPixels = topSizeOfFourK),
            second(50f, level = 3, target = 3, film = fourK, leftOut = 10, lateWithout = 60f))
    }

    @Test fun aSingleBadSecondIsAHiccupAndLeadsToNothing() {
        waited()
        assertNull(second(20f))
        repeat(30) { assertNull(second(60f)) }
    }

    /** Over ten seconds a single second counts ten missing pictures at most: three bad ones among them are too many. */
    @Test fun threeBadSecondsWithinTenTakeItDown() {
        waited()
        for (fps in listOf(20f, 60f, 60f, 20f, 60f, 60f, 20f, 60f, 60f)) assertNull(second(fps))
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 48), second(60f))
    }

    @Test fun anEngineAtFiftySevenIsLeftAloneForTenSecondsAndThenTakenDownOnce() {
        waited()
        repeat(9) { assertNull(second(57f)) }
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 57), second(57f))
        repeat(200) { assertNull(second(60f, level = 1, target = 1)) }
    }

    @Test fun atFiftyEightNothingHappens() {
        waited()
        repeat(300) { assertNull(second(58f)) }
    }

    @Test fun nothingIsJudgedInTheFirstThreeSecondsOfPlaying() {
        repeat(3) { assertNull(second(10f)) }
        assertNull(second(10f))
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f))
    }

    @Test fun afterAStepDownTheWaitRunsAnew() {
        waited()
        second(10f)
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f))
        repeat(4) { assertNull(second(10f, level = 1)) } // three seconds of waiting, then one hard one
        assertEquals(SmoothingWatch.Step.Down(to = 0, fps = 10), second(10f, level = 1))
    }

    @Test fun atTheLowestLevelASnapdragonsChipIsLeftForTheProcessor() {
        waited()
        second(10f, level = 0, canLeaveTheChip = true)
        assertEquals(SmoothingWatch.Step.LeaveTheChip, second(10f, level = 0, canLeaveTheChip = true))
    }

    /** The last step: nothing smaller is left and no other engine. After a second deep fall this film plays without smoothing. */
    @Test fun atTheLowestLevelElsewhereSmoothingGoesOffForTheFilmAfterTwoDeepFalls() {
        waited()
        second(10f, level = 0)
        assertNull(second(10f, level = 0))
        repeat(4) { assertNull(second(10f, level = 0)) } // three seconds of waiting, then one hard one
        assertEquals(SmoothingWatch.Step.Off, second(10f, level = 0))
    }

    /** The two deep falls belong together: one, and another a long while later or after a new run of the engine, don't add up. */
    @Test fun twoDeepFallsFarApartDoNotAddUp() {
        waited()
        second(10f, level = 0)
        assertNull(second(10f, level = 0))
        repeat(120) { assertNull(second(60f, level = 0)) }
        second(10f, level = 0)
        assertNull(second(10f, level = 0)) // the first one again
        run++
        repeat(4) { assertNull(second(10f, level = 0)) }
        assertNull(second(10f, level = 0)) // and after a new run the first one again
        repeat(4) { assertNull(second(10f, level = 0)) }
        assertEquals(SmoothingWatch.Step.Off, second(10f, level = 0))
    }

    /** Only when the engine itself was the cause: a film that arrives slowly keeps its smoothing. */
    @Test fun theLastStepIsNotTakenForAFilmThatArrivesSlowly() {
        waited()
        repeat(60) { assertNull(second(10f, level = 0, inputs = 12, asking = true)) }
    }

    /** Nearly 60 is nearly smooth: a film that only misses a few pictures at the smallest size keeps its smoothing. */
    @Test fun theLastStepIsNotTakenForAFilmThatPlaysNearlyEvenly() {
        waited()
        repeat(300) { assertNull(second(57f, level = 0)) }
        repeat(60) { assertNull(second(48f, level = 0)) } // falls, but not deep ones
    }

    /** Smoothing is switched off by a film's name: a smaller copy that struggles must not take it from the film itself. */
    @Test fun theLastStepIsNotTakenWhileASmallerCopyPlays() {
        waited()
        repeat(60) { assertNull(second(10f, level = 0, fullSize = false)) }
    }

    @Test fun aPauseAnotherSpeedAnEngineWithoutPicturesAndAJumpEachStartTheWaitAnew() {
        for (other in listOf<() -> SmoothingWatch.Step?>(
            { second(10f, playing = false) },
            { second(10f, speed = 2f) },
            { second(10f, fed = false) },
            { second(10f, moved = 60_000L) },
            { second(10f, moved = -30_000L) },
        )) {
            waited()
            second(10f)
            assertNull(other())
            repeat(4) { assertNull(second(10f)) } // three seconds of waiting, then one hard one
            assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f))
        }
    }

    /** Another level, a turned screen and the way back from the background each open the engine anew. */
    @Test fun aNewRunOfTheEngineStartsTheWaitAnew() {
        waited()
        second(10f)
        run++
        repeat(3) { assertNull(second(10f)) }
        assertNull(second(10f))
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f))
    }

    /** A second that is up to two and a half seconds off its own length is no jump: the count goes on. */
    @Test fun aSecondThatIsALittleOffIsNoJump() {
        waited()
        second(10f)
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f, moved = 3400L))
    }

    /** A stall of the chip's driver is handled by the screen; for the watch the wait runs anew, and the hard second before it stays. */
    @Test fun afterAStallTheWaitRunsAnew() {
        waited()
        second(10f)
        watch.stalled()
        repeat(3) { assertNull(second(10f)) }
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f))
    }

    // ---- Which size is called failed ----

    private val fourK = 3840 to 1920
    private val fullHd = 1920 to 1080
    private val topSizeOfFourK = 2560L * 1280

    /** A slow second at the top size. Where fewer film pictures came than the film has, the engine had asked for one and waited ([asking]) unless said otherwise. */
    private fun slowAtTheTop(inputs: Int = 24, filmFps: Float = 24f, workerWaitMs: Float = 0f, panelOpen: Boolean = false, asking: Boolean = true) =
        second(10f, level = 3, target = 3, film = fourK, inputs = inputs, filmFps = filmFps, workerWaitMs = workerWaitMs, panelOpen = panelOpen, asking = asking)

    @Test fun slowSecondsOfTheEnginesOwnDoingSayWhichSizeFailed() {
        waited()
        slowAtTheTop()
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = topSizeOfFourK), slowAtTheTop())
    }

    /** The level still goes down, which heals in minutes; the size is not called failed. */
    @Test fun aFilmThatArrivesSlowlyCallsNoSizeFailed() {
        waited()
        slowAtTheTop(inputs = 12)
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = 0), slowAtTheTop(inputs = 12))
    }

    /** The worker stood idle for want of a free texture: the screen's side held the pictures, as when the screen is turned. */
    @Test fun aWorkerThatWaitedForTheScreenCallsNoSizeFailed() {
        waited()
        slowAtTheTop(workerWaitMs = 600f)
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = 0), slowAtTheTop(workerWaitMs = 600f))
    }

    @Test fun aPanelOverThePictureCallsNoSizeFailed() {
        waited()
        slowAtTheTop(panelOpen = true)
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = 0), slowAtTheTop(panelOpen = true))
    }

    @Test fun oneSuchSecondOfTheTwoIsEnoughToCallNoSizeFailed() {
        waited()
        slowAtTheTop()
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = 0), slowAtTheTop(inputs = 12))
    }

    /**
     * An engine that is far too slow takes the film's pictures only as fast as it gets through them, so fewer come
     * than the film has. It had not asked for one and waited, though: the pictures stood in front of it. That is the
     * engine's own doing.
     */
    @Test fun anEngineTooSlowToTakeTheFilmsPicturesCallsItsSizeFailed() {
        waited()
        slowAtTheTop(inputs = 8, asking = false)
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = topSizeOfFourK), slowAtTheTop(inputs = 8, asking = false))
    }

    /** The size called failed is the one the engine really worked in, which can still be the one before a step. */
    @Test fun theSizeCalledFailedIsTheOneTheEngineWorkedIn() {
        waited()
        second(10f, level = 2, target = 3, film = fourK, engine = 2560 to 1280)
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10, failedPixels = topSizeOfFourK),
            second(10f, level = 2, target = 3, film = fourK, engine = 2560 to 1280))
    }

    @Test fun theFilmsRateCountsFromNineTenthsOfIt() {
        waited()
        slowAtTheTop(inputs = 22)
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = topSizeOfFourK), slowAtTheTop(inputs = 22))
        watch = SmoothingWatch()
        waited()
        slowAtTheTop(inputs = 21)
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = 0), slowAtTheTop(inputs = 21))
    }

    @Test fun theWorkerMayHaveWaitedAFifthOfTheSecond() {
        waited()
        slowAtTheTop(workerWaitMs = 200f)
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = topSizeOfFourK), slowAtTheTop(workerWaitMs = 200f))
        watch = SmoothingWatch()
        waited()
        slowAtTheTop(workerWaitMs = 201f)
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = 0), slowAtTheTop(workerWaitMs = 201f))
    }

    @Test fun whereTheFilmsRateIsNotKnownTwentyPicturesASecondCountAsItsRate() {
        waited()
        slowAtTheTop(inputs = 20, filmFps = 0f)
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = topSizeOfFourK), slowAtTheTop(inputs = 20, filmFps = 0f))
        watch = SmoothingWatch()
        waited()
        slowAtTheTop(inputs = 19, filmFps = 0f)
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = 0), slowAtTheTop(inputs = 19, filmFps = 0f))
    }

    @Test fun overTenSecondsOnlyTheEnginesOwnSecondsCallASizeFailed() {
        waited()
        repeat(9) { assertNull(second(57f, level = 3, target = 3, film = fourK)) }
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 57, failedPixels = topSizeOfFourK), second(57f, level = 3, target = 3, film = fourK))
        watch = SmoothingWatch()
        waited()
        repeat(9) { assertNull(second(57f, level = 3, target = 3, film = fourK, workerWaitMs = 600f)) }
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 57, failedPixels = 0), second(57f, level = 3, target = 3, film = fourK, workerWaitMs = 600f))
    }

    // ---- When the level comes up ----

    @Test fun afterTwoCalmMinutesTheLevelComesUpAStepTowardsTheChosenOne() {
        waited()
        repeat(119) { assertNull(second(60f, level = 1, target = 3)) }
        assertEquals(SmoothingWatch.Step.Up(to = 2), second(58f, level = 1, target = 3))
    }

    @Test fun aHardSecondEndsTheCalm() {
        waited()
        repeat(119) { second(60f, level = 1, target = 3) }
        assertNull(second(40f, level = 1, target = 3))
        repeat(119) { assertNull(second(60f, level = 1, target = 3)) }
        assertEquals(SmoothingWatch.Step.Up(to = 2), second(60f, level = 1, target = 3))
    }

    /** The two calm minutes are two minutes without a break: a pause starts them anew. */
    @Test fun aPauseEndsTheCalm() {
        waited()
        repeat(119) { second(60f, level = 1, target = 3) }
        assertNull(second(60f, level = 1, target = 3, playing = false))
        repeat(3 + 119) { assertNull(second(60f, level = 1, target = 3)) }
        assertEquals(SmoothingWatch.Step.Up(to = 2), second(60f, level = 1, target = 3))
    }

    @Test fun atTheChosenLevelNothingComesUp() {
        waited()
        repeat(300) { assertNull(second(60f, level = 2, target = 2)) }
    }

    @Test fun notWithinThreeMinutesOfAStepDown() {
        waited()
        second(10f, level = 2, target = 2)
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f, level = 2, target = 2))
        // Three seconds of waiting, then 120 calm ones: 123 s after the step, too early. It comes when three minutes are over.
        repeat(180) { assertNull(second(60f, level = 1, target = 2)) }
        assertEquals(SmoothingWatch.Step.Up(to = 2), second(60f, level = 1, target = 2))
    }

    // ---- The size that comes out ----

    @Test fun aPictureIsFittedIntoTheLevelsBoxInFoursAndNeverEnlarged() {
        assertArrayEquals(intArrayOf(2560, 1280), SmoothingWatch.fit(intArrayOf(2560, 1440), 3840, 1920))
        assertArrayEquals(intArrayOf(1920, 1080), SmoothingWatch.fit(intArrayOf(2560, 1440), 1920, 1080))
        assertArrayEquals(intArrayOf(1920, 1012), SmoothingWatch.fit(intArrayOf(1920, 1080), 4096, 2160))
        assertArrayEquals(intArrayOf(1080, 1920), SmoothingWatch.fit(intArrayOf(1920, 1080), 1080, 1920)) // upright: the box is turned
        assertArrayEquals(intArrayOf(4, 4), SmoothingWatch.fit(intArrayOf(1280, 720), 2, 2))
    }

    /**
     * An upright film at the top level: the turned box would be 2560 high, and the engine takes no picture higher
     * than 2160, its margin around the film included. The film is worked in at the size that fits both, in its shape.
     */
    @Test fun anUprightFilmIsNeverWorkedInHigherThanTheEngineTakes() {
        assertArrayEquals(intArrayOf(1204, 2144), SmoothingWatch.fit(intArrayOf(2560, 1440), 2160, 3840))
        assertArrayEquals(intArrayOf(1204, 2144), SmoothingWatch.fit(intArrayOf(2560, 1440), 1440, 2560))
        assertArrayEquals(intArrayOf(1080, 1920), SmoothingWatch.fit(intArrayOf(2560, 1440), 1080, 1920)) // small enough as it is
    }

    /** Whatever a film's shape and the level: the size worked in is one the engine takes, in fours, and not larger than the film. */
    @Test fun everySizeWorkedInIsOneTheEngineTakes() {
        val films = listOf(3840 to 2160, 2160 to 3840, 1440 to 2560, 2560 to 1440, 1080 to 1920, 1920 to 1080, 1080 to 2400, 720 to 1600, 4096 to 2160, 2160 to 4096, 1000 to 1000, 3000 to 3000)
        for (level in 0..3) for ((width, height) in films) {
            val size = SmoothingWatch.fit(NativeSvpTuning.levelSize(level), width, height)
            val what = "level $level, film ${width}x$height: ${size[0]}x${size[1]}"
            assertTrue(what, size[0] >= 4 && size[1] >= 4)
            assertTrue(what, EngineMargin.engine(size[0]) <= NativeSvpStream.MAX_WIDTH && EngineMargin.engine(size[1]) <= NativeSvpStream.MAX_HEIGHT)
            assertTrue(what, size[0] % 4 == 0 && size[1] % 4 == 0)
            assertTrue(what, size[0] <= width && size[1] <= height)
            assertTrue("$what: the shape", kotlin.math.abs(size[0].toDouble() / size[1] - width.toDouble() / height) < 0.01)
        }
    }

    @Test fun aStepDownPassesOverLevelsThatGiveTheSameSize() {
        waited()
        second(10f, level = 3, target = 3, film = fullHd)
        // 1440p and 1080p both give 1920x1080 for this film: the step goes to 900p, and says which size failed.
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10, failedPixels = 1920L * 1080), second(10f, level = 3, target = 3, film = fullHd))
    }

    @Test fun whereNoSmallerSizeIsLeftTheLastStepFollows() {
        val small = 1280 to 720 // every level gives this film its own size
        waited()
        second(10f, level = 3, target = 3, film = small, canLeaveTheChip = true)
        assertEquals(SmoothingWatch.Step.LeaveTheChip, second(10f, level = 3, target = 3, film = small, canLeaveTheChip = true))
        repeat(4) { second(10f, level = 3, target = 3, film = small) }
        assertNull(second(10f, level = 3, target = 3, film = small)) // the first deep fall with nothing left
        repeat(4) { second(10f, level = 3, target = 3, film = small) }
        assertEquals(SmoothingWatch.Step.Off, second(10f, level = 3, target = 3, film = small))
    }

    @Test fun aStepUpPassesOverLevelsThatGiveTheSameSize() {
        waited()
        repeat(119) { assertNull(second(60f, level = 1, target = 3, film = fullHd)) }
        assertEquals(SmoothingWatch.Step.Up(to = 2), second(60f, level = 1, target = 3, film = fullHd))
        // From 1080p to 1440p nothing would change for this film: no step.
        repeat(600) { assertNull(second(60f, level = 2, target = 3, film = fullHd)) }
    }

    // ---- A size that failed ----

    private fun calmUnderTheTop(settledSize: Boolean = false) =
        second(60f, level = 2, target = 3, film = fourK, failed = topSizeOfFourK, settledSize = settledSize)

    @Test fun aSizeThatFailedIsGoneUpIntoOnlyAfterTenCalmMinutes() {
        waited()
        repeat(599) { assertNull(calmUnderTheTop()) }
        assertEquals(SmoothingWatch.Step.Up(to = 3), calmUnderTheTop())
    }

    /** The try from below failed as well: the step down says that the size is settled, and it isn't gone up into again in this film. */
    @Test fun aSizeThatFailsAgainAfterItsSecondTryIsSettled() {
        waited()
        repeat(600) { calmUnderTheTop() }
        repeat(4) { second(10f, level = 3, target = 3, film = fourK, failed = topSizeOfFourK) } // three seconds of waiting, one hard one
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = topSizeOfFourK, settled = true),
            second(10f, level = 3, target = 3, film = fourK, failed = topSizeOfFourK))
        repeat(2_000) { assertNull(calmUnderTheTop()) }
    }

    /** The second try went wrong for another reason than the engine: nothing is settled by it. */
    @Test fun aSecondTryThatAFilmArrivingSlowlySpoiledSettlesNothing() {
        waited()
        repeat(600) { calmUnderTheTop() }
        repeat(4) { second(10f, level = 3, target = 3, film = fourK, failed = topSizeOfFourK, inputs = 12, asking = true) }
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = 0, settled = false),
            second(10f, level = 3, target = 3, film = fourK, failed = topSizeOfFourK, inputs = 12, asking = true))
    }

    /** Settled for this app version: no film goes up into it again, however calm it plays. */
    @Test fun aSettledSizeIsNotTriedAgain() {
        waited()
        repeat(2_000) { assertNull(calmUnderTheTop(settledSize = true)) }
    }

    /** A first failure is not settled: it can heal by itself. */
    @Test fun aFirstFailureIsNotSettled() {
        waited()
        slowAtTheTop()
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 10, failedPixels = topSizeOfFourK, settled = false), slowAtTheTop())
    }

    @Test fun aSizeThatThenHoldsForFiveCalmMinutesIsForgotten() {
        waited()
        repeat(600) { calmUnderTheTop() }
        // Three seconds of waiting after the step, then 300 calm ones.
        repeat(3 + 299) { assertNull(second(60f, level = 3, target = 3, film = fourK, failed = topSizeOfFourK)) }
        assertEquals(SmoothingWatch.Step.Forget, second(60f, level = 3, target = 3, film = fourK, failed = topSizeOfFourK))
        repeat(600) { assertNull(second(60f, level = 3, target = 3, film = fourK)) }
    }

    /** Heat took the level down during the try: the size was not in use for its five minutes, and stays kept. */
    @Test fun aTryThatWasCutShortForgetsNothing() {
        waited()
        repeat(600) { calmUnderTheTop() }
        repeat(3 + 100) { assertNull(second(60f, level = 3, target = 3, film = fourK, failed = topSizeOfFourK)) }
        repeat(1_000) { assertNull(second(60f, level = 2, target = 2, film = fourK, failed = topSizeOfFourK)) }
        repeat(1_000) { assertNull(second(60f, level = 3, target = 3, film = fourK, failed = topSizeOfFourK)) }
    }

    /** The next film of the list is of the other kind, or smaller: its calm seconds say nothing about the size that was tried. */
    @Test fun anotherFilmForgetsNothing() {
        waited()
        repeat(600) { second(60f, level = 2, target = 3, film = fourK, failed = topSizeOfFourK, hdr = true) }
        repeat(3 + 100) { assertNull(second(60f, level = 3, target = 3, film = fourK, failed = topSizeOfFourK, hdr = true)) }
        repeat(1_000) { assertNull(second(60f, level = 3, target = 3, film = fourK, hdr = false)) }
        watch = SmoothingWatch()
        waited()
        repeat(600) { calmUnderTheTop() }
        repeat(3 + 100) { assertNull(second(60f, level = 3, target = 3, film = fourK, failed = topSizeOfFourK)) }
        repeat(1_000) { assertNull(second(60f, level = 3, target = 3, film = fullHd, failed = topSizeOfFourK)) }
    }

    /** A size under the one that failed is no risk: the usual two calm minutes are enough. */
    @Test fun aSizeUnderTheOneThatFailedComesAfterTwoCalmMinutes() {
        waited()
        repeat(119) { assertNull(second(60f, level = 1, target = 3, film = fourK, failed = topSizeOfFourK)) }
        assertEquals(SmoothingWatch.Step.Up(to = 2), second(60f, level = 1, target = 3, film = fourK, failed = topSizeOfFourK))
    }

    @Test fun calmSecondsDoNotCountWhileASmallerCopyPlays() {
        waited()
        repeat(500) { assertNull(second(60f, level = 1, target = 3, film = fourK, fullSize = false)) }
    }

    @Test fun aFilmStartsUnderTheSizeThatFailed() {
        assertEquals(2, SmoothingWatch.startLevel(target = 3, width = 3840, height = 1920, failedPixels = topSizeOfFourK))
        assertEquals(3, SmoothingWatch.startLevel(target = 3, width = 1920, height = 1080, failedPixels = topSizeOfFourK)) // its top size is smaller
        assertEquals(3, SmoothingWatch.startLevel(target = 3, width = 3840, height = 1920, failedPixels = 0))
        assertEquals(1, SmoothingWatch.startLevel(target = 1, width = 3840, height = 1920, failedPixels = topSizeOfFourK))
        assertEquals(0, SmoothingWatch.startLevel(target = 3, width = 3840, height = 1920, failedPixels = 1))
        assertEquals(3, SmoothingWatch.startLevel(target = 3, width = 0, height = 0, failedPixels = topSizeOfFourK)) // size not known yet
    }

    /** What the device check stored allows, for every film alike; 1080p until the check has run. */
    @Test fun theDeviceChecksAnswerIsTheHighestLevelForEveryFilm() {
        assertEquals(2, SmoothingWatch.allowedByCheck(null))
        assertEquals(3, SmoothingWatch.allowedByCheck("3|1440p is the highest level that kept up · level=3 1440p PASS"))
        assertEquals(0, SmoothingWatch.allowedByCheck("0|720p is the highest level that kept up · level=1 900p FAIL · 41.0 fps"))
        assertEquals(0, SmoothingWatch.allowedByCheck("0|720p is the highest level that kept up · for 45 s; lab process killed"))
        // Stored by an earlier version for a check that could not run: no level was measured, so it is no answer.
        assertEquals(2, SmoothingWatch.allowedByCheck("0|720p is the highest level that kept up · "))
        assertEquals(2, SmoothingWatch.allowedByCheck("0|720p is the highest level that kept up · level error: Could not open the engine"))
        assertEquals(2, SmoothingWatch.allowedByCheck("something else"))
        assertEquals(3, SmoothingWatch.allowedByCheck("9|"))
    }

    // ---- Heat ----

    @Test fun whatHeatAllowsDependsOnThePowerMode() {
        // Android's heat status 0 to 4; the levels are 0 (720p) to 3 (1440p). Power mode 0 is Battery, 1 Balanced, 2 Quality.
        // From the first sign of warmth every mode plays 900p at most; a device that gets hot is lowered further.
        assertEquals(listOf(1, 1, 0, 0, 0), (0..4).map { SmoothingWatch.allowedByHeat(powerMode = 0, status = it, chipShare = null, cap = 3) })
        assertEquals(listOf(3, 1, 1, 0, 0), (0..4).map { SmoothingWatch.allowedByHeat(powerMode = 1, status = it, chipShare = null, cap = 3) })
        assertEquals(listOf(3, 1, 1, 1, 0), (0..4).map { SmoothingWatch.allowedByHeat(powerMode = 2, status = it, chipShare = null, cap = 3) })
    }

    @Test fun aWarmerDeviceLowersTheLevelAtOnce() {
        val heat = SmoothingWatch.Heat()
        assertEquals(1, heat.cap(nowMs = 1_000, allowed = 1, cap = 3, quiet = false))
        assertEquals(0, heat.cap(nowMs = 3_000, allowed = 0, cap = 1, quiet = false))
    }

    @Test fun aCoolerOneRaisesItAStepAfterNinetyCalmSeconds() {
        val heat = SmoothingWatch.Heat()
        assertEquals(0, heat.cap(nowMs = 10_000, allowed = 3, cap = 0, quiet = true)) // the calm time begins
        assertEquals(0, heat.cap(nowMs = 100_000, allowed = 3, cap = 0, quiet = true)) // ninety seconds exactly: not yet
        assertEquals(1, heat.cap(nowMs = 100_001, allowed = 3, cap = 0, quiet = true))
        assertEquals(1, heat.cap(nowMs = 102_000, allowed = 3, cap = 1, quiet = true)) // and it begins anew for the next step
        assertEquals(1, heat.cap(nowMs = 192_000, allowed = 3, cap = 1, quiet = true))
        assertEquals(2, heat.cap(nowMs = 192_001, allowed = 3, cap = 1, quiet = true))
    }

    @Test fun itIsRaisedNoFurtherThanHeatAllows() {
        val heat = SmoothingWatch.Heat()
        heat.cap(nowMs = 10_000, allowed = 1, cap = 0, quiet = true)
        assertEquals(1, heat.cap(nowMs = 100_001, allowed = 1, cap = 0, quiet = true))
    }

    @Test fun whereTheLevelIsWhatHeatAllowsTheCalmTimeBeginsAnew() {
        val heat = SmoothingWatch.Heat()
        heat.cap(nowMs = 10_000, allowed = 3, cap = 1, quiet = true)
        assertEquals(1, heat.cap(nowMs = 50_000, allowed = 1, cap = 1, quiet = true))
        assertEquals(1, heat.cap(nowMs = 101_000, allowed = 3, cap = 1, quiet = true)) // begins here, not at 10 s
        assertEquals(1, heat.cap(nowMs = 191_000, allowed = 3, cap = 1, quiet = true))
        assertEquals(2, heat.cap(nowMs = 191_001, allowed = 3, cap = 1, quiet = true))
    }
}
