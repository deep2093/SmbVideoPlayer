package com.skywing.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.LocalFingerPress
import java.io.File
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Finger scroll (small batch, owner 2026-12-01: "I can't scroll any page with touch"). Windows gives SkyWing a finger as
 * mouse input, and Compose never scrolls on a mouse drag, so these drags are mouse input with [LocalFingerPress] saying
 * "finger", as on the handheld.
 */
@OptIn(ExperimentalTestApi::class)
class FingerScrollTest {
    @get:Rule val compose = createComposeRule()

    private val clicks = mutableListOf<Int>()

    private fun list(finger: Boolean, item: Dp = 50.dp): LazyListState {
        val state = LazyListState()
        compose.setContent {
            CompositionLocalProvider(LocalFingerPress provides { finger }) {
                LazyColumn(Modifier.size(200.dp, 300.dp).testTag("list").fingerScroll(state), state = state) {
                    items(100) { i -> Box(Modifier.fillMaxWidth().height(item).clickable { clicks += i }) }
                }
            }
        }
        compose.waitForIdle()
        return state
    }

    /** A slow drag of [steps] × [step] px from the middle: 50 ms between moves, then a still moment, so nothing glides. */
    private fun MouseInjectionScope.slowDrag(step: Offset, steps: Int = 10) {
        moveTo(center)
        press()
        repeat(steps) {
            advanceEventTime(50)
            moveBy(step)
        }
        advanceEventTime(300)
        moveBy(Offset.Zero)
        release()
    }

    private fun scrolled(state: LazyListState): Int = with(compose.density) { state.firstVisibleItemIndex * 50.dp.roundToPx() } + state.firstVisibleItemScrollOffset

    @Test fun aFingerDragScrollsTheList() {
        val state = list(finger = true)
        compose.onNodeWithTag("list").performMouseInput { slowDrag(Offset(0f, -20f)) }
        compose.waitForIdle()
        assertTrue(scrolled(state) > 100, "scrolled ${scrolled(state)} px")
    }

    @Test fun aMouseDragDoesNotScroll() {
        val state = list(finger = false)
        compose.onNodeWithTag("list").performMouseInput { slowDrag(Offset(0f, -20f)) }
        compose.waitForIdle()
        assertEquals(0, scrolled(state))
    }

    @Test fun aFingerDragDoesNotOpenTheCardUnderIt() {
        // One tall card under the finger the whole way, so only the drag itself can stop the click.
        list(finger = true, item = 280.dp)
        compose.onNodeWithTag("list").performMouseInput { slowDrag(Offset(0f, -8f), steps = 5) }
        compose.waitForIdle()
        assertEquals(emptyList(), clicks)
    }

    @Test fun aFingerTapStillOpensTheCard() {
        list(finger = true)
        compose.onNodeWithTag("list").performMouseInput { click(center) }
        compose.waitForIdle()
        assertEquals(1, clicks.size)
    }

    @Test fun aFlickKeepsGliding() {
        val state = list(finger = true)
        compose.onNodeWithTag("list").performMouseInput {
            moveTo(center)
            press()
            repeat(5) {
                advanceEventTime(10)
                moveBy(Offset(0f, -30f))
            }
            release()
        }
        compose.waitForIdle()
        // The finger moved 150 px; the list glides on well past that.
        assertTrue(scrolled(state) > 300, "scrolled ${scrolled(state)} px")
    }

    @Test fun aSidewaysRowTakesASidewaysDragAndThePageStays() {
        val page = LazyListState()
        val row = LazyListState()
        compose.setContent {
            CompositionLocalProvider(LocalFingerPress provides { true }) {
                LazyColumn(Modifier.size(300.dp, 300.dp).fingerScroll(page), state = page) {
                    item {
                        LazyRow(Modifier.fillMaxWidth().height(100.dp).testTag("row").fingerScroll(row, Orientation.Horizontal), state = row) {
                            items(50) { Box(Modifier.width(80.dp).height(100.dp)) }
                        }
                    }
                    items(50) { Box(Modifier.fillMaxWidth().height(50.dp)) }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("row").performMouseInput { slowDrag(Offset(-20f, 2f)) }
        compose.waitForIdle()
        assertTrue(row.firstVisibleItemIndex > 0 || row.firstVisibleItemScrollOffset > 0, "the row didn't move")
        assertEquals(0, page.firstVisibleItemIndex)
        assertEquals(0, page.firstVisibleItemScrollOffset)
    }

    @Test fun aFingerOnAGridDrawsNoSelectionBox() {
        val grid = LazyGridState()
        var boxes = 0
        compose.setContent {
            CompositionLocalProvider(LocalFingerPress provides { true }) {
                LazyVerticalGrid(
                    GridCells.Fixed(2),
                    Modifier.size(300.dp, 400.dp).testTag("grid").boxSelect(grid) { _, _, _ -> boxes++ }.fingerScroll(grid),
                    state = grid,
                ) {
                    items(2) { Box(Modifier.height(50.dp)) }
                }
            }
        }
        compose.waitForIdle()
        // Below the two cards: an empty spot, where a mouse drag draws the box.
        compose.onNodeWithTag("grid").performMouseInput {
            moveTo(Offset(150f, 300f))
            press()
            repeat(5) {
                advanceEventTime(50)
                moveBy(Offset(-20f, -20f))
            }
            release()
        }
        compose.waitForIdle()
        assertEquals(0, boxes)
    }

    // Every scrolling list, grid, row and page in SkyWing takes a finger: read from the source, so a new one can't miss it.
    @Test fun everyScrollingAreaTakesAFinger() {
        val area = Regex("""\b(LazyColumn|LazyRow|LazyVerticalGrid|LazyHorizontalGrid|LazyVerticalStaggeredGrid)\(|\.(verticalScroll|horizontalScroll)\(""")
        val finger = Regex("""\.fingerScroll\(""")
        val missing = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" && it.name != "FingerScroll.kt" }.mapNotNull { file ->
            val text = file.readText()
            val areas = area.findAll(text).count()
            val fingers = finger.findAll(text).count()
            if (areas != fingers) "${file.name}: $areas scrolling areas, $fingers fingerScroll" else null
        }.toList()
        assertTrue(missing.isEmpty(), missing.joinToString("\n"))
    }
}
