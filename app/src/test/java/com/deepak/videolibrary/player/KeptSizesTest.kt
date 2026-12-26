package com.deepak.videolibrary.player

import com.deepak.videolibrary.SavedSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sizes that were too much for a device, kept from one film to the next. A phone that is warm falls behind in a
 * size it holds when it is cool, so what failed while it was warm says nothing about a cool evening.
 */
class KeptSizesTest {
    private val prefs = SavedSettings()
    private fun kept(appVersion: Long = 1800) = KeptSizes(prefs, appVersion)
    private val at900 = 1600L * 900
    private val at1080 = 1920L * 1080

    @Test fun aSizeThatFailedIsKeptAcrossAppUpdates() {
        assertTrue(kept(1800).keep(hdr = false, warm = false, pixels = at1080))
        assertEquals(at1080, kept(1801).failed(hdr = false, warm = false))
    }

    /** Settled, not tried any more: that ends with the next app version, so the size is tried once again then. */
    @Test fun thatASizeIsNotTriedAnyMoreHoldsForOneAppVersion() {
        kept(1800).keep(hdr = false, warm = false, pixels = at1080)
        kept(1800).settle(hdr = false, warm = false, pixels = at1080)
        assertTrue(kept(1800).settled(hdr = false, warm = false))
        assertFalse(kept(1801).settled(hdr = false, warm = false))
    }

    @Test fun whatFailedWhileTheDeviceWasWarmCountsOnlyWhileItIsWarm() {
        kept().keep(hdr = false, warm = true, pixels = at900)
        kept().settle(hdr = false, warm = true, pixels = at900)
        assertEquals(at900, kept().failed(hdr = false, warm = true))
        assertTrue(kept().settled(hdr = false, warm = true))
        assertEquals(0L, kept().failed(hdr = false, warm = false))
        assertFalse(kept().settled(hdr = false, warm = false))
    }

    /** What is too much for a cool device is too much for a warm one; where both are kept, a warm one goes by the smaller. */
    @Test fun whatFailedWhileItWasCoolCountsAlways() {
        kept().keep(hdr = false, warm = false, pixels = at1080)
        kept().settle(hdr = false, warm = false, pixels = at1080)
        assertEquals(at1080, kept().failed(hdr = false, warm = true))
        assertTrue(kept().settled(hdr = false, warm = true))
        kept().keep(hdr = false, warm = true, pixels = at900)
        assertEquals(at900, kept().failed(hdr = false, warm = true))
        assertFalse("the smaller size has not been tried again yet", kept().settled(hdr = false, warm = true))
        assertEquals(at1080, kept().failed(hdr = false, warm = false))
    }

    /** The device cools down, or gets warm, while a size is tried from below: that is the first time it fails there. */
    @Test fun aTryThatFailsInTheOtherWarmthSettlesNothing() {
        for (warm in listOf(true, false)) {
            prefs.values.clear()
            kept().keep(hdr = false, warm = warm, pixels = at900)
            assertFalse(kept().settle(hdr = false, warm = !warm, pixels = at900))
            assertTrue(kept().keep(hdr = false, warm = !warm, pixels = at900))
            assertFalse(kept().settled(hdr = false, warm = !warm))
            assertTrue("the second time it does", kept().settle(hdr = false, warm = !warm, pixels = at900))
            assertTrue(kept().settled(hdr = false, warm = !warm))
        }
    }

    @Test fun onlyASmallerSizeTakesThePlaceOfOneThatIsKept() {
        assertTrue(kept().keep(hdr = false, warm = false, pixels = at1080))
        assertFalse(kept().keep(hdr = false, warm = false, pixels = at1080))
        assertFalse(kept().keep(hdr = false, warm = false, pixels = 2560L * 1440))
        assertTrue(kept().keep(hdr = false, warm = false, pixels = at900))
        assertFalse("not known, or not the engine's doing", kept().keep(hdr = false, warm = true, pixels = 0))
    }

    @Test fun hdrFilmsAndTheOthersAreKeptApart() {
        kept().keep(hdr = true, warm = false, pixels = at900)
        assertEquals(0L, kept().failed(hdr = false, warm = false))
        assertEquals(at900, kept().failed(hdr = true, warm = false))
    }

    /** A size that holds on a warm device holds on a cool one too. One that holds while it is cool says nothing about a warm one. */
    @Test fun aSizeThatHoldsNowIsForgotten() {
        for (warm in listOf(true, false)) { kept().keep(hdr = false, warm = warm, pixels = at900); kept().settle(hdr = false, warm = warm, pixels = at900) }
        kept().forget(hdr = false, warm = false)
        assertEquals(0L, kept().failed(hdr = false, warm = false))
        assertEquals(at900, kept().failed(hdr = false, warm = true))
        kept().keep(hdr = false, warm = false, pixels = at900)
        kept().forget(hdr = false, warm = true)
        assertEquals(0L, kept().failed(hdr = false, warm = true))
        assertTrue(prefs.values.isEmpty())
    }

    // ---- When a device is warm ----

    @Test fun aDeviceIsWarmWhereItsChipIsHeldBackOrAndroidSaysSo() {
        assertFalse(SmoothingWatch.warm(status = 0, chipShare = 1f, before = false))
        assertFalse(SmoothingWatch.warm(status = 1, chipShare = 1f, before = false))
        assertTrue(SmoothingWatch.warm(status = 1, chipShare = 0.69f, before = false))
        assertTrue(SmoothingWatch.warm(status = 2, chipShare = 1f, before = false))
        assertTrue(SmoothingWatch.warm(status = 1, chipShare = null, before = false))
        assertFalse(SmoothingWatch.warm(status = 0, chipShare = null, before = true))
    }

    /** Between the two limits it stays what it was. */
    @Test fun aWarmDeviceIsCoolAgainOnlyFromTheUpperLimitOn() {
        assertFalse(SmoothingWatch.warm(status = 1, chipShare = 0.8f, before = false))
        assertTrue(SmoothingWatch.warm(status = 1, chipShare = 0.8f, before = true))
        assertFalse(SmoothingWatch.warm(status = 1, chipShare = 0.85f, before = true))
    }

    /** Read as the player opens, not a moment later: the first film's size goes by it. */
    @Test fun aPlayerThatOpensKnowsAtOnceWhetherTheDeviceIsWarm() {
        val moments = HeatMoments()
        assertEquals(1, moments.opened(DeviceHeat.Reading(status = 2, chipShare = 0.5f), powerMode = 1))
        assertTrue(moments.warm)
        assertEquals(3, moments.opened(DeviceHeat.Reading(status = 0, chipShare = 1f), powerMode = 1))
        assertFalse(moments.warm)
    }

    // ---- A hot evening and the days after, played through the watch ----

    /** One film on a device that plays 900p at most; while it is warm it breaks down in that size every half minute. Says the level it starts at and the one it ends at. */
    private fun film(minutes: Int, warm: Boolean, appVersion: Long = 1800): Pair<Int, Int> {
        val sizes = kept(appVersion)
        val watch = SmoothingWatch()
        val start = SmoothingWatch.startLevel(1, 3840, 2160, sizes.failed(false, warm))
        var level = start
        var since = 0
        for (second in 1..minutes * 60) {
            val bad = warm && level == 1 && ++since % 30 in 28..29
            when (val step = watch.second(SmoothingWatch.Second(
                nowMs = second * 1000L, playing = true, speed = 1f, fed = true, positionMs = second * 1000L, shownFps = if (bad) 20f else 60f,
                level = level, target = 1, canLeaveTheChip = true, filmWidth = 3840, filmHeight = 2160, failedPixels = sizes.failed(false, warm),
                failedSettled = sizes.settled(false, warm), inputs = 24, filmFps = 24f, workerWaitMs = if (bad) 20f else 550f,
            ))) {
                is SmoothingWatch.Step.Down -> { level = step.to; since = 0; if (step.settled) sizes.settle(false, warm, step.failedPixels); sizes.keep(false, warm, step.failedPixels) }
                is SmoothingWatch.Step.Up -> { level = step.to; since = 0 }
                SmoothingWatch.Step.Forget -> sizes.forget(false, warm)
                else -> Unit
            }
        }
        return start to level
    }

    @Test fun aHotEveningIsNotHeldAgainstTheCoolOnes() {
        assertEquals("the first film: 900p, which breaks down, is tried again after ten minutes and breaks down again", 1 to 0, film(90, warm = true))
        assertEquals("the next one that evening starts below it", 0 to 0, film(20, warm = true))
        assertEquals("the day after, cool", 1 to 1, film(90, warm = false))
        assertEquals("warm again: still known", 0 to 0, film(20, warm = true))
    }
}
