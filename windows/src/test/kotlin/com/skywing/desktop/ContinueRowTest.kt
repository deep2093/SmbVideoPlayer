package com.skywing.desktop

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalLiveInput
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Continue watching on Home and Videos (owner, 2026-11-29): one row of cards with ‹ › at the right of its heading, each
 * moving by the cards in view, and a menu on each card that ends with Remove from Continue watching. Several cards can
 * be selected and removed at once, with Undo on the page (owner, 2026-11-30, canvas board 5).
 */
@OptIn(ExperimentalTestApi::class)
class ContinueRowTest {
    @get:Rule val compose = createComposeRule()

    /** Each Remove: the titles it took out, in the row's order. */
    private val removed = mutableListOf<List<String>>()
    private val opened = mutableListOf<String>()

    private fun item(n: Int): Pair<WindowsMediaEntry, WindowsWatchRecord> {
        val path = File(System.getProperty("java.io.tmpdir"), "Clip $n.mp4").path
        return WindowsMediaEntry(path, "s", "PC", "Videos", 1, 1) to WindowsWatchRecord(path, 300.0, 1000.0, 100L - n)
    }

    /** [count] cards 200 dp wide (12 dp apart) in a row [width] wide: 600 dp shows two whole cards. */
    private fun row(
        count: Int,
        width: Dp = 600.dp,
        menu: (WindowsMediaEntry) -> List<MenuAction> = { emptyList() },
        input: InputMode = InputMode.Mouse,
    ) {
        val items = (1..count).map(::item)
        compose.setContent {
            CompositionLocalProvider(LocalLiveInput provides { input }) {
                Box(Modifier.width(width)) {
                    ContinueRow(
                        items, cardWidth = 200.dp, onOpen = { entry, _ -> opened += entry.title() }, menu = menu,
                        onRemove = { chosen -> removed.add(chosen.map { it.title() }) },
                    )
                }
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

        assertEquals(listOf(listOf("Clip 2")), removed)
    }

    // Select several and remove them at once (owner, 2026-11-30, canvas board 5).

    private fun modifiedClick(title: String, key: Key) {
        val card = compose.onNodeWithText(title)
        card.performKeyInput { keyDown(key) }
        card.performMouseInput { click(center) }
        card.performKeyInput { keyUp(key) }
        compose.waitForIdle()
    }

    private fun ctrlClick(title: String) = modifiedClick(title, Key.CtrlLeft)
    private fun shiftClick(title: String) = modifiedClick(title, Key.ShiftLeft)

    /** The card's tick for screen readers: null while nothing is being selected. */
    private fun ticked(title: String) = compose.onNodeWithText(title).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected)

    // Hold to select (owner, 2026-11-30, after the OneXPlayer test): a hold picks the card and starts selecting; the
    // menu (a right click, or the controller's trigger) no longer has Select.

    @Test fun holdingACardWithAFingerStartsSelectingWithIt() {
        row(4, width = 1000.dp)
        compose.onNodeWithText("Clip 3").performTouchInput { longClick(center) }
        compose.waitForIdle()

        compose.onNodeWithText("1 selected").assertIsDisplayed()
        assertEquals(true, ticked("Clip 3"))
        assertEquals(0, compose.onAllNodes(hasAnyAncestor(isPopup())).fetchSemanticsNodes().size, "no menu opened")
    }

    @Test fun holdingACardWithTheMouseStartsSelectingToo() {
        row(4, width = 1000.dp)
        compose.onNodeWithText("Clip 2").performMouseInput { longClick(center) }
        compose.waitForIdle()

        compose.onNodeWithText("1 selected").assertIsDisplayed()
        assertEquals(true, ticked("Clip 2"))
    }

    @Test fun ctrlSpaceOnAFocusedCardPicksIt() {
        row(4, width = 1000.dp)
        val card = compose.onNodeWithText("Clip 2")
        card.requestFocus()
        card.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Spacebar) } }
        compose.waitForIdle()

        compose.onNodeWithText("1 selected").assertIsDisplayed()
        assertEquals(true, ticked("Clip 2"))
        assertEquals(emptyList(), opened)
    }

    @Test fun ctrlClickSelectsACardWithoutOpeningIt() {
        row(4, width = 1000.dp)
        ctrlClick("Clip 2")

        assertEquals(emptyList(), opened)
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNodeWithText("in Continue watching").assertIsDisplayed()
        assertEquals(true, ticked("Clip 2"))
        assertEquals(false, ticked("Clip 1"))
    }

    @Test fun shiftClickSelectsTheCardsBetween() {
        row(5, width = 1200.dp)
        ctrlClick("Clip 1")
        shiftClick("Clip 4")

        compose.onNodeWithText("4 selected").assertIsDisplayed()
        assertEquals(listOf(true, true, true, true, false), (1..5).map { ticked("Clip $it") })
    }

    @Test fun aClickWhileSelectingTicksTheCardInsteadOfOpeningIt() {
        row(4, width = 1000.dp)
        ctrlClick("Clip 1")
        compose.onNodeWithText("Clip 3").performClick()
        compose.waitForIdle()

        assertEquals(emptyList(), opened)
        compose.onNodeWithText("2 selected").assertIsDisplayed()
    }

    @Test fun selectAllTakesEveryVideoInTheRowAlsoThosePastTheArrows() {
        row(8, width = 1000.dp)
        ctrlClick("Clip 1")
        compose.onNodeWithText("Select all (8)").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("8 selected").assertIsDisplayed()
    }

    // With Remove a small icon (2026-11-30), a 560 dp row has room for Select all on the bar.
    @Test fun a560DpRowShowsSelectAllAndRemoveOnTheBar() {
        row(8, width = 560.dp)
        ctrlClick("Clip 1")

        compose.onNodeWithText("Select all (8)").assertIsDisplayed()
        compose.onNodeWithText("Remove from Continue watching").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText(MORE_ACTIONS).fetchSemanticsNodes().size)
    }

    // Select all is an icon now (small batch polish, owner: "Icons only"), so a 360 dp row has room for both.
    @Test fun a360DpRowShowsBothIcons() {
        row(8, width = 360.dp)
        ctrlClick("Clip 1")

        compose.onNodeWithText("Select all (8)").assertIsDisplayed()
        compose.onNodeWithText("Remove from Continue watching").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText(MORE_ACTIONS).fetchSemanticsNodes().size)
    }

    @Test fun aNarrowRowKeepsRemoveAndPutsSelectAllInTheMenu() {
        row(8, width = 250.dp)
        ctrlClick("Clip 1")

        compose.onNodeWithText("Remove from Continue watching").assertIsDisplayed()
        compose.onNodeWithText(MORE_ACTIONS).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Select all (8)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("8 selected").assertIsDisplayed()
    }

    // The owner's picture review (2026-11-30): the wide "Remove from Continue watching" button was too big. It is a
    // small icon button now (its name in the tooltip and for screen readers); the right-click menu stays as it was.
    @Test fun removeOnTheBarIsASmallIconButton() {
        row(8, width = 1000.dp)
        ctrlClick("Clip 1")

        val remove = compose.onNode(hasText("Remove from Continue watching") and !hasAnyAncestor(isPopup()))
        remove.assertIsDisplayed()
        val bounds = remove.getBoundsInRoot()
        assertTrue(bounds.right - bounds.left <= 48.dp, "the remove button is icon-sized: ${bounds.right - bounds.left}")
    }

    @Test fun removeGivesTheChosenVideosInTheRowsOrderAndEndsSelecting() {
        row(4, width = 1000.dp)
        ctrlClick("Clip 3")
        ctrlClick("Clip 1")
        compose.onNodeWithText("Remove from Continue watching").performClick()
        compose.waitForIdle()

        assertEquals(listOf(listOf("Clip 1", "Clip 3")), removed)
        compose.onNodeWithText(CONTINUE_TITLE).assertIsDisplayed()
        assertEquals(null, ticked("Clip 2"), "no card shows a tick once selecting ends")
    }

    @Test fun stopSelectingEndsItWithoutRemovingAnything() {
        row(4, width = 1000.dp)
        ctrlClick("Clip 2")
        compose.onNodeWithText("Stop selecting").performClick()
        compose.waitForIdle()

        compose.onNodeWithText(CONTINUE_TITLE).assertIsDisplayed()
        assertEquals(emptyList(), removed)
        assertEquals(null, ticked("Clip 2"))
    }

    @Test fun aRightClickWindowsMadeFromAFingerHoldSelects() {
        row(4, width = 1000.dp, input = InputMode.Touch)
        compose.onNodeWithText("Clip 3").performMouseInput { rightClick(center) }
        compose.waitForIdle()

        compose.onNodeWithText("1 selected").assertIsDisplayed()
        assertEquals(true, ticked("Clip 3"))
        assertEquals(0, compose.onAllNodes(hasAnyAncestor(isPopup())).fetchSemanticsNodes().size, "no menu opened")
    }

    /** A row whose videos the test changes, as Remove and Undo do. */
    private fun liveRow(all: List<Pair<WindowsMediaEntry, WindowsWatchRecord>>, width: Dp = 600.dp): (List<Pair<WindowsMediaEntry, WindowsWatchRecord>>) -> Unit {
        var items by mutableStateOf(all)
        compose.setContent {
            Box(Modifier.width(width)) {
                ContinueRow(
                    items, cardWidth = 200.dp, onOpen = { entry, _ -> opened += entry.title() },
                    menu = { emptyList() },
                    onRemove = { chosen -> items = items.filterNot { it.first in chosen } },
                )
            }
        }
        compose.waitForIdle()
        return { items = it; compose.waitForIdle() }
    }

    @Test fun aVideoPutBackInFrontComesBackInView() {
        // Undo puts the first card back; the row kept its place on the card that was first after the Remove.
        val all = (1..6).map(::item)
        val set = liveRow(all)
        set(all.drop(1))
        set(all)

        compose.onNodeWithText("Clip 1").assertIsDisplayed()
        earlier.assertIsNotEnabled()
    }

    @Test fun aVideoPutBackBeforeTheFirstInViewComesBackInView() {
        val all = (1..8).map(::item)
        val set = liveRow(all)
        more.performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Clip 3").assertIsDisplayed()

        set(all - all[2])
        set(all)

        compose.onNodeWithText("Clip 3").assertIsDisplayed()
    }

    @Test fun aCtrlRightClickLeavesNoCtrlForTheNextEnter() {
        liveRow((1..4).map(::item), width = 1000.dp)
        val card = compose.onNodeWithText("Clip 2")
        card.performKeyInput { keyDown(Key.CtrlLeft) }
        card.performMouseInput { rightClick(center) }
        card.performKeyInput { keyUp(Key.CtrlLeft) }
        compose.waitForIdle()
        // The menu goes; then Enter on the card opens it, as with no Ctrl.
        compose.onNode(hasText("Remove from Continue watching") and hasAnyAncestor(isPopup())).performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        card.requestFocus()
        card.performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()

        assertEquals(listOf("Clip 2"), opened)
        assertEquals(null, ticked("Clip 2"))
    }

    @Test fun removingTheOnlyPickedCardFromItsMenuEndsSelecting() {
        liveRow((1..4).map(::item), width = 1000.dp)
        compose.onNodeWithText("Clip 3").performTouchInput { longClick(center) }
        compose.waitForIdle()
        compose.onNodeWithText("1 selected").assertIsDisplayed()

        // While selecting a right click ticks; the menu key (here Shift+F10) still opens the card's menu.
        val card = compose.onNodeWithText("Clip 3")
        card.requestFocus()
        card.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        compose.waitForIdle()
        compose.onNode(hasText("Remove from Continue watching") and hasAnyAncestor(isPopup())).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("0 selected").assertDoesNotExist()
        compose.onNodeWithText(CONTINUE_TITLE).assertIsDisplayed()
    }

    @Test fun theRemovedNoticeCountsTheVideos() {
        assertEquals("3 videos removed from Continue watching. They keep where they stopped.", continueRemovedText(3))
        assertEquals("1 video removed from Continue watching. It keeps where it stopped.", continueRemovedText(1))
    }

    private val folder = Files.createTempDirectory("skywing-continue-row")

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    /**
     * Home with two videos on this PC, the first half watched; Remove reports into [hidden] and takes the card out of
     * the history, as Main's does, and Undo reports into [back].
     */
    private fun home(hidden: MutableList<File>, back: MutableList<File> = mutableListOf(), hub: HubState = HubState()) {
        val half = folder.resolve("Half Watched.mkv").toFile()
        val other = folder.resolve("Other Video.mkv").toFile()
        val store = WindowsMediaIndex(folder.resolve("media-index.bin")).apply {
            replaceSource("PC", "PC", "This PC", listOf(half, other).map { FoundVideo(it, 1, 2) })
        }
        val library = LibraryModel(store).also { runBlocking { it.reload() } }
        val organizer = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))
        var history by mutableStateOf(mapOf(half.path.lowercase() to WindowsWatchRecord(half.path, 60.0, 600.0, updated = 1)))
        compose.setContent {
            HomeScreen(
                library, hub, history, { _, _ -> }, { _, _ -> }, {}, {},
                organizer = organizer,
                onHideFromContinue = { files ->
                    hidden += files
                    history = history.mapValues { (_, r) -> if (files.any { it.path.equals(r.path, ignoreCase = true) }) r.copy(hidden = true) else r }
                },
                onShowInContinue = { back += it },
            )
        }
        compose.waitForIdle()
    }

    // The canvas plan's review point 4: the last card leaving takes the row with it, and Undo is still there.
    @Test fun theNoticeStaysWhenTheLastCardLeavesTheRow() {
        val back = mutableListOf<File>()
        home(mutableListOf(), back)

        compose.onNodeWithText("9:00 left").performMouseInput { rightClick(center) }
        compose.waitForIdle()
        compose.onNodeWithText("Remove from Continue watching").performClick()
        compose.waitForIdle()

        compose.onNodeWithText(CONTINUE_TITLE).assertDoesNotExist()
        compose.onNodeWithText(continueRemovedText(1)).assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Half Watched.mkv"), back.map { it.name })
    }

    @Test fun theLastPickedCardLeavingTheRowEndsTheSelection() {
        // Otherwise the next Esc would go on ending a selection nobody can see.
        val hub = HubState()
        home(mutableListOf(), hub = hub)
        compose.onNodeWithText("9:00 left").performTouchInput { longClick(center) }
        compose.waitForIdle()
        assertTrue(hub.continuePicks.active)

        val card = compose.onNodeWithText("9:00 left")
        card.requestFocus()
        card.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        compose.waitForIdle()
        compose.onNode(hasText("Remove from Continue watching") and hasAnyAncestor(isPopup())).performClick()
        compose.waitForIdle()

        compose.onNodeWithText(CONTINUE_TITLE).assertDoesNotExist()
        assertFalse(hub.continuePicks.active)
    }

    @Test fun removingOnHomeSaysSoAndUndoPutsItBack() {
        val hidden = mutableListOf<File>()
        val back = mutableListOf<File>()
        home(hidden, back)

        compose.onNodeWithText("9:00 left").performMouseInput { rightClick(center) }
        compose.waitForIdle()
        compose.onNodeWithText("Remove from Continue watching").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(continueRemovedText(1)).assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()

        assertEquals(listOf("Half Watched.mkv"), back.map { it.name })
    }

    @Test fun holdingAHomeContinueCardStartsTheRowsSelection() {
        home(mutableListOf())

        compose.onNodeWithText("9:00 left").performTouchInput { longClick(center) }
        compose.waitForIdle()

        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onNodeWithText("in Continue watching").assertIsDisplayed()
    }

    @Test fun selectingInContinueWatchingOnVideosLeavesTheGridAlone() {
        val half = folder.resolve("Video 1.mkv").toFile()
        val other = folder.resolve("Video 2.mkv").toFile()
        val store = WindowsMediaIndex(folder.resolve("media-index.bin")).apply {
            replaceSource("PC", "PC", "This PC", listOf(half, other).map { FoundVideo(it, 1, 2) })
        }
        val library = LibraryModel(store).also { runBlocking { it.reload() } }
        val organizer = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))
        val history = mapOf(half.path.lowercase() to WindowsWatchRecord(half.path, 60.0, 600.0, updated = 1))
        val grid = SelectionState()
        compose.setContent {
            VideosScreen(library, organizer, HubState(), grid, history, { _, _ -> }, { }, { _, _ -> }, {}, onAddFolder = {})
        }
        compose.waitForIdle()

        // The Continue watching card is the one that says how far it got.
        compose.onNodeWithText("1:00 of 10:00").performTouchInput { longClick(center) }
        compose.waitForIdle()

        compose.onNodeWithText("in Continue watching").assertIsDisplayed()
        assertFalse(grid.active, "the grid below is not selecting")
    }

    @Test fun homeCardsHaveTheVideoMenuAndContinueWatchingsRemove() {
        val hidden = mutableListOf<File>()
        home(hidden)

        // The Continue watching card is the one that says how long is left.
        compose.onNodeWithText("9:00 left").performMouseInput { rightClick(center) }
        compose.waitForIdle()
        compose.onNodeWithText("Play from start").assertIsDisplayed()
        assertEquals(0, compose.onAllNodes(hasText("Select") and hasAnyAncestor(isPopup())).fetchSemanticsNodes().size, "no Select in the menu")
        compose.onNodeWithText("Remove from Continue watching").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Half Watched.mkv"), hidden.map { it.name })

        // A Recently added card has the same video menu (and no Remove).
        compose.onNodeWithText("Other Video").performMouseInput { rightClick(center) }
        compose.waitForIdle()
        compose.onNodeWithText("Play from start").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Remove from Continue watching").fetchSemanticsNodes().size)
    }

    /** The Videos page with two videos on this PC, the first half watched; returns the grid's selection. */
    private fun videosPage(): SelectionState {
        val half = folder.resolve("Video 1.mkv").toFile()
        val other = folder.resolve("Video 2.mkv").toFile()
        val store = WindowsMediaIndex(folder.resolve("media-index.bin")).apply {
            replaceSource("PC", "PC", "This PC", listOf(half, other).map { FoundVideo(it, 1, 2) })
        }
        val library = LibraryModel(store).also { runBlocking { it.reload() } }
        val organizer = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))
        val history = mapOf(half.path.lowercase() to WindowsWatchRecord(half.path, 60.0, 600.0, updated = 1))
        val grid = SelectionState()
        compose.setContent {
            VideosScreen(library, organizer, HubState(), grid, history, { _, _ -> }, { }, { _, _ -> }, {}, onAddFolder = {})
        }
        compose.waitForIdle()
        return grid
    }

    @Test fun theVideosBarHasNoSelect() {
        videosPage()
        assertEquals(0, compose.onAllNodesWithText("Select").fetchSemanticsNodes().size)
    }

    @Test fun holdingAVideoInTheVideosGridSelectsIt() {
        val grid = videosPage()
        // Video 2 is only in the grid: it was never started, so it is not in Continue watching.
        compose.onAllNodesWithText("Video 2")[0].performTouchInput { longClick(center) }
        compose.waitForIdle()

        assertTrue(grid.active, "the grid is selecting")
        assertEquals(1, grid.paths.size)
        assertEquals(0, compose.onAllNodes(hasAnyAncestor(isPopup())).fetchSemanticsNodes().size, "no menu opened")
    }

    @Test fun ctrlSpaceOnAVideoInTheVideosGridPicksIt() {
        val grid = videosPage()
        val card = compose.onAllNodesWithText("Video 2")[0]
        card.requestFocus()
        card.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Spacebar) } }
        compose.waitForIdle()

        assertTrue(grid.active, "the grid is selecting")
        assertEquals(1, grid.paths.size)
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
