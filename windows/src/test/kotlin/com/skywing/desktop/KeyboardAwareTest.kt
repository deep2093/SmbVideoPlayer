package com.skywing.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.skywing.desktop.platform.KeyboardCover
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * M5 Part 1 (spec 6.3): a docked keyboard gives the page a space at its bottom, over 200 ms (at once with Windows'
 * animation effects off); a floating one gives none; a dialog moves up above the keyboard and gets shorter if it must.
 * Sizes are in a 1280 × 800 dp window.
 */
@OptIn(ExperimentalTestApi::class)
class KeyboardAwareTest {
    private val docked = KeyboardCover(466f, 0f, 1280f, docked = true)
    private val floating = KeyboardCover(357f, 398f, 882f, docked = false)

    private fun window(block: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(1280, 800) { block() }

    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag).getBoundsInRoot().top.value
    private fun ComposeUiTest.bottom(tag: String) = onNodeWithTag(tag).getBoundsInRoot().bottom.value
    private fun ComposeUiTest.height(tag: String) = onNodeWithTag(tag).getBoundsInRoot().let { it.bottom - it.top }.value

    @Composable
    private fun page() {
        Box(Modifier.fillMaxSize().keyboardSpace()) { Box(Modifier.fillMaxSize().testTag("page")) }
    }

    @Test fun dockedKeyboardGivesThePageSpace() {
        for (animations in listOf(true, false)) window {
            val cover = mutableStateOf<KeyboardCover?>(null)
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalKeyboardCover provides cover.value, LocalAnimationEffects provides animations) { page() }
            }
            mainClock.advanceTimeByFrame()
            assertEquals(800f, bottom("page"), 0.5f)
            cover.value = docked
            mainClock.advanceTimeBy(100)
            if (animations) assertTrue(bottom("page") > 467f, "still moving at 100 ms: ${bottom("page")}")
            else assertEquals(466f, bottom("page"), 0.5f, "at once without animation effects")
            mainClock.advanceTimeBy(150)
            assertEquals(466f, bottom("page"), 0.5f, "a 334 dp space")
        }
    }

    @Test fun floatingKeyboardGivesNoSpace() = window {
        setContent { CompositionLocalProvider(LocalKeyboardCover provides floating) { page() } }
        waitForIdle()
        assertEquals(800f, bottom("page"), 0.5f)
    }

    @Test fun aDialogLiftsAboveTheKeyboard() = window {
        setContent {
            CompositionLocalProvider(LocalKeyboardCover provides floating) {
                Column {
                    Spacer(Modifier.height(300.dp))
                    Box(Modifier.fillMaxWidth().keyboardLift().testTag("dialog").height(200.dp))
                }
            }
        }
        waitForIdle()
        assertEquals(149f, top("dialog"), 0.5f)
        assertEquals(200f, height("dialog"), 0.5f)
    }

    @Test fun aTallDialogIsCappedAboveTheKeyboard() = window {
        setContent {
            CompositionLocalProvider(LocalKeyboardCover provides floating) {
                Column {
                    Spacer(Modifier.height(150.dp))
                    Box(Modifier.fillMaxWidth().keyboardLift().testTag("dialog").height(500.dp))
                }
            }
        }
        waitForIdle()
        assertEquals(8f, top("dialog"), 0.5f)
        assertTrue(height("dialog") <= 341.5f, "height ${height("dialog")}")
    }

    @Test fun noKeyboardLeavesTheDialogAlone() = window {
        setContent {
            Column {
                Spacer(Modifier.height(300.dp))
                Box(Modifier.fillMaxWidth().keyboardLift().testTag("dialog").height(500.dp))
            }
        }
        waitForIdle()
        assertEquals(300f, top("dialog"), 0.5f)
        assertEquals(500f, height("dialog"), 0.5f)
    }
}
