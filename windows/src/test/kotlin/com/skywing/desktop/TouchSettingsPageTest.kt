package com.skywing.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.skywing.desktop.platform.KeyboardPreferences
import com.skywing.desktop.platform.KeyboardSetting
import java.util.prefs.Preferences
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** M5 Part 1 (spec 6.6): Settings › Touch and controller, where the touch keyboard's setting is chosen and saved. */
class TouchSettingsPageTest {
    @get:Rule val compose = createComposeRule()

    private val node = Preferences.userRoot().node("com/skywing/desktop/test-touch-page-" + System.nanoTime())

    @AfterTest fun cleanUp() = node.removeNode()

    private fun show() = compose.setContent { Column { TouchAndControllerPage(KeyboardPreferences(node)) } }

    @Test fun choosingNeverSavesIt() {
        show()
        compose.onNodeWithText("Never").performClick()
        compose.waitForIdle()
        assertEquals(KeyboardSetting.NEVER, KeyboardPreferences(node).setting())
    }

    @Test fun theLineExplainsAutomatic() {
        show()
        compose.onNodeWithText("Show touch keyboard").assertExists()
        compose.onNodeWithText("Automatic: when you tap a box with a finger or pen, or click one on a handheld.").assertExists()
    }
}
