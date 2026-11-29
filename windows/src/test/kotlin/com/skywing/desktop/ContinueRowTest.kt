package com.skywing.desktop

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Continue watching on Home and Videos (owner, 2026-11-29): one row of cards with ‹ › at the right of its heading, each
 * moving by the cards in view, and a menu on each card that ends with Remove from Continue watching.
 */
@OptIn(ExperimentalTestApi::class)
class ContinueRowTest {
    @get:Rule val compose = createComposeRule()

    private val removed = mutableListOf<String>()

    private fun item(n: Int): Pair<WindowsMediaEntry, WindowsWatchRecord> {
        val path = File(System.getProperty("java.io.tmpdir"), "Clip $n.mp4").path
        return WindowsMediaEntry(path, "s", "PC", "Videos", 1, 1) to WindowsWatchRecord(path, 300.0, 1000.0, 100L - n)
    }

    /** [count] cards 200 dp wide (12 dp apart) in a row [width] wide: 600 dp shows two whole cards. */
    private fun row(count: Int, width: Dp = 600.dp) {
        val items = (1..count).map(::item)
        compose.setContent {
            Box(Modifier.width(width)) {
                ContinueRow(
                    items, cardWidth = 200.dp, onOpen = { _, _ -> }, menu = { emptyList() },
                    onRemove = { removed += it.title() },
                )
            }
        }
        compose.waitForIdle()
    }

    private fun place(title: String) = compose.onNodeWithText(title, useUnmergedTree = true).fetchSemanticsNode().positionInRoot

    // Icon buttons carry their name as text (accessibleName), as the actor page's arrows do.
    private val earlier get() = compose.onNodeWithText("Earlier in Continue watching")
    private val more get() = compose.onNodeWithText("More in Continue watching")

    @Test fun everyCardIsInOneLine() {
        row(4, width = 1000.dp)
        val places = (1..4).map { place("Clip $it") }
        assertTrue(places.all { abs(it.y - places[0].y) < 1f }, "one line: $places")
        assertTrue(places.zipWithNext().all { (a, b) -> b.x > a.x }, "left to right: $places")
    }

    @Test fun moreMovesTheRowByTheCardsInViewAndEarlierComesOn() {
        row(8)
        earlier.assertIsNotEnabled()
        more.assertIsEnabled()
        val start = place("Clip 1").x

        more.performClick()
        compose.waitForIdle()

        assertTrue(abs(place("Clip 3").x - start) < 1f, "the third card is now first: ${place("Clip 3").x} vs $start")
        earlier.assertIsEnabled()
    }

    @Test fun afterAPartScrollMoreStartsAtTheCardThatWasCutOff() {
        // Review 5: the wheel or the focus can leave the first card part-shown; › must still move by a whole page.
        val items = (1..8).map(::item)
        val state = androidx.compose.foundation.lazy.LazyListState()
        compose.setContent {
            Box(Modifier.width(600.dp)) {
                ContinueRow(items, cardWidth = 200.dp, onOpen = { _, _ -> }, menu = { emptyList() }, onRemove = {}, state = state)
            }
        }
        compose.waitForIdle()
        val start = place("Clip 1").x
        // Half a card: Clip 1 part-shown, Clip 2 and 3 whole, Clip 4 cut off at the right.
        val half = with(compose.density) { 100.dp.toPx() }
        compose.runOnIdle { runBlocking { state.scrollBy(half) } }
        compose.waitForIdle()

        more.performClick()
        compose.waitForIdle()

        assertTrue(abs(place("Clip 4").x - start) < 1f, "the cut-off card comes first: ${place("Clip 4").x} vs $start")
    }

    @Test fun aCardThatEndsAFewPixelsPastTheEdgeCountsAsShown() {
        // The layout pictures: Home's fourth card ended at the row's edge, rounding put it 1-3 px past, and › moved by
        // three cards. Three cards (3 × 200 + 2 × 12 = 624 dp) in a row 3 px narrower must still be a page of three.
        val width = with(compose.density) { (624.dp.toPx() - 3f).toDp() }
        row(8, width = width)
        val start = place("Clip 1").x

        more.performClick()
        compose.waitForIdle()

        assertTrue(abs(place("Clip 4").x - start) < 1f, "the fourth card is now first: ${place("Clip 4").x} vs $start")
    }

    @Test fun earlierGoesBack() {
        row(8)
        val start = place("Clip 1").x
        more.performClick()
        compose.waitForIdle()

        earlier.performClick()
        compose.waitForIdle()

        assertTrue(abs(place("Clip 1").x - start) < 1f)
        earlier.assertIsNotEnabled()
    }

    @Test fun atTheEndMoreIsOff() {
        row(5)
        repeat(5) {
            if (more.fetchSemanticsNode().config.contains(androidx.compose.ui.semantics.SemanticsProperties.Disabled)) return@repeat
            more.performClick()
            compose.waitForIdle()
        }
        more.assertIsNotEnabled()
        compose.onNodeWithText("Clip 5", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun noArrowsWhenEveryCardFits() {
        row(2, width = 1000.dp)
        more.assertDoesNotExist()
        earlier.assertDoesNotExist()
    }

    @Test fun aCardsMenuEndsWithRemoveFromContinueWatching() {
        row(3, width = 1000.dp)
        compose.onNodeWithText("Clip 2").performMouseInput { rightClick(center) }
        compose.waitForIdle()

        compose.onNodeWithText("Remove from Continue watching").performClick()
        compose.waitForIdle()

        assertEquals(listOf("Clip 2"), removed)
    }

    private val folder = Files.createTempDirectory("skywing-continue-row")

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    /** Home with two videos on this PC, the first half watched; Remove reports into [hidden]. */
    private fun home(hidden: MutableList<File>) {
        val half = folder.resolve("Half Watched.mkv").toFile()
        val other = folder.resolve("Other Video.mkv").toFile()
        val store = WindowsMediaIndex(folder.resolve("media-index.bin")).apply {
            replaceSource("PC", "PC", "This PC", listOf(half, other).map { FoundVideo(it, 1, 2) })
        }
        val library = LibraryModel(store).also { runBlocking { it.reload() } }
        val organizer = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))
        val history = mapOf(half.path.lowercase() to WindowsWatchRecord(half.path, 60.0, 600.0, updated = 1))
        compose.setContent {
            HomeScreen(
                library, HubState(), history, { _, _ -> }, { _, _ -> }, {}, {},
                organizer = organizer, onHideFromContinue = { hidden += it },
            )
        }
        compose.waitForIdle()
    }

    @Test fun homeCardsHaveTheVideoMenuAndContinueWatchingsRemove() {
        val hidden = mutableListOf<File>()
        home(hidden)

        // The Continue watching card is the one that says how long is left.
        compose.onNodeWithText("9:00 left").performMouseInput { rightClick(center) }
        compose.waitForIdle()
        compose.onNodeWithText("Play from start").assertIsDisplayed()
        compose.onNodeWithText("Remove from Continue watching").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Half Watched.mkv"), hidden.map { it.name })

        // A Recently added card has the same video menu (and no Remove).
        compose.onNodeWithText("Other Video").performMouseInput { rightClick(center) }
        compose.waitForIdle()
        compose.onNodeWithText("Play from start").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Remove from Continue watching").fetchSemanticsNodes().size)
    }

    @Test fun removedVideosAreLeftOutNewestFirst() {
        val (a, ra) = item(1)
        val (b, rb) = item(2)
        val (c, rc) = item(3)
        val history = listOf(ra.copy(updated = 30), rb.copy(updated = 20, hidden = true), rc.copy(updated = 10))
            .associateBy { it.path.lowercase() }
        val byPath = listOf(a, b, c).associateBy { it.path.lowercase() }

        assertEquals(listOf(a, c), continueItems(history, byPath).map { it.first })
        assertEquals(listOf(c), continueItems(history, byPath) { it == c }.map { it.first })
    }
}
