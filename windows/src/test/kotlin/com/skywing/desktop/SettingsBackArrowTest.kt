package com.skywing.desktop

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Small batch polish (owner, 2026-12-01: "no back button in setting still"): with the list and the page side by side,
 * the page has its Back arrow before the breadcrumb too. It goes to the Settings page before, else leaves Settings.
 */
class SettingsBackArrowTest {
    @get:Rule val compose = createComposeRule()

    private var left = 0
    private val first = SETTINGS_GROUPS.first().pages.first().title

    private fun row(nav: SettingsNavigation, leaveTo: String? = "Home") {
        compose.setContent { SettingsBackRow(nav, twoPanes = true, leaveTo = leaveTo, onLeave = { left++ }) }
        compose.waitForIdle()
    }

    @Test fun withNothingBeforeTheArrowLeavesSettings() {
        row(SettingsNavigation())
        compose.onNodeWithText("Back to Home").performClick()
        assertEquals(1, left)
    }

    @Test fun afterAnotherPageTheArrowGoesBackToIt() {
        val nav = SettingsNavigation().apply { openPage("Appearance") }
        row(nav)
        compose.onNodeWithText("Back to $first").performClick()
        compose.waitForIdle()
        assertNull(nav.open)
        assertEquals(0, left)
        compose.onNodeWithText("Back to Home").assertExists()
    }

    // Review fix (owner's yes, 2026-12-01): with one pane Back clears the page at once and the page slides out after it.
    // Its arrow stays through the slide, and a press during it does nothing (it must not leave Settings).
    @Test fun onePanesArrowStaysWhileThePageSlidesOut() {
        val nav = SettingsNavigation()
        compose.setContent { SettingsBackRow(nav, twoPanes = false, leaveTo = "Home", onLeave = { left++ }, shown = "Playback") }
        compose.waitForIdle()
        compose.onNodeWithText("Back to Settings").performClick()
        compose.waitForIdle()
        assertEquals(0, left, "a press during the slide stays in Settings")
        assertNull(nav.open)
    }

    @Test fun withNowhereToGoThereIsNoArrow() {
        row(SettingsNavigation(), leaveTo = null)
        compose.onNodeWithText("Back to Home").assertDoesNotExist()
        compose.onNodeWithText("Settings").assertExists()
    }
}
