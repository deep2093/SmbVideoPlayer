package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where the smoothing's pictures aim within the screen's refresh, counted for the line a second. */
class RefreshAimTest {
    /** A screen of 60 refreshes a second, seen to refresh at a time far from zero, as on a device. */
    private val t = 16_666_667L
    private val at = 7_000_000_000_123L

    // ---- The library's rule ----

    @Test fun `a wanted time goes to the nearest refresh`() {
        assertEquals(at + 3 * t, RefreshAim.refresh(at + 3 * t + 6_000_000, at, t))
        assertEquals(at + 4 * t, RefreshAim.refresh(at + 3 * t + 10_000_000, at, t))
        assertEquals(at + 3 * t, RefreshAim.refresh(at + 3 * t, at, t))
    }

    @Test fun `exactly midway it goes to the earlier one`() {
        val twice = 16_000_000L
        assertEquals(at + 3 * twice, RefreshAim.refresh(at + 3 * twice + twice / 2, at, twice))
    }

    @Test fun `a wanted time before the refresh that was seen goes to the nearest one too`() {
        assertEquals(at, RefreshAim.refresh(at - 6_000_000, at, t))
        assertEquals(at - t, RefreshAim.refresh(at - 10_000_000, at, t))
        assertEquals(at - 2 * t, RefreshAim.refresh(at - 2 * t - 1_000_000, at, t))
    }

    @Test fun `the wanted time of a picture follows from the player's place and the clock time it was told at`() {
        // The player stood at 10 s of the film when the clock said 5 s: the picture of 10.05 s is wanted 50 ms later.
        assertEquals(5_050_000_000L, RefreshAim.wantedNs(placeUs = 10_000_000, placeAtNs = 5_000_000_000, pictureUs = 10_050_000))
        assertEquals(4_990_000_000L, RefreshAim.wantedNs(placeUs = 10_000_000, placeAtNs = 5_000_000_000, pictureUs = 9_990_000))
    }

    // ---- The count of a second ----

    @Test fun `a second's count tells the steps of none and of two refreshes and how far from a refresh the pictures aim`() {
        val steps = RefreshSteps()
        // Refreshes 10, 11, 11 (none), 13 (two), 14; aiming 4, 1, 5, 2 and 3 ms off: the middle of them is 3.
        val wanted = listOf(10 * t + 4_000_000, 11 * t + 1_000_000, 11 * t + 5_000_000, 13 * t - 2_000_000, 14 * t + 3_000_000)
        for (time in wanted) steps.picture(at + time, at, t)
        val second = steps.take()
        assertEquals(5, second.pictures)
        assertEquals(1, second.same)
        assertEquals(1, second.gaps)
        assertEquals(3_000_000L, second.offNs)
    }

    /** On a screen twice as fast a picture every two refreshes is the usual step: only a whole picture's time more is a gap. */
    @Test fun `on a faster screen the usual step is no gap`() {
        val fast = t / 2
        val steps = RefreshSteps()
        // Refreshes 20, 22, 24 (usual steps), 28 (a picture's time left out), 28 (none).
        for (refresh in listOf(20, 22, 24, 28, 28)) steps.picture(at + refresh * fast + 1_000_000, at, fast)
        val second = steps.take()
        assertEquals(1, second.gaps)
        assertEquals(1, second.same)
    }

    @Test fun `the next second goes on from the last picture and counts anew`() {
        val steps = RefreshSteps()
        steps.picture(at + 10 * t, at, t)
        steps.take()
        steps.picture(at + 10 * t + 1_000_000, at, t)
        val second = steps.take()
        assertEquals(1, second.pictures)
        assertEquals(1, second.same)
        assertEquals(0, second.gaps)
    }

    @Test fun `after a start or a jump the first picture has no step`() {
        val steps = RefreshSteps()
        steps.picture(at + 10 * t, at, t)
        steps.rest()
        steps.picture(at + 500 * t, at, t)
        val second = steps.take()
        assertEquals(0, second.same)
        assertEquals(0, second.gaps)
    }

    @Test fun `a second without pictures or without a refresh tells no aim`() {
        val steps = RefreshSteps()
        assertNull(steps.take().offNs)
        steps.picture(at + 10 * t, at, 0L)
        val second = steps.take()
        assertEquals(0, second.pictures)
        assertNull(second.offNs)
    }

    // ---- What the smoothing keeps about it ----

    /** The clock time at which the worker hands its pictures over in these tests: just after the place was told. */
    private val now = 5_001_000_000L

    /** The player stood at 10 s of the film when the clock said 5 s; the screen refreshed at 5 s and does so 60 times a second. */
    private fun watchAtTenSeconds() = AimWatch().apply {
        refreshed(atNs = 5_000_000_000, rate = 60f)
        place(10_000_000, 5_000_000_000)
    }

    @Test fun `the worker's pictures are counted by where the player wants them`() {
        val watch = watchAtTenSeconds()
        // Wanted 50 ms, 66.7 ms and 70 ms after the refresh that was seen: refreshes 3, 4 and again 4.
        for (pictureUs in listOf(10_050_000L, 10_066_667L, 10_070_000L)) watch.picture(pictureUs, now)
        val second = watch.second()
        assertEquals(3, second.pictures)
        assertEquals(1, second.same)
        assertEquals(0, second.gaps)
    }

    @Test fun `while the player's place or the screen's refresh is not known nothing is counted`() {
        val noRefresh = AimWatch().apply { place(10_000_000, 5_000_000_000) }
        noRefresh.picture(10_050_000, now)
        assertEquals(0, noRefresh.second().pictures)
        val noPlace = AimWatch().apply { refreshed(atNs = 5_000_000_000, rate = 60f) }
        noPlace.picture(10_050_000, now)
        assertEquals(0, noPlace.second().pictures)
        val noRate = watchAtTenSeconds().apply { refreshed(atNs = 5_000_000_000, rate = 0f) }
        noRate.picture(10_050_000, now)
        assertEquals(0, noRate.second().pictures)
    }

    /** A place that stands (a pause, a film that loads) says nothing about when a picture is wanted. */
    @Test fun `while the player's place stands nothing is counted`() {
        val watch = watchAtTenSeconds()
        watch.picture(10_050_000, nowNs = 5_200_000_000)
        assertEquals(0, watch.second().pictures)
        // The same place told again is no new one: it still stands.
        watch.place(10_000_000, 5_190_000_000)
        watch.picture(10_050_000, nowNs = 5_200_000_000)
        assertEquals(0, watch.second().pictures)
        watch.place(10_200_000, 5_200_000_000)
        watch.picture(10_250_000, nowNs = 5_201_000_000)
        assertEquals(1, watch.second().pictures)
    }

    @Test fun `at another speed than the film's own nothing is counted and the count begins anew after it`() {
        val watch = watchAtTenSeconds()
        watch.picture(10_050_000, now)
        watch.second()
        watch.speed = 2f
        watch.picture(10_400_000, now)
        assertEquals(0, watch.second().pictures)
        watch.speed = 1f
        // Far on from the last picture that was counted: no step is made of that.
        watch.picture(10_900_000, now)
        val second = watch.second()
        assertEquals(1, second.pictures)
        assertEquals(0, second.gaps)
    }

    /** After a pause the first picture is far from the last one before it: that is no gap. */
    @Test fun `the first picture after a pause has no step`() {
        val watch = watchAtTenSeconds()
        watch.picture(10_050_000, now)
        watch.second()
        // Ten seconds later the film moves again, from where it stood.
        watch.place(10_016_000, 15_000_000_000)
        watch.picture(10_066_000, 15_001_000_000)
        val second = watch.second()
        assertEquals(1, second.pictures)
        assertEquals(0, second.gaps)
        assertEquals(0, second.same)
    }

    @Test fun `what was counted before the screen began to ask is forgotten`() {
        val watch = watchAtTenSeconds()
        watch.picture(10_050_000, now)
        watch.forget()
        watch.picture(10_050_001, now)
        val second = watch.second()
        assertEquals(1, second.pictures)
        assertEquals(0, second.same)
    }

    @Test fun `a new run of the worker begins without a picture before`() {
        val watch = watchAtTenSeconds()
        watch.picture(10_050_000, now)
        watch.rest()
        watch.picture(10_050_001, now)
        assertEquals(0, watch.second().same)
    }
}
