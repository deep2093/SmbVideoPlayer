package com.deepak.videolibrary

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.deepak.videolibrary.ui.CompactMenu
import com.deepak.videolibrary.ui.FloatingLibraryNavigation
import com.deepak.videolibrary.ui.IconAction
import com.deepak.videolibrary.ui.MenuAction
import com.deepak.videolibrary.ui.SwitchRow
import com.deepak.videolibrary.ui.TwoWayChoice
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Touch feedback across the app (owner, 2026-12-15): the shared buttons, switches, tabs and menus each give a tap. */
class HapticsTest {
    @get:Rule val rule = createComposeRule()

    private class Recorder : HapticFeedback {
        val seen = mutableListOf<HapticFeedbackType>()
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { seen += hapticFeedbackType }
    }

    @Test fun buttonsSwitchesTabsAndMenusGiveTouchFeedback() {
        val recorder = Recorder()
        var on by mutableStateOf(false)
        var menu by mutableStateOf(true)
        rule.setContent {
            VideoLibraryTheme {
                CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                    Column {
                        IconAction(Icons.Outlined.Search, "Search", primary = true, onClick = {})
                        SwitchRow("Glass", null, on) { on = it }
                        TwoWayChoice(listOf("Day", "Night"), 0) {}
                        FloatingLibraryNavigation(0, listOf("Phone", "Folders"), listOf(Icons.Outlined.PhoneAndroid, Icons.Outlined.Folder)) {}
                        CompactMenu(menu, onDismiss = { menu = false }, actions = listOf(MenuAction("Rename") {}))
                    }
                }
            }
        }
        fun step(action: () -> Unit): HapticFeedbackType? {
            val before = recorder.seen.size
            action()
            rule.waitForIdle()
            return recorder.seen.drop(before).lastOrNull()
        }
        assertEquals(HapticFeedbackType.ContextClick, step { rule.onNodeWithText("Rename").performClick() })
        assertEquals(HapticFeedbackType.ContextClick, step { rule.onNodeWithContentDescription("Search").performClick() })
        assertEquals(HapticFeedbackType.ToggleOn, step { rule.onNodeWithText("Glass").performClick() })
        assertEquals(HapticFeedbackType.ToggleOff, step { rule.onNodeWithText("Glass").performClick() })
        assertEquals(HapticFeedbackType.SegmentTick, step { rule.onNodeWithText("Night").performClick() })
        assertEquals(HapticFeedbackType.SegmentTick, step { rule.onNodeWithText("Folders").performClick() })
    }
}
