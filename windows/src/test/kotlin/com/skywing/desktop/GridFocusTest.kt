package com.skywing.desktop

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.followFocusVisibility
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Where the clips of these tests are: a folder that isn't there, so a card's picture fails at once. (A network path made
 * each card wait up to 45 s for an address nobody answers, and kept the picture maker busy for the tests after these.)
 */
private val NO_FOLDER = File(System.getProperty("java.io.tmpdir"), "skywing-grid-test-no-folder")

/**
 * Spec 5.4, 5.5 and 5.10: focus comes back to the card the person left (scrolling only when it is out of view), typing a
 * name jumps to it, the arrows move between cards, the grid is one Tab stop, and the photo moves only between the grid
 * and an actor page.
 */
@OptIn(ExperimentalTestApi::class)
class GridFocusTest {
    @get:Rule val compose = createComposeRule()

    private val folder = Files.createTempDirectory("skywing-gridfocus")

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    /* ---------- The pure rules ---------- */

    @Test fun noScrollWhenVisible() {
        assertFalse(scrollNeeded(5, listOf(3, 4, 5, 6)))
    }

    @Test fun scrollWhenOffScreen() {
        assertTrue(scrollNeeded(9, listOf(3, 4, 5, 6)))
        assertTrue(scrollNeeded(0, emptyList()))
    }

    @Test fun typeToJumpFindsPrefix() {
        assertEquals(1, typeToJump(listOf("Alpha", "Bravo", "Charlie", "Brick"), "br"))
    }

    @Test fun typeToJumpIgnoresCase() {
        assertEquals(1, typeToJump(listOf("alpha", "BRAVO"), "bRa"))
    }

    @Test fun typeToJumpNoMatchIsNull() {
        assertNull(typeToJump(listOf("Alpha", "Bravo"), "z"))
        assertNull(typeToJump(listOf("Alpha"), ""))
    }

    @Test fun typedTextGrowsWithinASecondAndStartsAgainAfterIt() {
        assertEquals("ch", typedText("c", 1_000, 'h', 1_900))
        assertEquals("h", typedText("c", 1_000, 'h', 2_100))
    }

    @Test fun escAndAltLeftGoBack() {
        assertTrue(isBackShortcut(Key.Escape, alt = false, ctrl = false, shift = false))
        assertTrue(isBackShortcut(Key.DirectionLeft, alt = true, ctrl = false, shift = false))
        assertFalse(isBackShortcut(Key.DirectionLeft, alt = false, ctrl = false, shift = false))
        assertFalse(isBackShortcut(Key.Escape, alt = false, ctrl = true, shift = false))
    }

    @Test fun focusKeysMatchTileKeys() {
        val f = folders()
        val entry = WindowsMediaEntry("\\\\192.0.2.10\\videos\\A.mkv", "SMB:videos", "SMB", "Videos", 1, 2)
        assertEquals(f.videoTiles(listOf(entry), "set:1").single().key, videoFocusKey(File("\\\\192.0.2.10\\videos\\A.mkv")))
        assertEquals(actorTile(f, "x").key, actorFocusKey("x"))
    }

    @Test fun anActorCardsPhotoMovesUnderTheKeyOfItsPageHeader() {
        assertEquals(actorPhotoKey(actorKey("set:1", "x")), actorTile(folders(), "x").photoKey)
    }

    @Test fun backFromAnActorPageFocusesItsCard() {
        val hub = HubState()
        hub.tab = 1
        hub.setId = "set"
        hub.setGroup = "performer"
        assertTrue(hub.navigateBack(OrganizerData()))
        assertEquals(actorFocusKey("performer"), hub.focusTile)

        val own = HubState()
        own.ownId = "custom"
        own.ownGroup = "group"
        assertTrue(own.navigateBack(OrganizerData(own = listOf(OwnFolder("custom", "Custom")))))
        assertEquals(actorFocusKey("group"), own.focusTile)
    }

    /* ---------- The grid ---------- */

    @Test fun theFocusKeysCardTakesFocusWithoutAScroll() {
        val state = LazyGridState()
        var cleared = 0
        grid(numbered(300), state, focusKey = "dir:2") { cleared++ }
        compose.waitForIdle()
        compose.onNodeWithText("Folder 002").assertIsFocused()
        assertEquals(0, state.firstVisibleItemIndex)
        assertEquals(0, state.firstVisibleItemScrollOffset)
        assertEquals(1, cleared)
    }

    @Test fun aCardOutOfViewIsScrolledToAndFocused() {
        val state = LazyGridState()
        var cleared = 0
        grid(numbered(300), state, focusKey = "dir:250") { cleared++ }
        compose.waitForIdle()
        compose.onNodeWithText("Folder 250").assertIsFocused()
        assertTrue(state.layoutInfo.visibleItemsInfo.any { it.index == 250 })
        assertEquals(1, cleared)
    }

    /** The title of the card that has focus (its first text), or null when nothing has. */
    private fun focusedText(): String? =
        compose.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text

    @Test fun aKeyWithNoCardIsClearedAndFocusGoesToACardInViewWithoutAScroll() {
        // A merged or gone actor, or a video whose card is not on this page: focus is never left nowhere.
        var key by mutableStateOf<String?>(null)
        var cleared = 0
        val state = LazyGridState(firstVisibleItemIndex = 40, firstVisibleItemScrollOffset = 25)
        compose.setContent {
            Page { TileGrid(numbered(300), state, organizer(), "own:1", emptyMap(), { _, _ -> }, focusKey = key, onFocused = { cleared++ }) }
        }
        compose.waitForIdle()
        val before = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
        key = "group:gone"
        compose.waitForIdle()
        assertTrue(focusedText().orEmpty().startsWith("Folder"), "focus: ${focusedText()}")
        assertEquals(before, state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset)
        assertEquals(1, cleared)
    }

    @Test fun arrowsMoveBetweenCards() {
        val state = LazyGridState()
        grid(numbered(60), state)
        compose.onNodeWithText("Folder 000").requestFocus()
        focused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Folder 001").assertIsFocused()
        focused().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithText("Folder 000").assertIsFocused()
        val columns = state.layoutInfo.maxSpan
        focused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Folder %03d".format(columns)).assertIsFocused()
    }

    @Test fun typingANameJumpsToItsCard() {
        val tiles = listOf("Alpha", "Bravo", "Cara", "Chess", "Delta").mapIndexed { i, title -> folderTile(i, title) } + numbered(40, from = 5)
        grid(tiles, LazyGridState())
        compose.onNodeWithText("Alpha").requestFocus()
        focused().performKeyInput { pressKey(Key.C) }
        compose.onNodeWithText("Cara").assertIsFocused()
        focused().performKeyInput { pressKey(Key.H) }
        compose.onNodeWithText("Chess").assertIsFocused()
    }

    @Test fun theGridIsOneTabStop() {
        val tiles = numbered(60)
        compose.setContent {
            Page {
                Column(Modifier.fillMaxSize()) {
                    SkyButton("Before", {})
                    Box(Modifier.weight(1f)) { TileGrid(tiles, remember { LazyGridState() }, organizer(), "own:1", emptyMap(), { _, _ -> }) }
                    SkyButton("After", {})
                }
            }
        }
        compose.onNodeWithText("Folder 000").requestFocus()
        focused().performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithText("After").assertIsFocused()

        compose.onNodeWithText("Folder 003").requestFocus()
        focused().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        compose.onNodeWithText("Before").assertIsFocused()

        focused().performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithText("Folder 000").assertIsFocused()
    }

    private fun videos(count: Int) = (0 until count).map { clip("Video %02d".format(it), 1_000L + it) }

    /** [content] between two buttons, so Tab has somewhere to go on either side. */
    private fun betweenButtons(content: @Composable () -> Unit) {
        compose.setContent {
            Page {
                Column(Modifier.size(900.dp, 700.dp)) {
                    SkyButton("Before", {})
                    Box(Modifier.weight(1f)) { content() }
                    SkyButton("After", {})
                }
            }
        }
    }

    @Test fun theVideosGridIsOneTabStop() {
        val entries = videos(6)
        val organizer = organizer()
        betweenButtons { VideoGridView(entries, remember { LazyGridState() }, organizer, SelectionState(), emptyMap(), { _, _ -> }) }
        compose.onNodeWithText("Before").requestFocus()
        focused().performKeyInput { pressKey(Key.Tab) }
        assertEquals("Video 00", focusedText(), "Tab goes into the grid on a card")
        focused().performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals("Video 01", focusedText(), "the arrows move between cards")
        focused().performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithText("After").assertIsFocused()
    }

    @Test fun theHomeGridIsOneTabStop() {
        val model = LibraryModel(WindowsMediaIndex(folder.resolve("media-index.bin"))).apply { all = videos(6) }
        betweenButtons { HomeScreen(model, HubState(), emptyMap(), { _, _ -> }, { _, _ -> }, {}, {}) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Video 05").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Video 05").requestFocus()
        focused().performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithText("After").assertIsFocused()
    }

    private fun pressCtrlF() = focused().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.F) } }

    /** A Ctrl+F nothing used (no control of the page had the focus) goes to the search of the page on screen. */
    @Test fun aCtrlFNothingUsedGoesToTheSearchOfThePageOnScreen() {
        val model = LibraryModel(WindowsMediaIndex(folder.resolve("media-index.bin"))).apply { all = videos(4) }
        val organizer = organizer()
        val targets = SearchTargets()
        compose.setContent {
            Page {
                CompositionLocalProvider(LocalSearchTargets provides targets) {
                    Box(Modifier.size(1000.dp, 700.dp)) {
                        VideosScreen(model, organizer, HubState(), SelectionState(), emptyMap(), { _, _ -> }, {}, { _, _ -> }, {}, {})
                    }
                }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Video 02").fetchSemanticsNodes().isNotEmpty() }
        var took = false
        compose.runOnIdle { took = targets.focusNewest() }
        assertTrue(took, "the page's search took the focus")
        compose.onNodeWithText("Search videos").assertIsFocused()
    }

    @Test fun ctrlFOnVideosFocusesItsSearch() {
        val model = LibraryModel(WindowsMediaIndex(folder.resolve("media-index.bin"))).apply { all = videos(4) }
        val organizer = organizer()
        compose.setContent {
            Page {
                Box(Modifier.size(1000.dp, 700.dp)) {
                    VideosScreen(model, organizer, HubState(), SelectionState(), emptyMap(), { _, _ -> }, {}, { _, _ -> }, {}, {})
                }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Video 02").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Video 02").requestFocus()
        pressCtrlF()
        compose.onNodeWithText("Search videos").assertIsFocused()
    }

    @Test fun ctrlFOnTheFoldersListFocusesItsSearch() {
        showVirtualFolder(open = false)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Mix").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Mix").requestFocus()
        pressCtrlF()
        compose.onNodeWithText("Search virtual folders").assertIsFocused()
    }

    @Test fun aBarIsOneTabStopAndItsArrowsMoveAlongIt() {
        compose.setContent {
            Column {
                SkyButton("Before", {})
                OneTabStop {
                    androidx.compose.foundation.layout.Row {
                        SkyButton("One", {})
                        SkyButton("Two", {})
                        SkyButton("Three", {})
                    }
                }
                SkyButton("After", {})
            }
        }
        compose.onNodeWithText("One").requestFocus()
        focused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Two").assertIsFocused()
        focused().performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithText("After").assertIsFocused()
        compose.onNodeWithText("Three").requestFocus()
        focused().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        compose.onNodeWithText("Before").assertIsFocused()
    }

    @Test fun theActorListAndTheSortBarAreOneTabStopEach() {
        val f = folders()
        val actors = listOf("ada", "bea", "cid").map { ActorRef(it, it.uppercase(), "vset:1:$it", "set:1|$it", emptyList()) }
        compose.setContent {
            Page {
                Box(Modifier.size(1000.dp, 700.dp)) {
                    ActorPage(actors[1], actors, f, onOpenActor = {}, onBack = {}, menuOf = { _, _, _ -> emptyList() })
                }
            }
        }
        // Tab leaves the actor list for the header's Back, not the next actor in the list (buttons are named by text).
        compose.onNodeWithText("Search actors").requestFocus()
        focused().performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithText("Back").assertIsFocused()
        // Tab leaves the sort bar; with no videos nothing follows it, so focus goes round to the actor list.
        compose.onNodeWithText("Newest").requestFocus()
        focused().performKeyInput { pressKey(Key.Tab) }
        compose.onNodeWithText("Search actors").assertIsFocused()
    }

    /* ---------- Esc in a search, and the focus ring after a keyboard back ---------- */

    /** An actor page inside the same back keys FoldersScreen puts around every page; [goBack] counts the backs. */
    private fun actorPageWithBackKeys(f: Folders, goBack: () -> Boolean) {
        val actors = listOf("ada", "bea").map { ActorRef(it, it.uppercase(), "vset:1:$it", "set:1|$it", emptyList()) }
        compose.setContent {
            Page {
                Box(Modifier.size(1000.dp, 700.dp).backKeys(goBack, onKeyboardBack = {})) {
                    ActorPage(actors[0], actors, f, onOpenActor = {}, onBack = {}, menuOf = { _, _, _ -> emptyList() })
                }
            }
        }
    }

    /** A page's search while its box is closed (canvas board 3): the button that opens it. */
    private fun searchButton() = compose.onNode(hasText("Search here") and hasClickAction() and hasSetTextAction().not())

    @Test fun escInASearchWithTextClearsAndClosesItAndTheButtonKeepsTheFocus() {
        val f = folders()
        f.hub.query = "ab"
        var backs = 0
        actorPageWithBackKeys(f) { backs++; true }
        compose.onNodeWithContentDescription("Search here").requestFocus()
        focused().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals("", f.hub.query)
        searchButton().assertIsFocused()
        assertEquals(0, backs)
    }

    @Test fun escOnAClosedSearchGoesBack() {
        val f = folders()
        var backs = 0
        actorPageWithBackKeys(f) { backs++; true }
        searchButton().requestFocus()
        focused().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals(1, backs)
    }

    @Test fun altLeftInASearchWithTextGoesBackAndKeepsTheText() {
        val f = folders()
        f.hub.query = "ab"
        var backs = 0
        actorPageWithBackKeys(f) { backs++; true }
        compose.onNodeWithContentDescription("Search here").requestFocus()
        focused().performKeyInput { withKeyDown(Key.AltLeft) { pressKey(Key.DirectionLeft) } }
        compose.waitForIdle()
        assertEquals(1, backs)
        assertEquals("ab", f.hub.query)
    }

    /** The Folders search field takes the same Esc rule as the sort bar's (the screen itself is not drawn in tests). */
    @Test fun anyFieldWithTheEscRuleClearsFirstThenGoesBack() {
        var text by mutableStateOf("ab")
        var backs = 0
        compose.setContent {
            Box(Modifier.backKeys({ backs++; true }, onKeyboardBack = {})) {
                SkyField(text, { text = it }, "Search custom", Modifier.escClears(text) { text = "" })
            }
        }
        compose.onNodeWithContentDescription("Search custom").requestFocus()
        focused().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals("" to 0, text to backs)
        focused().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals(1, backs)
    }

    @Test fun anEscThatGoesBackShowsTheFocusRing() {
        val visible = mutableStateOf(false)
        compose.setContent {
            Box(Modifier.followFocusVisibility(visible).backKeys({ true }, onKeyboardBack = { visible.value = true })) {
                SkyButton("Card", {})
            }
        }
        compose.onNodeWithText("Card").requestFocus()
        focused().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertTrue(visible.value)
    }

    @Test fun anEscWithNowhereToGoBackLeavesTheRingHidden() {
        val visible = mutableStateOf(false)
        compose.setContent {
            Box(Modifier.followFocusVisibility(visible).backKeys({ false }, onKeyboardBack = { visible.value = true })) {
                SkyButton("Card", {})
            }
        }
        compose.onNodeWithText("Card").requestFocus()
        focused().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertFalse(visible.value)
    }

    /* ---------- A new actor page takes focus; every search clears on Esc first; Esc in a menu ---------- */

    @Test fun anActorPageThatOpensFromTheGridTakesFocusAndEscGoesBack() {
        // Opening the page disposes the focused card; without a new focus Esc and Alt+Left would reach nothing.
        val f = folders()
        val actors = listOf("ada", "bea").map { ActorRef(it, it.uppercase(), "vset:1:$it", "set:1|$it", emptyList()) }
        var group by mutableStateOf<String?>(null)
        var backs = 0
        compose.setContent {
            Page {
                Box(Modifier.size(1000.dp, 700.dp).backKeys({ backs++; group = null; true }, onKeyboardBack = {})) {
                    ActorSwitch(group) { shown, _ ->
                        if (shown == null) {
                            TileGrid(numbered(6), remember { LazyGridState() }, f.organizer, "set:1", emptyMap(), { _, _ -> }, Modifier.fillMaxSize())
                        } else {
                            ActorPage(actors.first { it.identity == shown }, actors, f, onOpenActor = {}, onBack = {}, menuOf = { _, _, _ -> emptyList() })
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Folder 000").requestFocus()
        compose.runOnIdle { group = "ada" }
        compose.waitForIdle()
        assertTrue(compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty(), "nothing has focus on the new page")
        // The actor has no videos, so focus is on the header's Back.
        compose.onNodeWithText("Back").assertIsFocused()
        focused().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals(1, backs)
    }

    @Test fun aGridThatTakesFocusOnStartFocusesTheFirstCardInViewWithoutAScroll() {
        // An actor page's grid: its first card fully in view, never one the scroll would have to bring in.
        val state = LazyGridState(firstVisibleItemIndex = 40, firstVisibleItemScrollOffset = 25)
        compose.setContent {
            Page { TileGrid(numbered(300), state, organizer(), "own:1", emptyMap(), { _, _ -> }, focusOnStart = true) }
        }
        compose.waitForIdle()
        val before = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
        val fullyInView = state.layoutInfo.visibleItemsInfo.first { it.offset.y >= state.layoutInfo.viewportStartOffset }.index
        assertEquals("Folder %03d".format(fullyInView), focusedText())
        assertEquals(before, state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset)
    }

    /** A narrow actor page (‹ › beside the name, no actor list) for [ids], each actor with one video; › opens the next. */
    private fun narrowActorPage(ids: List<String>): List<ActorRef> {
        val f = folders()
        val actors = ids.map { id ->
            val clip = WindowsMediaEntry(File(NO_FOLDER, "$id clip.mkv").path, "s", "PC", "Videos", 1, 1)
            ActorRef(id, id.uppercase(), "vset:1:$id", "set:1|$id", listOf(clip))
        }
        var shown by mutableStateOf(ids.first())
        compose.setContent {
            Page {
                Box(Modifier.size(700.dp, 700.dp)) {
                    ActorPage(actors.first { it.identity == shown }, actors, f, onOpenActor = { shown = it }, onBack = {}, menuOf = { _, _, _ -> emptyList() })
                }
            }
        }
        compose.waitForIdle()
        return actors
    }

    @Test fun nextActorToTheLastOneLeavesTheFocusOnTheFirstVideoCard() {
        // At the last actor › turns off and loses the focus; the page takes it again, as when it opens.
        val actors = narrowActorPage(listOf("ada", "bea"))
        compose.onNodeWithText("Next actor").requestFocus()
        focused().performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        assertEquals(actors[1].videos.first().title(), focusedText())
    }

    @Test fun nextActorThatStaysOnKeepsTheFocus() {
        narrowActorPage(listOf("ada", "bea", "cid"))
        compose.onNodeWithText("Next actor").requestFocus()
        focused().performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        compose.onNodeWithText("Next actor").assertIsFocused()
    }

    @Test fun aFocusRequestACardRefusesIsNotCountedAsDone() {
        // requestFocus says false when a card can't take the focus yet (a new actor's first card on a slow PC). The grid
        // must then try again on the next frame; counting it as done left the focus nowhere, or on the old card (CI flakes).
        val refuses = FocusRequester()
        val takes = FocusRequester()
        compose.setContent {
            Column {
                Box(Modifier.size(10.dp).focusRequester(refuses).focusProperties { canFocus = false }.focusable())
                Box(Modifier.size(10.dp).focusRequester(takes).focusable())
            }
        }
        compose.runOnIdle {
            assertFalse(tookFocus(refuses), "a card that can't take the focus")
            assertFalse(tookFocus(FocusRequester()), "a requester with no card")
            assertTrue(tookFocus(takes), "a card that can")
        }
    }

    @Test fun clickingNextActorWhileAVideoCardHasTheFocusLeavesItOnTheNewFirstCard() {
        // As the screen test and a mouse do it: the card keeps the focus while › is clicked, and goes with the grid.
        val actors = narrowActorPage(listOf("ada", "bea"))
        compose.onNodeWithText(actors[0].videos.first().title()).requestFocus()
        compose.onNodeWithText("Next actor").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(actors[1].videos.first().title(), focusedText())
    }

    /**
     * ActorAutomationTest, step for step, on the real Folders screen of a Virtual folder: open an actor, Esc, open it
     * again, then click › [frames] frames later (null: once everything is idle). Returns the focused card's name.
     */
    private fun actorFlowOnTheFoldersScreen(frames: Int?): String? {
        showVirtualFolder()
        click("Ada Moss")
        compose.waitForIdle()
        focused().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        if (frames == null) {
            click("Ada Moss")
            compose.waitForIdle()
            click("Next actor")
        } else {
            compose.mainClock.autoAdvance = false
            click("Ada Moss")
            repeat(frames) { compose.mainClock.advanceTimeByFrame() }
            click("Next actor")
            compose.mainClock.autoAdvance = true
        }
        compose.waitForIdle()
        return focusedText()
    }

    /** The screen test's click: the button's own click action, as the accessibility action runs it. */
    private fun click(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
    }

    /** The real Folders screen of a Virtual folder of four videos, two by Ada Moss and two by Bea Lund ([open]: else its list). */
    private fun showVirtualFolder(open: Boolean = true, width: androidx.compose.ui.unit.Dp = 800.dp) {
        val library = folder.resolve("Library").toFile().apply { mkdirs() }
        FolderOrganizerStore(folder.resolve("folders.bin")).save(
            OrganizerData(sets = listOf(VirtualSet(id = "test-set", name = "Mix", folders = listOf(library.absolutePath)))),
        )
        val organizer = organizer()
        val model = LibraryModel(WindowsMediaIndex(folder.resolve("media-index.bin")))
        model.all = listOf("Ada Moss - one.mp4", "Bea Lund - one.mp4", "Ada Moss - two.mkv", "Bea Lund - two.mkv").mapIndexed { i, name ->
            WindowsMediaEntry(File(library, name).absolutePath, "local", "PC", "Library", 1, 1_000L + i)
        }
        val hub = HubState().apply { tab = 1; if (open) setId = "test-set" }
        compose.setContent {
            Page {
                Box(Modifier.size(width, 650.dp)) {
                    FoldersScreen(model, organizer, hub, emptyMap(), { _, _ -> }, {}, { _, _, _, _ -> }, {}, { _, _ -> })
                }
            }
        }
    }

    @Test fun theActorListIsTitledByItsFolder() {
        // M3 review: "Actors" over the list said nothing the page didn't; the folder's name says whose actors they are.
        showVirtualFolder(width = 1000.dp)
        click("Ada Moss")
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Search actors").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodesWithText("Mix").fetchSemanticsNodes().isNotEmpty(), "the list is titled by its folder")
        assertEquals(0, compose.onAllNodesWithText("Actors").fetchSemanticsNodes().size)
    }

    @Test fun anActorOpenedAgainAsSoonAsItsCardHasTheFocusAfterEscTakesTheFocusToo() {
        // The screen test's pace: Esc, then the actor is opened again the moment its card has the focus, while the page
        // it left is still fading out.
        showVirtualFolder()
        click("Ada Moss")
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        focused().performKeyInput { pressKey(Key.Escape) }
        var frames = 0
        while (focusedText() != "Ada Moss" && frames < 60) {
            compose.mainClock.advanceTimeByFrame()
            frames++
        }
        assertEquals("Ada Moss", focusedText(), "Ada's card has the focus after Esc")
        focused().performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("Ada Moss - two", focusedText())
    }

    @Test fun theScreenTestsActorFlowKeepsTheFocusOnTheNextActorsFirstCard() {
        assertEquals("Bea Lund - two", actorFlowOnTheFoldersScreen(null))
    }

    @Test fun theScreenTestsActorFlowWithTheClickDuringTheOpeningKeepsTheFocusOnTheNextActorsFirstCard() {
        assertEquals("Bea Lund - two", actorFlowOnTheFoldersScreen(3))
    }

    /** A narrow page of one actor whose videos [videos] can change while it shows. */
    private fun changingActorPage(videos: () -> List<WindowsMediaEntry>) {
        val f = folders()
        compose.setContent {
            Page {
                Box(Modifier.size(700.dp, 700.dp)) {
                    val actor = ActorRef("ada", "ADA", "vset:1:ada", "set:1|ada", videos())
                    ActorPage(actor, listOf(actor), f, onOpenActor = {}, onBack = {}, menuOf = { _, _, _ -> emptyList() })
                }
            }
        }
        compose.waitForIdle()
    }

    private fun clip(name: String, modified: Long) = WindowsMediaEntry(File(NO_FOLDER, "$name.mkv").path, "s", "PC", "Videos", 1, modified)

    @Test fun aFocusedCardThatLeavesTheGridLateLeavesTheFocusOnACardInView() {
        // However late the focused card goes (here its video leaves the actor a second later), the focus comes back.
        val one = clip("ada one", 1)
        val two = clip("ada two", 2)
        var videos by mutableStateOf(listOf(one, two))
        changingActorPage { videos }
        assertEquals("ada two", focusedText())
        compose.mainClock.advanceTimeBy(1_000)
        videos = listOf(one)
        compose.waitForIdle()
        assertEquals("ada one", focusedText())
    }

    @Test fun focusThatMovedOnPurposeStaysWhenACardLeaves() {
        // The search has the focus (as when typing filters the cards): a card that goes takes nothing with it.
        val one = clip("ada one", 1)
        val two = clip("ada two", 2)
        var videos by mutableStateOf(listOf(one, two))
        changingActorPage { videos }
        searchButton().requestFocus()
        compose.waitForIdle()
        videos = listOf(one)
        compose.waitForIdle()
        searchButton().assertIsFocused()
    }

    @Test fun escInAGridPagesSearchClearsItFirstThenGoesBack() {
        val organizer = organizer()
        val id = organizer.createOwn("Mix")!!
        val hub = HubState().apply { ownId = id; query = "ab" }
        val library = LibraryModel(WindowsMediaIndex(folder.resolve("media-index.bin")))
        compose.setContent {
            Page { FoldersScreen(library, organizer, hub, emptyMap(), { _, _ -> }, {}, { _, _, _, _ -> }, {}, { _, _ -> }) }
        }
        compose.onNodeWithContentDescription("Search here").requestFocus()
        focused().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals("" to id, hub.query to hub.ownId)
        searchButton().assertIsFocused()
        focused().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertNull(hub.ownId)
    }

    @Test fun escInACardMenuClosesTheMenuAndDoesNotGoBack() {
        var backs = 0
        val tile = FolderTile("dir:1", "Folder one", "", null, emptyList(), onOpen = {}, menu = { listOf(MenuAction("Open here", SkyIcon.Folder) {}) })
        compose.setContent {
            Page {
                Box(Modifier.backKeys({ backs++; true }, onKeyboardBack = {})) {
                    TileGrid(listOf(tile), remember { LazyGridState() }, organizer(), "own:1", emptyMap(), { _, _ -> }, Modifier.fillMaxSize())
                }
            }
        }
        compose.onNodeWithText("Folder one").requestFocus()
        focused().performKeyInput { pressKey(Key(java.awt.event.KeyEvent.VK_CONTEXT_MENU)) }
        compose.waitForIdle()
        compose.onNodeWithText("Open here").assertExists()
        compose.onNodeWithText("Open here").performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        compose.onNodeWithText("Open here").assertDoesNotExist()
        assertEquals(0, backs)
        compose.onNodeWithText("Folder one").assertIsFocused()
    }

    /* ---------- Focus after a card or control goes (spec 5.10: focus is always visible) ---------- */

    /** Opens the menu of the focused card with the menu key and runs [item] with Enter. */
    private fun chooseByKeys(card: String, item: String) {
        compose.onNodeWithText(card).requestFocus()
        focused().performKeyInput { pressKey(Key(java.awt.event.KeyEvent.VK_CONTEXT_MENU)) }
        compose.waitForIdle()
        // The menu is a popup with its own focus, so its item takes the key directly.
        compose.onNodeWithText(item).requestFocus()
        compose.onNodeWithText(item).performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
    }

    @Test fun hideThenUndoByKeysKeepsTheFocusOnACard() {
        showVirtualFolder()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ada Moss").fetchSemanticsNodes().isNotEmpty() }
        chooseByKeys("Ada Moss", "Hide from Mix")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ada Moss").fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        assertEquals("Bea Lund", focusedText(), "after Hide the focus is on the card in view")
        compose.onNodeWithText("Undo").requestFocus()
        focused().performKeyInput { pressKey(Key.Enter) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ada Moss").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        val after = focusedText()
        assertTrue(after == "Ada Moss" || after == "Bea Lund", "after Undo the focus is on a card, not on " + after)
    }

    @Test fun theUndoNoticeStaysWhileUndoHasTheFocus() {
        showVirtualFolder()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ada Moss").fetchSemanticsNodes().isNotEmpty() }
        chooseByKeys("Ada Moss", "Hide from Mix")
        compose.onNodeWithText("Undo").requestFocus()
        compose.mainClock.advanceTimeBy(UNDO_NOTICE_MS + 1_000)
        compose.waitForIdle()
        compose.onNodeWithText("Undo").assertIsFocused()
    }

    @Test fun hidingTheLastActorLeavesTheFocusOnTheBackButton() {
        showVirtualFolder()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ada Moss").fetchSemanticsNodes().isNotEmpty() }
        chooseByKeys("Ada Moss", "Hide from Mix")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ada Moss").fetchSemanticsNodes().isEmpty() }
        chooseByKeys("Bea Lund", "Hide from Mix")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Bea Lund").fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("Back").assertIsFocused()
    }

    // Hold to select (owner, 2026-11-30, after the OneXPlayer test): a hold picks a card and starts selecting, the menu
    // (a right click, or the controller's trigger) has no Select, the bars have no Select, and Add is a + button.

    private fun popupCount() = compose.onAllNodes(hasAnyAncestor(isPopup())).fetchSemanticsNodes().size

    @Test fun holdingAnActorCardStartsSelectingInsteadOfOpeningItsMenu() {
        showVirtualFolder(width = 1280.dp)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ada Moss").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Ada Moss").performTouchInput { longClick(center) }
        compose.waitForIdle()

        assertTrue(compose.onAllNodesWithText("1 selected").fetchSemanticsNodes().isNotEmpty(), "the selection bar shows")
        assertEquals(0, popupCount(), "no menu opened")
    }

    @Test fun ctrlSpaceOnAnActorCardPicksIt() {
        showVirtualFolder(width = 1280.dp)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ada Moss").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Ada Moss").requestFocus()
        focused().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Spacebar) } }
        compose.waitForIdle()

        assertTrue(compose.onAllNodesWithText("1 selected").fetchSemanticsNodes().isNotEmpty(), "the selection bar shows")
    }

    @Test fun aRightClickOnAnActorCardOpensItsMenuWithoutSelect() {
        showVirtualFolder(width = 1280.dp)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ada Moss").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Ada Moss").performMouseInput { rightClick(center) }
        compose.waitForIdle()

        assertTrue(compose.onAllNodes(hasText("Details") and hasAnyAncestor(isPopup())).fetchSemanticsNodes().isNotEmpty(), "the menu opened")
        assertEquals(0, compose.onAllNodes(hasText("Select") and hasAnyAncestor(isPopup())).fetchSemanticsNodes().size)
    }

    @Test fun aVirtualFolderPagesBarHasNoSelectAndAddIsAPlusButton() {
        showVirtualFolder(width = 1280.dp)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ada Moss").fetchSemanticsNodes().isNotEmpty() }

        assertEquals(0, compose.onAllNodesWithText("Select").fetchSemanticsNodes().size)
        val add = compose.onNodeWithText("Add").getBoundsInRoot()
        assertTrue(add.right - add.left <= 48.dp, "Add is an icon-sized button, not " + (add.right - add.left))
    }

    @Test fun theVirtualFoldersListHasNoSelectAndAddIsAPlusButton() {
        showVirtualFolder(open = false, width = 1280.dp)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Mix").fetchSemanticsNodes().isNotEmpty() }

        assertEquals(0, compose.onAllNodesWithText("Select").fetchSemanticsNodes().size)
        val add = compose.onNodeWithText("Add").getBoundsInRoot()
        assertTrue(add.right - add.left <= 48.dp, "Add is an icon-sized button, not " + (add.right - add.left))
    }

    /** Opens Ada's actor page on the Virtual folder screen and runs [item] of its Actor options menu with Enter. */
    private fun chooseOnAdasPage(item: String) {
        showVirtualFolder()
        click("Ada Moss")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Actor options").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("Actor options").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText(item).requestFocus()
        compose.onNodeWithText(item).performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
    }

    @Test fun hideOnAnActorsPageLeavesTheFocusOnACardOfTheGrid() {
        chooseOnAdasPage("Hide from Mix")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Bea Lund").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        assertEquals("Bea Lund", focusedText())
    }

    @Test fun endingASelectionOnAnActorsPageLeavesTheFocusOnAVideoCard() {
        showVirtualFolder()
        click("Ada Moss")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ada Moss - two").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("Ada Moss - two").requestFocus()
        focused().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Spacebar) } }
        compose.waitForIdle()
        compose.onNodeWithText("Stop selecting").requestFocus()
        focused().performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        val after = focusedText()
        assertTrue(after == "Ada Moss - two" || after == "Ada Moss - one", "the focus is on a video card, not on " + after)
    }

    @Test fun theSecondEscInTheActorListSearchLeavesTheFocusOnTheSearchButton() {
        var backs = 0
        actorPageWithBackKeys(folders()) { backs++; true }
        compose.onNodeWithText("Search actors").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        focused().performTextInput("a")
        focused().performKeyInput { pressKey(Key.Escape) }
        focused().performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        compose.onNodeWithText("Search actors").assertIsFocused()
        assertEquals(0, backs)
    }

    @Test fun theCardsPictureTakesThePictureModifier() {
        compose.setContent {
            Page { FolderCard("Name", "", null, emptyList(), {}, actor = true, initials = "N", pictureModifier = Modifier.testTag("picture")) }
        }
        // The card merges its parts into one button, so the picture is a node of the unmerged tree.
        compose.onNodeWithTag("picture", useUnmergedTree = true).assertExists()
    }

    /* ---------- The switch between the grid and an actor page ---------- */

    @Test fun actorToActorKeepsThePageAndGridToPageMakesANewOne() {
        var group by mutableStateOf<String?>("A")
        val tokens = HashMap<String?, Any>()
        compose.setContent {
            ActorSwitch(group, animate = true) { shown, _ ->
                val token = remember { Any() }
                tokens[shown] = token
            }
        }
        compose.waitForIdle()
        group = "B"
        compose.waitForIdle()
        assertSame(tokens["A"], tokens["B"])
        group = null
        compose.waitForIdle()
        assertNotSame(tokens["B"], tokens[null])
    }

    @Test fun onlyTheIncomingContentIsEntering() {
        var group by mutableStateOf<String?>("A")
        val entering = HashMap<String?, Boolean>()
        compose.setContent {
            ActorSwitch(group, animate = true) { shown, isEntering -> entering[shown] = isEntering }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        group = null
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(true, entering[null])
        assertEquals(false, entering["A"])
        compose.mainClock.autoAdvance = true
    }

    @Test fun thePhotoMovesOnlyWithAnimations() {
        val moves = HashMap<Boolean, Boolean>()
        compose.setContent {
            Column {
                ActorSwitch("A", animate = true) { _, _ -> moves[true] = LocalPhotoMove.current != null }
                ActorSwitch("A", animate = false) { _, _ -> moves[false] = LocalPhotoMove.current != null }
            }
        }
        compose.waitForIdle()
        assertEquals(true, moves[true])
        assertEquals(false, moves[false])
    }

    /* ---------- The video selection bars (spec 5.6) ---------- */

    private val videoBarOrder = listOf("Play", "Mark as watched", "Mark as unwatched", "Add to folder", "Add to virtual folder")

    // One watched and one unwatched video ticked, so both Mark buttons show (each shows only when it changes something).
    private val seen = WindowsMediaEntry(folder.resolve("Seen.mkv").toString(), "PC", "This PC", "Videos", 1, 1)
    private val unseen = WindowsMediaEntry(folder.resolve("Unseen.mkv").toString(), "PC", "This PC", "Videos", 1, 1)

    @Test fun theFolderPagesVideoBarFollowsTheSpecOrder() {
        val marks = LibraryMarks(watched = setOf(markKey(seen.path)))
        assertEquals(videoBarOrder, folders(marks).videoActions { listOf(seen, unseen) }.map { it.label })
        assertEquals(videoBarOrder + "Take out", selectionActionsFor(setOf(TileKind.VIDEO), custom = false))
    }

    @Test fun theVideosPagesSelectionBarFollowsTheSpecOrder() {
        val picked = SelectionState().apply { paths = setOf(seen.path, unseen.path) }
        compose.setContent {
            Page {
                // requiredSize: wide enough for every button (a narrower bar puts the last ones into ⋮).
                Box(Modifier.requiredSize(1800.dp, 200.dp)) {
                    SelectionBar(picked, listOf(seen, unseen), organizer(), { _, _ -> }, { _, _ -> }, isWatched = { it == seen })
                }
            }
        }
        val buttons = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text }
        assertEquals(videoBarOrder, buttons.filter { it in videoBarOrder })
    }

    /* ---------- Helpers ---------- */

    private fun focused() = compose.onNode(isFocused())

    private fun organizer() = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))

    private val views = LibraryViews(LibraryViewStore(null), FolderPrefs())

    @Composable
    private fun Page(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalLibraryViews provides views) { content() }
    }

    private fun grid(tiles: List<Tile>, state: LazyGridState, focusKey: String? = null, onFocused: () -> Unit = {}) {
        val organizer = organizer()
        compose.setContent {
            Page { TileGrid(tiles, state, organizer, "own:1", emptyMap(), { _, _ -> }, Modifier.fillMaxSize(), focusKey = focusKey, onFocused = onFocused) }
        }
    }

    private fun folderTile(i: Int, title: String) = FolderTile("dir:$i", title, "", null, emptyList(), onOpen = {})

    private fun numbered(count: Int, from: Int = 0) = (from until from + count).map { folderTile(it, "Folder %03d".format(it)) }

    private fun folders(marks: LibraryMarks = LibraryMarks()) = Folders(
        LibraryModel(WindowsMediaIndex(folder.resolve("media-index.bin"))),
        organizer(), HubState(), emptyMap(), { _, _ -> }, {}, { _, _, _, _ -> }, {}, { _, _ -> }, marks,
        CoroutineScope(Dispatchers.Unconfined), null, emptyList(), FolderDialogs(), null, false, views,
    )

    private fun actorTile(f: Folders, identity: String) = f.actorTile(
        ActorEntry(VirtualGroup(identity, identity.uppercase(), emptyList()), ActorInfo("", false)),
        "set:1", "cover", "Set", ActorRemoval.HIDE, onOpen = {}, rename = null, remove = {},
    )
}
