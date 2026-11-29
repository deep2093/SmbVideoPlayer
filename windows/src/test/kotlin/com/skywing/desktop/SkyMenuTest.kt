package com.skywing.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.Adaptive
import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import org.junit.Rule
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * One menu style for every menu (owner, 2026-11-30, canvas board 1): 32 dp rows with a mouse and 44 dp with touch, a
 * dot for the chosen choice, and choices that open at the side of the menu, by pointing or with →.
 */
@OptIn(ExperimentalTestApi::class)
class SkyMenuTest {
    @get:Rule val compose = createComposeRule()

    private val ran = mutableListOf<String>()
    private var open by mutableStateOf(true)

    private val menu = listOf(
        MenuAction("Play", SkyIcon.Play, shortcut = "Enter") { ran += "play" },
        MenuAction(
            "Add to", SkyIcon.FolderAdd, dividerBefore = true,
            children = listOf(
                MenuAction("Folder…", SkyIcon.Folder) { ran += "folder" },
                MenuAction("Virtual folder…", SkyIcon.Grid) { ran += "virtual" },
            ),
        ),
        MenuAction(
            "Size", SkyIcon.AspectRatio, hint = "Medium",
            children = listOf(MenuAction("Small", chosen = false) { ran += "small" }, MenuAction("Medium", chosen = true) { ran += "medium" }),
        ),
        MenuAction("Delete…", SkyIcon.Delete, shortcut = "Del", dividerBefore = true, danger = true) { ran += "delete" },
    )

    private fun show(input: InputMode = InputMode.Mouse) {
        compose.setContent {
            CompositionLocalProvider(LocalAdaptive provides Adaptive(1280.dp, input)) {
                Box(Modifier.size(900.dp, 700.dp)) { SkyMenu(open, { open = false }, menu) }
            }
        }
        compose.waitForIdle()
    }

    private fun row(label: String) = compose.onNode(hasText(label) and hasClickAction())

    /** A row of the Size choices ("Medium" is also the Size row's current choice). */
    private fun sizeChoice(label: String) = compose.onNode(hasText(label) and hasClickAction() and hasText("Size").not())

    private fun height(label: String) = with(compose.density) { row(label).fetchSemanticsNode().boundsInRoot.height.toDp().value }

    @Test fun rowsAre32dpWithAMouse() {
        show(InputMode.Mouse)
        assertTrue(abs(height("Play") - 32f) < 0.6f, "a row is 32 dp, was ${height("Play")}")
    }

    @Test fun rowsAre44dpWithTouch() {
        show(InputMode.Touch)
        assertTrue(abs(height("Play") - 44f) < 0.6f, "a row is 44 dp, was ${height("Play")}")
    }

    @Test fun pointingAtARowWithChoicesOpensThemBesideTheMenu() {
        show()
        row("Add to").performMouseInput { moveTo(center) }
        compose.waitForIdle()
        row("Folder…").assertIsDisplayed()
        val parent = row("Add to").fetchSemanticsNode().boundsInWindow
        val child = row("Folder…").fetchSemanticsNode().boundsInWindow
        assertTrue(child.left >= parent.right - 2f, "the choices open beside the menu, not over it")
        assertTrue(abs(child.top - parent.top) < 12f, "the first choice is level with its row")
    }

    @Test fun pointingAtAnotherRowClosesTheChoices() {
        show()
        row("Add to").performMouseInput { moveTo(center) }
        compose.waitForIdle()
        row("Folder…").assertIsDisplayed()
        row("Play").performMouseInput { moveTo(center) }
        compose.waitForIdle()
        row("Folder…").assertDoesNotExist()
    }

    @Test fun choosingAChoiceRunsItAndClosesTheWholeMenu() {
        show()
        row("Add to").performClick()
        compose.waitForIdle()
        row("Virtual folder…").performClick()
        compose.waitForIdle()
        assertEquals(listOf("virtual"), ran)
        assertFalse(open)
    }

    @Test fun rightArrowOpensTheChoicesAndLeftArrowClosesOnlyThem() {
        show()
        row("Add to").requestFocus()
        row("Add to").performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        row("Folder…").assertIsFocused()
        row("Folder…").performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitForIdle()
        row("Folder…").assertDoesNotExist()
        assertTrue(open, "the menu stays open")
        row("Add to").assertIsFocused()
    }

    @Test fun enterChoosesTheFocusedChoice() {
        show()
        row("Add to").requestFocus()
        row("Add to").performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        row("Folder…").performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        assertEquals(listOf("folder"), ran)
        assertFalse(open)
    }

    @Test fun theChosenChoiceIsSelected() {
        show()
        row("Size").performClick()
        compose.waitForIdle()
        sizeChoice("Medium").assertIsSelected()
        sizeChoice("Small").assertIsNotSelected()
    }

    @Test fun aRowWithChoicesShowsTheCurrentOne() {
        show()
        row("Size").assert(hasText("Medium"))
    }
}
