package com.skywing.desktop

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.skywing.desktop.platform.FocusCause
import com.skywing.desktop.platform.KeyboardCover
import com.skywing.desktop.platform.LocalTouchKeyboard
import com.skywing.desktop.platform.ScreenRect
import com.skywing.desktop.platform.TouchKeyboardControl
import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalFingerPress
import com.skywing.desktop.ui.adaptive.LocalFocusVisible
import com.skywing.desktop.ui.adaptive.LocalLiveInput
import java.awt.Window
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * M5 Part 1 (spec 6.2–6.5): a text box tells the touch keyboard when it gets and loses the cursor and why (a finger, a
 * mouse or a key), asks again on a press while it has the cursor, keeps itself above a keyboard that covers it, and
 * acts on Enter as its caller says.
 */
@OptIn(ExperimentalTestApi::class)
class SkyFieldKeyboardTest {
    @get:Rule val compose = createComposeRule()

    private val keyboard = RecordingKeyboard()

    private fun show(
        finger: Boolean = false,
        live: InputMode = InputMode.Mouse,
        focusVisible: Boolean = false,
        content: @Composable () -> Unit,
    ) = compose.setContent {
        CompositionLocalProvider(
            LocalTouchKeyboard provides keyboard,
            LocalFingerPress provides { finger },
            LocalLiveInput provides { live },
            LocalFocusVisible provides focusVisible,
        ) { content() }
    }

    @Composable
    private fun field(tag: String = "box", secret: Boolean = false, enter: EnterAction? = null, modifier: Modifier = Modifier) {
        var text by remember { mutableStateOf("") }
        SkyField(text, { text = it }, "Name", modifier.testTag(tag), secret = secret, enter = enter)
    }

    private fun enter(tag: String = "box") {
        compose.onNodeWithTag(tag).performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
    }

    private fun got() = keyboard.calls.filter { it.startsWith("got") }

    @Test fun aFingerPressAsksWithFinger() {
        show(finger = true) { field() }
        compose.onNodeWithTag("box").performMouseInput { click() }
        compose.waitForIdle()
        assertEquals(listOf("got(FINGER, false)"), got())
    }

    @Test fun aMouseClickAsksWithMouse() {
        show(finger = false) { field() }
        compose.onNodeWithTag("box").performMouseInput { click() }
        compose.waitForIdle()
        assertEquals(listOf("got(MOUSE, false)"), got())
    }

    @Test fun focusByKeyAsksWithKey() {
        show(focusVisible = true) { field() }
        compose.onNodeWithTag("box").requestFocus()
        compose.waitForIdle()
        assertEquals(listOf("got(KEY, false)"), got())
    }

    @Test fun focusGivenRightAfterAFingerPressCountsAsFinger() {
        show(live = InputMode.Touch, focusVisible = false) { field() }
        compose.onNodeWithTag("box").requestFocus()
        compose.waitForIdle()
        assertEquals(listOf("got(FINGER, false)"), got())
    }

    @Test fun aBoxUnderTheKeyboardIsBroughtAbove() {
        show {
            CompositionLocalProvider(LocalKeyboardCover provides KeyboardCover(357f, 398f, 882f, docked = false)) {
                Column(Modifier.fillMaxWidth().height(700.dp).verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(600.dp))
                    field(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(800.dp))
                }
            }
        }
        compose.waitForIdle()
        assertTrue(compose.onNodeWithTag("box").getBoundsInRoot().bottom > 349.dp, "it starts under the keyboard")
        compose.onNodeWithTag("box").requestFocus()
        compose.waitForIdle()
        val bottom = compose.onNodeWithTag("box").getBoundsInRoot().bottom
        assertTrue(bottom <= 349.dp, "its bottom is $bottom")
    }

    @Test fun aSecondPressInTheBoxAsksAgain() {
        show { field() }
        compose.onNodeWithTag("box").performMouseInput { click() }
        compose.waitForIdle()
        compose.onNodeWithTag("box").performMouseInput { click() }
        compose.waitForIdle()
        assertEquals(1, keyboard.calls.count { it == "pressed(MOUSE)" })
    }

    @Test fun leavingTellsLostCursor() {
        show {
            Column {
                field()
                Box(Modifier.size(20.dp).testTag("button").focusable())
            }
        }
        compose.onNodeWithTag("box").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithTag("button").requestFocus()
        compose.waitForIdle()
        assertEquals(1, keyboard.calls.count { it == "lost" })
    }

    @Test fun showingThePasswordDropsThePasswordScope() {
        val secret = mutableStateOf(true)
        show { field(secret = secret.value) }
        compose.onNodeWithTag("box").requestFocus()
        compose.waitForIdle()
        assertTrue(got().single().endsWith("true)"))
        secret.value = false
        compose.waitForIdle()
        assertEquals(listOf("secret(false)"), keyboard.calls.filter { it.startsWith("secret") })
    }

    @Test fun enterNextMovesTheCursor() {
        val second = FocusRequester()
        show {
            Column {
                field("first", enter = EnterAction.Next(second))
                field("second", modifier = Modifier.focusRequester(second))
            }
        }
        compose.onNodeWithTag("first").requestFocus()
        compose.waitForIdle()
        enter("first")
        compose.onNodeWithTag("second").assertIsFocused()
        assertFalse("enter" in keyboard.calls)
    }

    @Test fun enterDoneWhenEnabledPresses() {
        var pressed = 0
        show { field(enter = EnterAction.Done(enabled = true) { pressed++ }) }
        compose.onNodeWithTag("box").requestFocus()
        enter()
        assertEquals(1, pressed)
        assertEquals(1, keyboard.calls.count { it == "enter" })
    }

    @Test fun enterDoneWhenGreyedDoesNothing() {
        var pressed = 0
        show { field(enter = EnterAction.Done(enabled = false) { pressed++ }) }
        compose.onNodeWithTag("box").requestFocus()
        enter()
        assertEquals(0, pressed)
        assertFalse("enter" in keyboard.calls)
    }

    @Test fun enterSearchLetsTheCallerSeeEnter() {
        var searched = 0
        var callerSaw = 0
        show {
            field(
                enter = EnterAction.Search { searched++ },
                modifier = Modifier.onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && it.key == Key.Enter) callerSaw++
                    false
                },
            )
        }
        compose.onNodeWithTag("box").requestFocus()
        enter()
        assertEquals(1, searched)
        assertEquals(1, callerSaw)
        assertEquals(1, keyboard.calls.count { it == "enter" })
    }

    @Test fun pageSearchEnterCallsOnEnter() {
        var entered = 0
        val box = SearchBox().apply { open = true }
        show {
            var text by remember { mutableStateOf("") }
            SearchButton(box, text, { text = it }, "Search here", modifier = Modifier.testTag("box"), onEnter = { entered++ })
        }
        compose.onNodeWithTag("box").requestFocus()
        enter()
        assertEquals(1, entered)
        assertEquals(1, keyboard.calls.count { it == "enter" })
    }

    private class RecordingKeyboard : TouchKeyboardControl {
        val calls = mutableListOf<String>()
        override val position: State<ScreenRect?> = mutableStateOf(null)
        override fun gotCursor(window: Window?, cause: FocusCause, secret: Boolean) { calls += "got($cause, $secret)" }
        override fun pressedInBox(window: Window?, cause: FocusCause, secret: Boolean) { calls += "pressed($cause)" }
        override fun lostCursor() { calls += "lost" }
        override fun secretChanged(secret: Boolean) { calls += "secret($secret)" }
        override fun enterUsed() { calls += "enter" }
        override fun windowGone(window: Window) { calls += "gone" }
    }
}
