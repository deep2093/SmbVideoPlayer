package com.skywing.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Search is a button on every page (owner, 2026-11-30, canvas board 3): a click or Ctrl+F slides the box open with the
 * cursor in it, in 0.2 s (at once with Windows' animation effects off). It stays open while it has text; Esc clears
 * the text and closes it; an empty box closes when the focus leaves it.
 */
@OptIn(ExperimentalTestApi::class)
class SearchBoxTest {
    @get:Rule val compose = createComposeRule()

    private var text by mutableStateOf("")
    private val box = SearchBox()
    private val targets = SearchTargets()

    private fun show(animations: Boolean = true) {
        compose.setContent {
            CompositionLocalProvider(LocalAnimationEffects provides animations, LocalSearchTargets provides targets) {
                // The outer Esc stands for the app's own back (shellBack), which gets what the page leaves.
                Column(Modifier.onKeyEvent { e -> (e.type == KeyEventType.KeyDown && e.key == Key.Escape).also { if (it) backs++ } }) {
                    Column(Modifier.searchKey(box)) {
                        SkyButton("Other", {})
                        SearchButton(box, text, { text = it }, "Search here")
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun button() = compose.onNode(hasText("Search here") and hasClickAction() and hasSetTextAction().not())

    private fun field() = compose.onNode(hasContentDescription("Search here") and hasSetTextAction())

    private fun fieldWidth(): Float = with(compose.density) { field().fetchSemanticsNode().size.width.toDp().value }

    private fun other() = compose.onNodeWithText("Other")

    private var backs = 0

    @Test fun escElsewhereOnThePageClearsAndClosesTheBoxFirstThenGoesBack() {
        show()
        button().performClick()
        compose.waitForIdle()
        field().performTextInput("clip")
        other().requestFocus()
        compose.waitForIdle()

        other().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals("", text)
        field().assertDoesNotExist()
        assertEquals(0, backs)
        other().assertIsFocused()

        other().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals(1, backs)
    }

    @Test fun theSearchStartsAsAButton() {
        show()
        button().assertExists()
        field().assertDoesNotExist()
    }

    @Test fun aClickOpensTheBoxWithTheCursorInIt() {
        show()
        button().performClick()
        compose.waitForIdle()
        field().assertIsFocused()
    }

    @Test fun ctrlFOpensTheBoxFromAnywhereOnThePage() {
        show()
        other().requestFocus()
        other().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.F) } }
        compose.waitForIdle()
        field().assertIsFocused()
    }

    @Test fun aCtrlFNothingUsedOpensTheNewestPagesSearch() {
        show()
        var took = false
        compose.runOnIdle { took = targets.focusNewest() }
        assertTrue(took)
        compose.waitForIdle()
        field().assertIsFocused()
    }

    @Test fun aSearchThePageDoesNotShowTakesNoCtrlF() {
        assertFalse(SearchBox().open(), "a box that isn't on screen")
    }

    @Test fun theBoxSlidesOpenInAFifthOfASecond() {
        show(animations = true)
        compose.mainClock.autoAdvance = false
        button().performClick()
        compose.mainClock.advanceTimeBy(100)
        val half = fieldWidth()
        assertTrue(half > 45f && half < 235f, "half way after 0.1 s, was $half dp")
        compose.mainClock.advanceTimeBy(300)
        assertEquals(SEARCH_BOX_WIDTH.value, fieldWidth(), 0.6f)
    }

    @Test fun withAnimationsOffItOpensAtOnce() {
        show(animations = false)
        compose.mainClock.autoAdvance = false
        button().performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(SEARCH_BOX_WIDTH.value, fieldWidth(), 0.6f)
    }

    @Test fun withTextItStaysOpenWhenTheFocusLeaves() {
        show()
        button().performClick()
        compose.waitForIdle()
        field().performTextInput("ab")
        other().requestFocus()
        compose.waitForIdle()
        field().assertExists()
        assertEquals("ab", text)
    }

    @Test fun anEmptyBoxClosesWhenTheFocusLeaves() {
        show()
        button().performClick()
        compose.waitForIdle()
        other().requestFocus()
        compose.waitForIdle()
        field().assertDoesNotExist()
        button().assertExists()
    }

    @Test fun escClearsTheTextAndClosesTheBoxLeavingTheFocusOnTheButton() {
        show()
        button().performClick()
        compose.waitForIdle()
        field().performTextInput("ab")
        field().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals("", text)
        field().assertDoesNotExist()
        button().assertIsFocused()
    }

    @Test fun aSearchWithTextShowsTheBox() {
        text = "ab"
        show()
        field().assertExists()
    }
}
