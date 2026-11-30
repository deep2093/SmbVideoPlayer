package com.skywing.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import com.skywing.desktop.ui.adaptive.LocalFingerPress
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Small batch polish: the bars are icons only, and a finger can't hover for a tooltip, so a finger that holds an
 * icon-only button sees its name, and letting go then doesn't press it. Windows gives SkyWing a finger as mouse input,
 * so these presses are mouse input with [LocalFingerPress] saying "finger", as on the handheld.
 */
@OptIn(ExperimentalTestApi::class)
class FingerHoldNameTest {
    @get:Rule val compose = createComposeRule()

    private var clicks = 0

    private fun button(finger: Boolean) {
        compose.setContent {
            CompositionLocalProvider(LocalFingerPress provides { finger }) {
                SkyIconButton(SkyIcon.Shuffle, "Shuffle", { clicks++ })
            }
        }
        compose.waitForIdle()
    }

    private fun hold(millis: Long) {
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Shuffle").performMouseInput { moveTo(center); press() }
        compose.mainClock.advanceTimeBy(millis)
        // The button is the first "Shuffle"; after a finger's hold its name above it is the second.
        compose.onAllNodesWithText("Shuffle")[0].performMouseInput { release() }
        compose.mainClock.advanceTimeBy(100)
    }

    @Test fun aFingerHoldShowsTheNameAndDoesNotPress() {
        button(finger = true)
        hold(FINGER_HOLD_MILLIS + 200)
        compose.onNodeWithTag(HELD_NAME_TAG).assertTextEquals("Shuffle")
        assertEquals(0, clicks)
    }

    @Test fun theNameGoesAWhileAfterLettingGo() {
        button(finger = true)
        hold(FINGER_HOLD_MILLIS + 200)
        compose.mainClock.advanceTimeBy(HELD_NAME_STAYS_MILLIS + 200)
        compose.onAllNodesWithTag(HELD_NAME_TAG).assertCountEquals(0)
    }

    @Test fun aFingerTapStillPresses() {
        button(finger = true)
        compose.onNodeWithText("Shuffle").performMouseInput { click(center) }
        assertEquals(1, clicks)
        compose.onAllNodesWithTag(HELD_NAME_TAG).assertCountEquals(0)
    }

    @Test fun aMouseHoldStillPresses() {
        button(finger = false)
        hold(FINGER_HOLD_MILLIS + 200)
        assertEquals(1, clicks)
        compose.onAllNodesWithTag(HELD_NAME_TAG).assertCountEquals(0)
    }
}
