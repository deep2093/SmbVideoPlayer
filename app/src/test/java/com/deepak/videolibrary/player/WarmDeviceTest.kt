package com.deepak.videolibrary.player

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A warm device plays one size smaller before the engine falls behind, and goes up again only where nobody sees it. */
class WarmDeviceTest {
    private fun allowed(powerMode: Int, status: Int, chipShare: Float? = null, cap: Int = 3) = SmoothingWatch.allowedByHeat(powerMode, status, chipShare, cap)

    @Test fun `where the chip tells how far it is held back that decides in place of the first sign of warmth`() {
        // Allowed three quarters of its top clock: the larger size stays, at a heat status of 1 or 2 as well.
        assertEquals(3, allowed(2, 1, 0.75f))
        assertEquals(3, allowed(2, 2, 0.75f))
        assertEquals(3, allowed(1, 1, 0.75f))
        // Allowed 500 to 902 of 1,300: 900p at most, whatever the status says.
        for (mhz in listOf(500f, 578f, 646f, 902f)) for (mode in 1..2) assertEquals("$mhz mode $mode", 1, allowed(mode, 0, mhz / 1300f))
    }

    @Test fun `a chip that is not held back never raises what the status allows`() {
        assertEquals(0, allowed(1, 3, 0.4f))
        assertEquals(0, allowed(2, 4, 0.9f))
        assertEquals(1, allowed(1, 2, 0.9f))
        assertEquals(1, allowed(0, 0, 1f))
    }

    @Test fun `held back begins under seven tenths of the top clock`() {
        assertEquals(3, allowed(2, 0, 0.7f))
        assertEquals(1, allowed(2, 0, 0.69f))
    }

    /** A device that was found warm stays so until its chip is allowed 0.85 of its top clock; one that was not is not made warm there. */
    @Test fun `between the two limits nothing changes`() {
        for (share in listOf(0.7f, 0.75f, 0.84f)) {
            assertEquals("not warm before, at $share", 3, allowed(2, 0, share, cap = 3))
            assertEquals("warm before, at $share", 1, allowed(2, 0, share, cap = 1))
            assertEquals("lowered further before, at $share", 1, allowed(2, 0, share, cap = 0))
        }
        assertEquals(3, allowed(2, 0, 0.85f, cap = 1))
        assertEquals(1, allowed(2, 0, 0.69f, cap = 3))
    }

    /** The share has to stand at 0.85 or more for the whole ninety seconds: a dip into the band begins them anew. */
    @Test fun `warmth ends only after ninety seconds at the upper limit and then at a quiet moment`() {
        val heat = SmoothingWatch.Heat()
        var cap = 3
        fun pass(nowMs: Long, share: Float, quiet: Boolean = true) { cap = heat.cap(nowMs, allowed(2, 0, share, cap), cap, quiet) }
        pass(1_000, 0.6f)
        assertEquals(1, cap)
        pass(100_000, 0.8f)
        pass(200_000, 0.8f)
        assertEquals(1, cap)
        pass(210_000, 0.9f)
        pass(260_000, 0.8f)
        pass(270_000, 0.9f)
        pass(355_000, 0.9f)
        assertEquals(1, cap)
        pass(360_001, 0.9f, quiet = false)
        assertEquals(1, cap)
        pass(361_000, 0.9f)
        assertEquals(2, cap)
    }

    @Test fun `in the middle of a film the cap stays until the film starts or jumps or stands still`() {
        val heat = SmoothingWatch.Heat()
        heat.cap(1_000, allowed = 3, cap = 1, quiet = false)
        assertEquals(1, heat.cap(200_000, allowed = 3, cap = 1, quiet = false))
        assertEquals(1, heat.cap(900_000, allowed = 3, cap = 1, quiet = false))
        assertEquals(2, heat.cap(900_100, allowed = 3, cap = 1, quiet = true))
    }

    @Test fun `each step up waits its own ninety seconds and its own quiet moment`() {
        val heat = SmoothingWatch.Heat()
        heat.cap(1_000, allowed = 3, cap = 1, quiet = true)
        assertEquals(2, heat.cap(100_000, allowed = 3, cap = 1, quiet = true))
        assertEquals(2, heat.cap(100_500, allowed = 3, cap = 2, quiet = true))
        assertEquals(2, heat.cap(190_600, allowed = 3, cap = 2, quiet = false))
        assertEquals(3, heat.cap(190_700, allowed = 3, cap = 2, quiet = true))
    }

    /** Smoothing that is switched on has shown nothing yet: nobody sees the size it begins with. */
    @Test fun `as smoothing begins the cap is what heat allows now whether that is more or less`() {
        assertEquals(3, SmoothingWatch.Heat().begin(allowed = 3))
        assertEquals(1, SmoothingWatch.Heat().begin(allowed = 1))
    }

    @Test fun `after it began a step up waits its ninety seconds from then`() {
        val heat = SmoothingWatch.Heat()
        heat.cap(1_000, allowed = 3, cap = 1, quiet = true)
        assertEquals(1, heat.begin(allowed = 1))
        assertEquals(1, heat.cap(95_000, allowed = 3, cap = 1, quiet = true))
        assertEquals(1, heat.cap(185_000, allowed = 3, cap = 1, quiet = true))
        assertEquals(2, heat.cap(185_001, allowed = 3, cap = 1, quiet = true))
    }

    /** A chip that is held back on a device that is not warm is a device that saves power, and the note says so. */
    @Test fun `the note says whether the device is warm or saves power`() {
        assertEquals("Phone saves power; smoothing lowered to 900p", DeviceHeat.note(status = 0, level = "900p"))
        assertEquals("Phone is warm; smoothing lowered to 900p", DeviceHeat.note(status = 1, level = "900p"))
        assertEquals("Phone is warm; smoothing lowered to 720p", DeviceHeat.note(status = 3, level = "720p"))
    }

    @Test fun `the chip's share is the clock it is allowed over its top clock`() {
        assertEquals(500f / 1300f, DeviceHeat.share(listOf("500000000\n"), listOf("1300000000 902000000 646000000 500000000\n"))!!, 0.001f)
    }

    @Test fun `of two allowed clocks the lower one counts and the steps may come from either place`() {
        assertEquals(646f / 1300f, DeviceHeat.share(listOf("902000000", "646000000"), listOf(null, "220000000 646000000 1300000000"))!!, 0.001f)
    }

    @Test fun `a device that does not tell gives no share`() {
        assertNull(DeviceHeat.share(listOf(null, null), listOf("1300000000")))
        assertNull(DeviceHeat.share(listOf("500000000"), listOf(null, null)))
        assertNull(DeviceHeat.share(listOf("not a number"), listOf("")))
        assertNull(DeviceHeat.share(listOf("0"), listOf("1300000000")))
    }

    @Test fun `clocks told in different units give no share`() {
        assertNull(DeviceHeat.share(listOf("500"), listOf("1300000000 902000000")))
    }

    @Test fun `an allowed clock above the top clock is the whole`() {
        assertEquals(1f, DeviceHeat.share(listOf("1400000000"), listOf("1300000000"))!!, 0.001f)
    }

    @Test fun `the note about warmth is due once for a film`() {
        val moments = HeatMoments()
        assertTrue(moments.sayWarm())
        assertFalse(moments.sayWarm())
        moments.newFilm()
        assertTrue(moments.sayWarm())
    }

    @Test fun `the note is due where the cap makes the size that plays smaller`() {
        val moments = HeatMoments()
        moments.level = 2
        moments.film(1920, 1080)
        assertTrue(moments.smaller(cap = 1, onChip = true))
        assertTrue(moments.smaller(cap = 0, onChip = true))
        assertFalse(moments.smaller(cap = 2, onChip = true))
        assertFalse(moments.smaller(cap = 3, onChip = true))
    }

    @Test fun `a film that is no larger than the capped size gets no note`() {
        val moments = HeatMoments()
        moments.level = 2
        moments.film(1280, 720)
        assertFalse(moments.smaller(cap = 1, onChip = true))
        assertFalse(moments.smaller(cap = 0, onChip = true))
        moments.film(1600, 900)
        assertFalse(moments.smaller(cap = 1, onChip = true))
        assertTrue(moments.smaller(cap = 0, onChip = true))
    }

    @Test fun `while the film's size is not known the levels decide`() {
        val moments = HeatMoments()
        moments.level = 3
        assertTrue(moments.smaller(cap = 1, onChip = true))
        assertFalse(moments.smaller(cap = 3, onChip = true))
    }

    @Test fun `the processor's engine plays its own size and gets no note`() {
        val moments = HeatMoments()
        moments.level = 3
        moments.film(1920, 1080)
        assertFalse(moments.smaller(cap = 1, onChip = false))
    }

    @Test fun `Android's forecast is asked for every ten seconds at most however often the loop turns`() {
        val moments = HeatMoments()
        assertTrue(moments.forecastDue(50_000))
        assertFalse(moments.forecastDue(50_100))
        assertFalse(moments.forecastDue(59_999))
        assertTrue(moments.forecastDue(60_000))
        assertFalse(moments.forecastDue(60_001))
    }

    @Test fun `a film that stands still is a quiet moment for as long as it stands`() = runBlocking<Unit> {
        val moments = HeatMoments()
        assertTrue(moments.await(1))
        moments.playing(true)
        assertFalse(moments.await(1))
        moments.playing(false)
        assertTrue(moments.await(1))
        assertTrue(moments.await(1))
    }

    @Test fun `a jump and a new film are quiet moments once and end the wait at once`() = runBlocking<Unit> {
        val moments = HeatMoments()
        moments.playing(true)
        moments.jumped()
        val start = System.nanoTime()
        assertTrue(moments.await(20_000))
        assertTrue(System.nanoTime() - start < 5_000_000_000L)
        assertFalse(moments.await(1))
        moments.newFilm()
        assertTrue(moments.await(20_000))
        assertFalse(moments.await(1))
    }
}
