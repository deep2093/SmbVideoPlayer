package com.deepak.videolibrary.player

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.ui.GpuQualityStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The playback report reads the smoothing's settings from where the player's settings page and the device check keep them. */
class SmoothSettingsOnTheDeviceTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
    private val version = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
    private val keys = listOf("experimental_smooth_60fps", "native_quality", "native_power_mode", "experimental_hdr_smoothing",
        "native_gpu_levels_v2", "native_gpu_failed_$version", "native_gpu_stalls_$version")
    private lateinit var before: Map<String, Any?>

    @Before fun keep() { before = keys.associateWith { prefs.all[it] } }

    @After fun putBack() {
        val edit = prefs.edit()
        for ((key, value) in before) when (value) {
            null -> edit.remove(key)
            is Boolean -> edit.putBoolean(key, value)
            is Int -> edit.putInt(key, value)
            is String -> edit.putString(key, value)
        }
        edit.commit()
    }

    @Test fun aDeviceWhereNothingWasChosenHasTheAppsOwnStartValues() {
        prefs.edit().apply { keys.forEach { remove(it) } }.commit()
        assertEquals(
            SmoothSettings(on = false, quality = 2, powerMode = 1, hdrTest = false, check = null, gpuGivenUp = false, stalls = 0),
            GpuPlaybackReport.settings(context),
        )
    }

    @Test fun whatWasChosenAndCheckedIsRead() {
        prefs.edit().putBoolean("experimental_smooth_60fps", true).putInt("native_quality", 3).putInt("native_power_mode", 2)
            .putBoolean("experimental_hdr_smoothing", true).putBoolean("native_gpu_failed_$version", true).putInt("native_gpu_stalls_$version", 3).commit()
        GpuQualityStore.save(context, "1|900p is the highest level that kept up")
        assertEquals(
            SmoothSettings(on = true, quality = 3, powerMode = 2, hdrTest = true, check = "1|900p is the highest level that kept up", gpuGivenUp = true, stalls = 3),
            GpuPlaybackReport.settings(context),
        )
    }
}
