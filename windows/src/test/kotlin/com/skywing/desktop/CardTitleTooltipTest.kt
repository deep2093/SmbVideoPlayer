package com.skywing.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.Adaptive
import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import com.skywing.desktop.ui.adaptive.LocalFocusVisible
import java.io.File
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A card title cut with "…" slides sideways, so the whole name passes by, while the pointer rests on the card or, with the
 * keyboard in use, the card has the focus (owner, 2026-11-29; it replaced the M3 tooltip). A page puts the focus on a card
 * by itself, so without the keyboard only the pointer starts it; after a tap on the handheld nothing moves either. The "…"
 * stays until the title starts to move, and comes back when the pointer leaves. With Windows' Animation effects off
 * nothing moves and a tooltip shows the whole title instead. A title that fits never moves.
 */
@OptIn(ExperimentalTestApi::class)
class CardTitleTooltipTest {
    @get:Rule val compose = createComposeRule()

    private val long = "A very long scene title that cannot fit on a small card here"

    /** A 120 dp card with room under it, so the pointer can leave; the clock only moves when a test moves it. */
    private fun show(
        animations: Boolean = true,
        keyboard: Boolean = false,
        input: InputMode = InputMode.Mouse,
        card: @Composable () -> Unit,
    ) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(
                LocalAnimationEffects provides animations,
                LocalFocusVisible provides keyboard,
                LocalAdaptive provides Adaptive(1280.dp, input),
            ) {
                Column {
                    card()
                    Spacer(Modifier.height(80.dp).width(120.dp).testTag("away"))
                }
            }
        }
        later(100)
    }

    private fun video(title: String, animations: Boolean = true, keyboard: Boolean = false, input: InputMode = InputMode.Mouse) =
        show(animations, keyboard, input) {
        val entry = WindowsMediaEntry(File(System.getProperty("java.io.tmpdir"), "$title.mp4").path, "s", "PC", "Videos", 1, 1)
        VideoCard(entry, {}, modifier = Modifier.width(120.dp))
    }

    private fun later(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    /** Where the title's text starts: it moves left while the title slides. */
    private fun titleX(title: String): Float =
        compose.onNodeWithText(title, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x

    /**
     * Whether the title is laid out to the card's width and cut, so it ends in "…" (its overflow is Ellipsis). A sliding
     * title is laid out in full and overflows nothing. (Desktop's isLineEllipsized doesn't report the "…".)
     */
    private fun dotted(title: String): Boolean {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(title, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.first().hasVisualOverflow
    }

    private fun hover(title: String) = compose.onNodeWithText(title, useUnmergedTree = true).performMouseInput { moveTo(center) }

    /** The nodes that hold [title]: 1 is the card alone, 2 the card and a tooltip. */
    private fun holders(title: String) = compose.onAllNodesWithText(title).fetchSemanticsNodes().size

    @Test fun aCutTitleSlidesWhileThePointerRestsOnTheCard() {
        video(long)
        val still = titleX(long)
        hover(long)
        later(600 + 1000)
        assertTrue(titleX(long) < still - 5f, "the title moved left: ${titleX(long)} from $still")
        assertEquals(1, holders(long), "no tooltip: the title itself shows the rest")
    }

    @Test fun aCutTitleSlidesWhileTheCardHasTheKeyboardFocus() {
        video(long, keyboard = true)
        val still = titleX(long)
        compose.onNodeWithText(long).requestFocus()
        later(600 + 1000)
        assertTrue(titleX(long) < still - 5f, "the title moved left: ${titleX(long)} from $still")
    }

    @Test fun aCutTitleStaysStillWhileTheKeyboardIsNotInUse() {
        video(long, keyboard = false)
        val still = titleX(long)
        compose.onNodeWithText(long).requestFocus()
        later(600 + 1000)
        assertEquals(still, titleX(long), "a focus nobody sees moves nothing")
    }

    @Test fun theTitleGoesBackWhenThePointerLeaves() {
        video(long)
        val still = titleX(long)
        hover(long)
        later(600 + 1000)
        compose.onNodeWithTag("away").performMouseInput { moveTo(center) }
        later(100)
        assertEquals(still, titleX(long), "the title is back at its start")
        assertTrue(dotted(long), "and cut with \"…\" again")
    }

    @Test fun theDotsStayUntilTheTitleStartsToMove() {
        video(long)
        assertTrue(dotted(long), "cut with \"…\" before the pointer comes")
        hover(long)
        later(300)
        assertTrue(dotted(long), "a pointer passing over the card leaves the \"…\" where it is")
    }

    @Test fun aTapOnTheHandheldStartsNoSlide() {
        // Windows turns a tap into mouse input and leaves the hidden pointer on the card.
        video(long, input = InputMode.Touch)
        val still = titleX(long)
        hover(long)
        later(600 + 1000)
        assertEquals(still, titleX(long), "nothing moves after a tap")
    }

    @Test fun aTitleThatFitsNeverMoves() {
        video("Short")
        val still = titleX("Short")
        hover("Short")
        later(600 + 1000)
        assertEquals(still, titleX("Short"))
        assertEquals(1, holders("Short"), "no tooltip")
    }

    @Test fun aCutFolderNameSlidesToo() {
        show { FolderCard(long, "3 videos", null, emptyList(), {}, Modifier.width(120.dp)) }
        val still = titleX(long)
        hover(long)
        later(600 + 1000)
        assertTrue(titleX(long) < still - 5f, "the name moved left: ${titleX(long)} from $still")
    }

    @Test fun withAnimationsOffACutTitleShowsInFullInATooltip() {
        video(long, animations = false)
        hover(long)
        later(700)
        assertEquals(2, holders(long), "the card and its tooltip both hold the full title")
    }

    @Test fun withAnimationsOffATitleThatFitsHasNoTooltip() {
        video("Short", animations = false)
        hover("Short")
        later(700)
        assertEquals(1, holders("Short"), "only the card holds the title")
    }
}
