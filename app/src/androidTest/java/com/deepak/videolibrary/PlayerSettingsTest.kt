package com.deepak.videolibrary

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.ui.GpuQualityStore
import com.deepak.videolibrary.ui.PlayerSettings
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Settings, Player (owner, 2026-12-21): what left the player's three-dot menu, over the same saved settings as before. */
class PlayerSettingsTest {
    @get:Rule val rule = appComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
    private val before = HashMap<String, Any?>(prefs.all)

    @Before fun startAsNew() { prefs.edit().clear().commit() }

    @After fun putBack() {
        val edit = prefs.edit().clear()
        before.forEach { (key, value) ->
            when (value) {
                is Boolean -> edit.putBoolean(key, value)
                is Float -> edit.putFloat(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is String -> edit.putString(key, value)
            }
        }
        edit.commit()
    }

    private fun show(smoothing: Boolean = true) {
        rule.setContent { VideoLibraryTheme { Column(Modifier.verticalScroll(rememberScrollState())) { PlayerSettings(smoothing) } } }
    }

    private fun tap(words: String) = rule.onNodeWithText(words).performScrollTo().performClick()
    private fun switch(words: String) = rule.onNode(isToggleable() and hasAnyAncestor(hasText(words)))

    @Test fun eachRowWritesItsSetting() {
        show()
        tap("2×")
        tap("Picture in picture when you leave")
        tap("Show frame rate")
        tap("900p")
        tap("Battery")
        rule.runOnIdle {
            assertEquals(2f, prefs.getFloat("hold_speed", 0f), 0f)
            assertEquals(true, prefs.getBoolean("pip_enabled", false))
            assertEquals(false, prefs.getBoolean("show_fps_indicator", true))
            assertEquals(1, prefs.getInt("native_quality", -1))
            assertEquals(0, prefs.getInt("native_power_mode", -1))
        }
    }

    @Test fun whatWasSetBeforeIsShown() {
        prefs.edit().putFloat("hold_speed", 1.75f).putBoolean("pip_enabled", true).putBoolean("show_fps_indicator", false)
            .putInt("native_quality", 0).putInt("native_power_mode", 2).commit()
        show()
        listOf("1.75×", "720p", "Quality").forEach { rule.onNodeWithText(it).performScrollTo().assertIsSelected() }
        switch("Picture in picture when you leave").assertIsOn()
        switch("Show frame rate").assertIsOff()
    }

    /** The page shows the size the device starts at, and to look at it picks nothing. */
    @Test fun whereNobodyPickedASizeTheOneForThisDeviceIsShown() {
        show()
        rule.onNodeWithText(if (context.resources.configuration.smallestScreenWidthDp < 600) "900p" else "1080p").performScrollTo().assertIsSelected()
        rule.runOnIdle { assertEquals(false, prefs.contains("native_quality")) }
    }

    /** HDR films play in regular mode: the page has no switch for them, also where an older version saved one as on. */
    @Test fun thereIsNoSwitchForHdrFilms() {
        prefs.edit().putBoolean("experimental_hdr_smoothing", true).commit()
        show()
        rule.onNodeWithText("Smooth HDR (test)").assertDoesNotExist()
        rule.onNodeWithText("Show frame rate").performScrollTo().assertExists()
    }

    @Test fun onlySizesThisDeviceKeepsUpWithAreOffered() {
        GpuQualityStore.save(context, "1|900p is the highest level that kept up")
        show()
        rule.onNodeWithText("900p").performScrollTo().assertIsSelected()
        rule.onNodeWithText("1080p").assertDoesNotExist()
    }

    @Test fun withoutTheSmoothingEngineItsRowsAreAway() {
        show(smoothing = false)
        rule.onNodeWithText("Hold to speed up").assertExists()
        rule.onNodeWithText("Smoothing quality").assertDoesNotExist()
        rule.onNodeWithText("Smoothing power").assertDoesNotExist()
    }
}
