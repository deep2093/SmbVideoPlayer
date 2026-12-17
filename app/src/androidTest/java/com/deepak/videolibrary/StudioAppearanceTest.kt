package com.deepak.videolibrary

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.ui.LocalAppHapticsEnabled
import com.deepak.videolibrary.ui.LocalLibraryTheme
import com.deepak.videolibrary.ui.rememberHaptics
import com.deepak.videolibrary.ui.LocalStudioMotion
import com.deepak.videolibrary.ui.ThemeSettings
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class StudioAppearanceTest {
    @get:Rule val rule = createComposeRule()

    @Test fun mutedActionsStaySilentAcrossNewDialogViews() {
        val events = mutableListOf<HapticFeedbackType>()
        val recorder = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                events += hapticFeedbackType
            }
        }
        rule.setContent {
            CompositionLocalProvider(LocalAppHapticsEnabled provides false) {
                Dialog(onDismissRequest = {}) {
                    CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                        val feedback = rememberHaptics()
                        androidx.compose.material3.Button(onClick = { feedback.confirm() }) { Text("Apply") }
                    }
                }
            }
        }
        rule.onNodeWithText("Apply").performClick()
        rule.runOnIdle { assertEquals(emptyList<HapticFeedbackType>(), events) }
    }

    @Test fun realPreferenceSwitchesPersistAndMuteTheThemeChooser() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        val before = prefs.all
        val feedback = mutableListOf<HapticFeedbackType>()
        val recorder = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                feedback += hapticFeedbackType
            }
        }
        try {
            prefs.edit().putString("theme", "FIESTA").putString("theme_mode", "NIGHT")
                .putBoolean("haptic_feedback", true).putBoolean("studio_motion", true).commit()
            rule.setContent {
                CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                    VideoLibraryTheme {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            Text(LocalLibraryTheme.current.id)
                            if (!LocalStudioMotion.current) Text("Accent motion disabled")
                            ThemeSettings()
                        }
                    }
                }
            }
            rule.onNodeWithText("FIESTA_NIGHT").assertExists()
            rule.onNodeWithContentDescription("Fiesta").assertIsSelected()
            rule.onNodeWithText("Theme animations").performScrollTo().performClick()
            rule.onNodeWithText("Accent motion disabled").assertExists()
            assertEquals(false, prefs.getBoolean("studio_motion", true))
            rule.onNodeWithText("Haptic feedback").performScrollTo().performClick()
            rule.waitForIdle()
            assertEquals(false, prefs.getBoolean("haptic_feedback", true))
            rule.runOnIdle { feedback.clear() }
            rule.onNodeWithContentDescription("Nightwave").performScrollTo().performClick()
            rule.onNodeWithText("NIGHTWAVE_NIGHT").assertExists()
            rule.runOnIdle { assertEquals(emptyList<HapticFeedbackType>(), feedback) }
            rule.onNodeWithText("Haptic feedback").performScrollTo().performClick()
            rule.waitForIdle()
            rule.runOnIdle { feedback.clear() }
            rule.onNodeWithContentDescription("Fiesta").performScrollTo().performClick()
            rule.runOnIdle {
                assertEquals("FIESTA", prefs.getString("theme", null))
                assertEquals(listOf(HapticFeedbackType.SegmentTick), feedback)
            }
        } finally {
            val edit = prefs.edit()
            for (key in listOf("theme", "theme_mode", "studio_motion", "haptic_feedback")) {
                when (val old = before[key]) {
                    is Boolean -> edit.putBoolean(key, old)
                    is String -> edit.putString(key, old)
                    else -> edit.remove(key)
                }
            }
            edit.commit()
        }
    }
}
