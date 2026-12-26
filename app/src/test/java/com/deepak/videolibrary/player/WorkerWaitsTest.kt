package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The worker waits for two things before it draws a picture: for a texture to come back from Media3, and for the
 * graphics chip to be done with it. Only the first is time to spare. By that the watch tells a size that is too much
 * for the device from a screen that held the pictures up. The worker's own loop needs a graphics chip and is not run here.
 */
class WorkerWaitsTest {
    private val ms = 1_000_000L
    private var now = 0L
    private var chipTakes = 0L
    private val steps = StepTimes()
    private val pace = SmoothingPace()
    private val count = FenceCount()
    private val fences = TextureFences(count, { now }) { ChipBehind(now + chipTakes) }
    private val waits = WorkerWaits(steps, pace, fences)

    /** A chip that is done with its drawing at [doneAt]; who waits for it lets the time pass. */
    private inner class ChipBehind(private val doneAt: Long) : Fence {
        override fun look(waitNs: Long): Fence.State {
            now += minOf(waitNs, maxOf(0L, doneAt - now))
            return if (now >= doneAt) Fence.State.DONE else Fence.State.NOT_YET
        }
        override fun close() = Unit
    }

    /** One second: so many [pictures], and before each the worker waits [free] for a texture and [chip] for the chip. */
    private fun second(pictures: Int, free: Long, chip: Long): StepSecond {
        chipTakes = chip
        repeat(pictures) {
            waits.forATexture(free)
            fences.givenBack(it % 5)
            waits.forTheChip(it % 5)
        }
        return steps.take()
    }

    /** That second as the watch gets it, for a 4K film that is worked in 2560 x 1440. */
    private fun judged(at: Int, pictures: Int, times: StepSecond) = SmoothingWatch.Second(
        nowMs = at * 1000L, playing = true, speed = 1f, fed = true, positionMs = at * 1000L, shownFps = pictures.toFloat(), level = 3, target = 3,
        canLeaveTheChip = false, filmWidth = 3840, filmHeight = 2160, inputs = 24, filmFps = 24f, workerWaitMs = times[SmoothStep.WAIT].sumUs / 1000f,
    )

    /** Three seconds that aren't judged, then two of the kind asked for: what the watch does after them. */
    private fun afterTwo(pictures: Int, free: Long, chip: Long): SmoothingWatch.Step? {
        val watch = SmoothingWatch()
        for (at in 1..3) assertNull(watch.second(judged(at, 60, second(60, 10 * ms, 0))))
        assertNull(watch.second(judged(4, pictures, second(pictures, free, chip))))
        return watch.second(judged(5, pictures, second(pictures, free, chip)))
    }

    /** Forty pictures, never a moment to spare, and ten milliseconds of waiting for the chip before each. */
    @Test fun aSecondInWhichTheChipIsBehindIsTheEnginesOwn() {
        val times = second(40, free = 0, chip = 10 * ms)
        assertEquals(FenceSecond(late = 40, waitedUs = 400_000), count.take())
        assertEquals(0L, times[SmoothStep.WAIT].sumUs)
        assertTrue(SmoothingWatch.enginesOwn(judged(1, 40, times)))
    }

    /** So the size that was too much is kept for the device, and the next film starts below it. */
    @Test fun aSizeTheChipIsBehindWithIsCalledFailed() =
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 40, failedPixels = 2560L * 1440), afterTwo(40, free = 0, chip = 10 * ms))

    /** Sixty pictures, ten milliseconds to spare before each and five for the chip, as on a phone that keeps up. */
    @Test fun aCalmSecondStaysAsItIs() {
        val times = second(60, free = 10 * ms, chip = 5 * ms)
        assertEquals(StepTime(maxUs = 10_000, sumUs = 600_000), times[SmoothStep.WAIT])
        assertEquals(FenceSecond(late = 60, waitedUs = 300_000), count.take())
        assertFalse(SmoothingWatch.enginesOwn(judged(1, 60, times)))
    }

    /** 240 ms a second for its textures and 400 for the chip: the first alone says that the engine was not too slow. */
    @Test fun aWorkerThatWaitedForItsTexturesCallsNoSizeFailed() =
        assertEquals(SmoothingWatch.Step.Down(to = 2, fps = 40, failedPixels = 0), afterTwo(40, free = 6 * ms, chip = 10 * ms))

    /** Work saved by leaving pictures out is made up for in time to spare, and in no other. */
    @Test fun waitingForTheChipMakesUpForNothing() {
        pace.next(10, placeUs = 1_170_000, placeAgeUs = 0, costUs = 15_000, last = 1_000, lastOfFilm = null) { 1_000_000L + it * 1_000_000L / 60 }
        assertEquals(45_000L, pace.savedUs)
        second(1, free = 0, chip = 30 * ms)
        assertEquals(45_000L, pace.savedUs)
        second(1, free = 30 * ms, chip = 0)
        assertEquals(15_000L, pace.savedUs)
    }
}
