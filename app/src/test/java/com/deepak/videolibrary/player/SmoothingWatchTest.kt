package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The watch over the smoothing while a film plays: when its level goes down a step, when it comes up again, and what
 * heat allows. Asked once a second by the player's screen.
 */
class SmoothingWatchTest {
    private val watch = SmoothingWatch()
    private var now = 100_000L
    private var position = 0L

    /** One second of a film that plays at its own speed with the engine fed, [fps] pictures shown. */
    private fun second(
        fps: Float, level: Int = 2, target: Int = 2, playing: Boolean = true, speed: Float = 1f, fed: Boolean = true,
        canLeaveTheChip: Boolean = false, moved: Long = 1000L,
    ): SmoothingWatch.Step? {
        now += 1000L
        position += moved
        return watch.second(SmoothingWatch.Second(now, playing, speed, fed, position, fps, level, target, canLeaveTheChip))
    }

    /** The seconds after a start in which nothing is judged, and one that is judged and counts neither way. */
    private fun settled() = repeat(9) { assertNull(second(55f)) }

    @Test fun threeSlowSecondsInARowTakeTheLevelDownAStep() {
        settled()
        assertNull(second(49f))
        assertNull(second(40f))
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 30), second(30.9f))
    }

    @Test fun fiftyPicturesASecondAreNotSlow() {
        settled()
        repeat(10) { assertNull(second(50f)) }
        assertNull(second(49.9f)); assertNull(second(49.9f))
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 49), second(49.9f))
    }

    @Test fun aGoodSecondBetweenThemStartsTheCountAnew() {
        settled()
        assertNull(second(40f)); assertNull(second(40f)); assertNull(second(55f))
        assertNull(second(40f)); assertNull(second(40f))
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 40), second(40f))
    }

    @Test fun nothingIsJudgedInTheFirstEightSecondsOfPlaying() {
        repeat(8) { assertNull(second(10f)) } // seconds 0 to 7 since the first one that played
        assertNull(second(10f)); assertNull(second(10f))
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f))
    }

    @Test fun afterAStepDownTheEightSecondsRunAnew() {
        settled()
        repeat(2) { second(10f) }
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f))
        repeat(10) { assertNull(second(10f, level = 1)) }
        assertEquals(SmoothingWatch.Step.Down(to = 0, fps = 10), second(10f, level = 1))
    }

    @Test fun atTheLowestLevelASnapdragonsChipIsLeftForTheProcessor() {
        settled()
        repeat(2) { second(10f, level = 0, canLeaveTheChip = true) }
        assertEquals(SmoothingWatch.Step.LeaveTheChip, second(10f, level = 0, canLeaveTheChip = true))
    }

    @Test fun atTheLowestLevelElsewhereNothingFollows() {
        settled()
        repeat(2) { second(10f, level = 0) }
        assertNull(second(10f, level = 0))
    }

    @Test fun aPauseAnotherSpeedAnEngineWithoutPicturesAndAJumpEachStartTheWaitAnew() {
        for (other in listOf<() -> SmoothingWatch.Step?>(
            { second(10f, playing = false) },
            { second(10f, speed = 2f) },
            { second(10f, fed = false) },
            { second(10f, moved = 60_000L) },
            { second(10f, moved = -30_000L) },
        )) {
            settled()
            second(10f); second(10f)
            assertNull(other())
            repeat(10) { assertNull(second(10f)) } // eight seconds of waiting, then two slow ones
            assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f))
        }
    }

    /** A second that is up to two and a half seconds off its own length is no jump: the count goes on. */
    @Test fun aSecondThatIsALittleOffIsNoJump() {
        settled()
        second(10f); second(10f, moved = 3400L)
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f, moved = -1400L))
    }

    @Test fun afterTwoCalmMinutesTheLevelComesUpAStepTowardsTheChosenOne() {
        settled()
        repeat(119) { assertNull(second(60f, level = 1, target = 3)) }
        assertEquals(SmoothingWatch.Step.Up(to = 2), second(57f, level = 1, target = 3))
    }

    /** Between 50 and 57 a second counts neither way: the calm seconds so far stay. */
    @Test fun aSecondThatIsNeitherSlowNorCalmKeepsTheCalmOnes() {
        settled()
        repeat(100) { second(60f, level = 1, target = 3) }
        repeat(30) { assertNull(second(55f, level = 1, target = 3)) }
        repeat(19) { assertNull(second(60f, level = 1, target = 3)) }
        assertEquals(SmoothingWatch.Step.Up(to = 2), second(60f, level = 1, target = 3))
    }

    @Test fun aSlowSecondEndsTheCalm() {
        settled()
        repeat(119) { second(60f, level = 1, target = 3) }
        assertNull(second(40f, level = 1, target = 3))
        repeat(119) { assertNull(second(60f, level = 1, target = 3)) }
        assertEquals(SmoothingWatch.Step.Up(to = 2), second(60f, level = 1, target = 3))
    }

    @Test fun atTheChosenLevelNothingComesUp() {
        settled()
        repeat(300) { assertNull(second(60f, level = 2, target = 2)) }
    }

    @Test fun notWithinThreeMinutesOfAStepDown() {
        settled()
        repeat(2) { second(10f, level = 2, target = 2) }
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f, level = 2, target = 2))
        // Eight seconds of waiting, then 120 calm ones: 128 s after the step, too early. It comes when three minutes are over.
        repeat(180) { assertNull(second(60f, level = 1, target = 2)) }
        assertEquals(SmoothingWatch.Step.Up(to = 2), second(60f, level = 1, target = 2))
    }

    /** A stall of the chip's driver is handled by the screen; for the watch the eight seconds run anew, and the slow seconds counted so far stay. */
    @Test fun afterAStallTheEightSecondsRunAnew() {
        settled()
        second(10f); second(10f)
        watch.stalled()
        repeat(8) { assertNull(second(10f)) }
        assertEquals(SmoothingWatch.Step.Down(to = 1, fps = 10), second(10f))
    }

    // ---- Heat ----

    @Test fun whatHeatAllowsDependsOnThePowerMode() {
        // Android's heat status 0 to 4; the levels are 0 (720p) to 3 (1440p). Power mode 0 is Battery, 1 Balanced, 2 Quality.
        assertEquals(listOf(1, 1, 0, 0, 0), (0..4).map { SmoothingWatch.allowedByHeat(powerMode = 0, status = it) })
        assertEquals(listOf(3, 3, 1, 0, 0), (0..4).map { SmoothingWatch.allowedByHeat(powerMode = 1, status = it) })
        assertEquals(listOf(3, 3, 3, 1, 0), (0..4).map { SmoothingWatch.allowedByHeat(powerMode = 2, status = it) })
    }

    @Test fun aWarmerDeviceLowersTheLevelAtOnce() {
        val heat = SmoothingWatch.Heat()
        assertEquals(1, heat.cap(nowMs = 1_000, allowed = 1, cap = 3))
        assertEquals(0, heat.cap(nowMs = 3_000, allowed = 0, cap = 1))
    }

    @Test fun aCoolerOneRaisesItAStepAfterNinetyCalmSeconds() {
        val heat = SmoothingWatch.Heat()
        assertEquals(0, heat.cap(nowMs = 10_000, allowed = 3, cap = 0)) // the calm time begins
        assertEquals(0, heat.cap(nowMs = 100_000, allowed = 3, cap = 0)) // ninety seconds exactly: not yet
        assertEquals(1, heat.cap(nowMs = 100_001, allowed = 3, cap = 0))
        assertEquals(1, heat.cap(nowMs = 102_000, allowed = 3, cap = 1)) // and it begins anew for the next step
        assertEquals(1, heat.cap(nowMs = 192_000, allowed = 3, cap = 1))
        assertEquals(2, heat.cap(nowMs = 192_001, allowed = 3, cap = 1))
    }

    @Test fun itIsRaisedNoFurtherThanHeatAllows() {
        val heat = SmoothingWatch.Heat()
        heat.cap(nowMs = 10_000, allowed = 1, cap = 0)
        assertEquals(1, heat.cap(nowMs = 100_001, allowed = 1, cap = 0))
    }

    @Test fun whereTheLevelIsWhatHeatAllowsTheCalmTimeBeginsAnew() {
        val heat = SmoothingWatch.Heat()
        heat.cap(nowMs = 10_000, allowed = 3, cap = 1)
        assertEquals(1, heat.cap(nowMs = 50_000, allowed = 1, cap = 1))
        assertEquals(1, heat.cap(nowMs = 101_000, allowed = 3, cap = 1)) // begins here, not at 10 s
        assertEquals(1, heat.cap(nowMs = 191_000, allowed = 3, cap = 1))
        assertEquals(2, heat.cap(nowMs = 191_001, allowed = 3, cap = 1))
    }
}
