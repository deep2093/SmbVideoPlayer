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
    private val keys = listOf("experimental_smooth_60fps", SmoothingState.PICKED, SmoothingState.PICKED_BEFORE, "native_power_mode",
        GpuQualityStore.KEY, GpuQualityStore.CHECKED_AT, "native_gpu_failed_$version", "native_gpu_stalls_$version")
    private lateinit var before: Map<String, Any?>

    @Before fun keep() { before = keys.associateWith { prefs.all[it] } }

    @After fun putBack() {
        val edit = prefs.edit()
        for ((key, value) in before) when (value) {
            null -> edit.remove(key)
            is Boolean -> edit.putBoolean(key, value)
            is Int -> edit.putInt(key, value)
            is Long -> edit.putLong(key, value)
            is String -> edit.putString(key, value)
        }
        edit.commit()
    }

    /** The size is the one for the kind of device: 900p on a phone, 1080p on a tablet. */
    @Test fun aDeviceWhereNothingWasChosenHasTheAppsOwnStartValues() {
        val size = if (context.resources.configuration.smallestScreenWidthDp < 600) 1 else 2
        prefs.edit().apply { keys.forEach { remove(it) } }.commit()
        assertEquals(
            SmoothSettings(on = false, quality = size, powerMode = 1, check = null, gpuGivenUp = false, stalls = 0),
            GpuPlaybackReport.settings(context),
        )
    }

    @Test fun whatWasChosenAndCheckedIsRead() {
        prefs.edit().putBoolean("experimental_smooth_60fps", true).putInt(SmoothingState.PICKED, 3).putInt("native_power_mode", 2)
            .putBoolean("native_gpu_failed_$version", true).putInt("native_gpu_stalls_$version", 3).commit()
        GpuQualityStore.save(context, "1|900p is the highest level that kept up")
        assertEquals(
            SmoothSettings(on = true, quality = 3, powerMode = 2, check = "1|900p is the highest level that kept up", gpuGivenUp = true, stalls = 3),
            GpuPlaybackReport.settings(context),
        )
    }
}
