package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leaving pictures out and the watch together, on a small model of the smoothing's worker: finished pictures lie a
 * beat apart, the worker needs a given time for each and works a few pictures ahead (four with five textures, two
 * with three), and a picture that is done more
 * than 8 ms after its time is thrown away, as the player's renderer does. The rule for leaving out ([SmoothingPace])
 * and the watch ([SmoothingWatch]) are the app's own.
 *
 * The cases are those of a recorded evening on a phone: a scene that asks for more than the chip gives at this size,
 * the new run of the engine after the size was changed, and a single hard moment.
 */
class LeavingOutTest {
    private class Seen(val made: Int, val shown: Int, val leftOut: Int, val lateWithout: Int)

    private fun timeOf(index: Int) = index * 1_000_000L / 60

    /**
     * [seconds] seconds of a film. [workUs] is what a picture takes that is begun at a time; the worker starts
     * [behindUs] behind the player's place, as a new run of the engine does when pictures had piled up.
     */
    private fun play(seconds: Int, leaveOut: Boolean, behindUs: Long = 0, ahead: Int = 4, workUs: (Long) -> Long): List<Seen> {
        val pace = SmoothingPace()
        val made = IntArray(seconds + 1); val shown = IntArray(seconds + 1); val leftOut = IntArray(seconds + 1); val lateWithout = IntArray(seconds + 1)
        fun at(us: Long) = minOf(seconds.toLong(), us / 1_000_000).toInt()
        var nowUs = behindUs
        var index = 0
        var costUs = 0L
        while (nowUs < seconds * 1_000_000L) {
            // The worker works ahead only as far as it has free textures: then it waits for the screen to give one back.
            val earliest = timeOf(index) - ahead * 1_000_000L / 60
            if (nowUs < earliest) { pace.waited(earliest - nowUs); nowUs = earliest }
            if (leaveOut) {
                val to = pace.next(index, placeUs = nowUs, placeAgeUs = 0, costUs = costUs, last = Int.MAX_VALUE, lastOfFilm = null, timeOf = ::timeOf)
                leftOut[at(nowUs)] += to - index
                lateWithout[at(nowUs)] += pace.lateNow
                index = to
            }
            val work = workUs(nowUs)
            nowUs += work
            made[at(nowUs)]++
            if (nowUs - timeOf(index) <= SmoothingPace.LATE_US) shown[at(nowUs)]++
            if (index > 0) costUs = SmoothingPace.cost(costUs, work)
            index++
        }
        return List(seconds) { Seen(made[it], shown[it], leftOut[it], lateWithout[it]) }
    }

    /** The second, counted from 0, in which the watch takes the level down a step; null when it never does. */
    private fun stepsDownIn(seen: List<Seen>): Int? {
        val watch = SmoothingWatch()
        for ((n, s) in seen.withIndex()) {
            val step = watch.second(SmoothingWatch.Second(
                nowMs = 100_000L + n * 1000L, playing = true, speed = 1f, fed = true, positionMs = n * 1000L, shownFps = s.shown.toFloat(),
                level = 2, target = 2, canLeaveTheChip = false, leftOut = s.leftOut, lateWithout = s.lateWithout.toFloat(),
            ))
            if (step is SmoothingWatch.Step.Down) return n
            assertNull("second $n", step)
        }
        return null
    }

    /** A scene that is too much from the sixth second on: a picture takes [hardUs] there, 12 ms before. */
    private fun tooMuch(hardUs: Long): (Long) -> Long = { us -> if (us < 6_000_000) 12_000 else hardUs }

    /**
     * The phone's record: the new run after the change of the size began 385 ms behind, made 76 pictures in its first
     * second and showed 7 of them. With leaving out it goes on at the player's place, and works nothing off.
     */
    @Test fun aRunThatStartsBehindGoesOnAtThePlayersPlace() {
        val without = play(3, leaveOut = false, behindUs = 385_000) { 13_000 }
        assertTrue("made ${without[0].made}", without[0].made in 40..50) // 615 ms of the second are left to it
        assertTrue("shown ${without[0].shown}", without[0].shown <= 7)
        val with = play(3, leaveOut = true, behindUs = 385_000) { 13_000 }
        // Its first picture is made however late it is; every one after it comes in time.
        assertEquals(with[0].made - 1, with[0].shown)
        assertTrue("left out ${with[0].leftOut}", with[0].leftOut in 23..26) // 385 ms and a beat to spare
        assertEquals(0, with[1].leftOut + with[2].leftOut)
        assertEquals(60, with[1].shown)
    }

    /** One picture that takes a fifth of a second, where the chip has room otherwise: a few are left out, once, and nothing follows. */
    @Test fun aSingleHardMomentEndsWithoutAStepDownAndWithoutAKeptSize() {
        val seen = play(30, leaveOut = true) { us -> if (us in 8_300_000..8_310_000) 200_000 else 12_000 }
        assertEquals(1, seen.count { it.leftOut > 0 })
        assertTrue("left out ${seen.sumOf { it.leftOut }}", seen.sumOf { it.leftOut } in 8..14)
        // No step down: so no size is called failed, and none is kept.
        assertNull(stepsDownIn(seen))
        // Without leaving out the same moment costs more pictures, which come late one after the other until the worker is back.
        val without = play(30, leaveOut = false) { us -> if (us in 8_300_000..8_310_000) 200_000 else 12_000 }
        assertTrue(seen.sumOf { 60 - it.shown } < without.sumOf { 60 - it.shown })
    }

    /**
     * The phone's scene: a picture takes 18 ms where a beat has 16.7. Without leaving out the worker falls behind
     * for good and the watch takes the level down after two seconds of it; with leaving out it must not be later.
     */
    @Test fun whereTheSizeIsTooMuchTheWatchStepsDownNoLaterThanWithoutLeavingOut() {
        for (ahead in listOf(2, 4)) for (hardUs in listOf(18_000L, 22_000L, 30_000L)) {
            val without = stepsDownIn(play(40, leaveOut = false, ahead = ahead, workUs = tooMuch(hardUs)))
            val with = stepsDownIn(play(40, leaveOut = true, ahead = ahead, workUs = tooMuch(hardUs)))
            val what = "a picture takes $hardUs, $ahead ahead"
            assertTrue("$what: without $without", without != null && without <= 9)
            assertTrue("$what: with leaving out in second $with, without in $without", with != null && with <= without!!)
        }
    }

    /** With leaving out the same scene shows more pictures on the way to the step down: none is made for nothing. */
    @Test fun untilTheStepDownMorePicturesAreShownWithLeavingOut() {
        val without = play(8, leaveOut = false, workUs = tooMuch(18_000))
        val with = play(8, leaveOut = true, workUs = tooMuch(18_000))
        assertTrue("${with[7].shown} against ${without[7].shown}", with[7].shown >= 45 && without[7].shown <= 10)
    }

    /**
     * A size that is too much by a hair: a picture takes 16.8 or 17 ms. One picture or two are left out every other
     * second and the rest is in time, so no two seconds in a row are hard. Here the watch is later than without
     * leaving out, by its rule for ten seconds: by three seconds at most, with 58 of 60 pictures or more shown on the
     * way, where without leaving out none would be.
     */
    @Test fun whereTheSizeIsTooMuchByAHairTheWatchIsALittleLaterAndNearlyEveryPictureIsShown() {
        for (ahead in listOf(2, 4)) for (hardUs in listOf(16_800L, 17_000L)) {
            val without = stepsDownIn(play(40, leaveOut = false, ahead = ahead, workUs = tooMuch(hardUs)))
            val seen = play(40, leaveOut = true, ahead = ahead, workUs = tooMuch(hardUs))
            val with = stepsDownIn(seen)
            val what = "a picture takes $hardUs, $ahead ahead: with leaving out in second $with, without in $without"
            assertTrue(what, with != null && without != null && with - without in 0..3)
            assertTrue(what, seen.subList(6, with!!).all { it.shown >= 58 })
        }
    }
}
