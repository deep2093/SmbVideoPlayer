package com.deepak.videolibrary.ui

import com.deepak.videolibrary.SavedSettings
import com.deepak.videolibrary.player.DeviceHeat
import com.deepak.videolibrary.player.KeptSizes
import com.deepak.videolibrary.player.SmoothingWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The device check's stored answer: which one counts, when its window comes by itself, and when a check has to wait. */
class GpuQualityStoreTest {
    private val prefs = SavedSettings()
    private val answer = "3|1440p is the highest level that kept up"

    /** As without a check: at most 1080p. */
    @Test fun anAnswerOfAnEarlierEngineCountsAsNone() {
        prefs.values["native_gpu_levels_v2"] = answer
        assertNull(GpuQualityStore.read(prefs))
        assertEquals(2, SmoothingWatch.allowedByCheck(GpuQualityStore.read(prefs)))
    }

    @Test fun anAnswerOfThisEngineCounts() {
        prefs.values["native_gpu_levels_v2"] = "1|900p is the highest level that kept up"
        prefs.values["native_gpu_levels_v3"] = answer
        assertEquals(answer, GpuQualityStore.read(prefs))
    }

    @Test fun theWindowComesOnlyOnADeviceThatWasNeverChecked() {
        assertTrue(GpuQualityStore.windowDue(prefs, smoothing = true))
        assertFalse(GpuQualityStore.windowDue(prefs, smoothing = false))
        prefs.values["native_gpu_levels_v2"] = answer
        assertFalse("an earlier engine was checked", GpuQualityStore.windowDue(prefs, smoothing = true))
        prefs.values.clear()
        prefs.values["native_gpu_levels_v3"] = answer
        assertFalse(GpuQualityStore.windowDue(prefs, smoothing = true))
    }

    /** Who starts a check gets a fresh start: sizes that were too much are tried again. What was picked stays. */
    @Test fun aCheckThatHasBeenThroughClearsWhatWasTooMuch() {
        val sizes = KeptSizes(prefs, 1800)
        for (warm in listOf(true, false)) { sizes.keep(hdr = false, warm = warm, pixels = 1600L * 900); sizes.settle(hdr = false, warm = warm, pixels = 1600L * 900) }
        prefs.values["native_gpu_failed_1800"] = true
        prefs.values["native_quality"] = 1
        GpuQualityStore.clearFailure(prefs)
        assertEquals(mapOf<String, Any?>("native_quality" to 1), prefs.values)
    }

    // ---- The answer stays for good, so it isn't measured while the device is held back ----

    private fun notNow(status: Int, share: Float?) = DeviceHeat.notNow(DeviceHeat.Reading(status, share))
    private val warm = "This device is warm. Let it cool down, then start the check."
    private val savesPower = "This device saves power and holds its graphics chip back. Turn that off, then start the check."

    @Test fun aCoolDeviceIsChecked() {
        assertNull(notNow(status = 0, share = 1f))
        assertNull("the player takes it for cool as well", notNow(status = 0, share = 0.75f))
        assertNull("the chip tells nothing", notNow(status = 0, share = null))
    }

    @Test fun aWarmDeviceIsNotChecked() {
        assertEquals(warm, notNow(status = 1, share = 1f))
        assertEquals(warm, notNow(status = 1, share = null))
        assertEquals(warm, notNow(status = 2, share = 0.5f))
    }

    /** At heat status 0 a chip that is held back belongs to a power-saving profile. */
    @Test fun aDeviceThatSavesPowerIsNotChecked() = assertEquals(savesPower, notNow(status = 0, share = 0.69f))
}
