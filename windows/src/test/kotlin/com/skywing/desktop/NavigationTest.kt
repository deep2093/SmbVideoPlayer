package com.skywing.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.Adaptive
import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule

/** M3 item 4 (M3 design brief 5.2): the rail and the top tabs are one tab group with one selected entry. */
class NavigationTest {
    @get:Rule val compose = createComposeRule()

    private val tab = SemanticsMatcher("is a tab") { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
    private val playing = NowPlaying("Clip", paused = true, progress = 0.25f)

    @Test fun theWideRailListsHomeTheSectionsAndSettingsAsTabs() {
        var picked = ""
        compose.setContent { NavRail(wide = true, selected = "Home", nowPlaying = null, onSelect = { picked = it }, onTogglePause = {}) }
        compose.onNodeWithText("Home").assert(tab).assertIsSelected()
        listOf("Folders", "Videos", "Files and drives", "Settings").forEach { compose.onNodeWithText(it).assert(tab).assertIsNotSelected() }
        compose.onNodeWithText("Files and drives").performClick()
        assertEquals("Files", picked)
        compose.onAllNodesWithText("Now playing").assertCountEquals(0)
    }

    @Test fun theNarrowRailShowsShortLabelsButScreenReadersHearTheFullName() {
        compose.setContent { NavRail(wide = false, selected = "Files", nowPlaying = null, onSelect = {}, onTogglePause = {}) }
        compose.onNodeWithText("Files and drives").assert(tab).assertIsSelected()
        compose.onAllNodesWithText("Drives").assertCountEquals(0)
    }

    @Test fun nowPlayingIsATabOfTheSameGroupWhileAVideoIsLoaded() {
        var picked = ""
        compose.setContent { NavRail(wide = false, selected = NOW_PLAYING, nowPlaying = playing, onSelect = { picked = it }, onTogglePause = {}) }
        compose.onNodeWithText("Now playing").assert(tab).assertIsSelected().performClick()
        assertEquals(NOW_PLAYING, picked)
    }

    @Test fun theTopTabsKeepSettingsInTheGroup() {
        var picked = ""
        compose.setContent {
            CompositionLocalProvider(LocalAdaptive provides Adaptive(680.dp, InputMode.Touch)) {
                TopTabs(selected = SETTINGS, nowPlaying = playing, onSelect = { picked = it })
            }
        }
        compose.onNodeWithText("Settings").assert(tab).assertIsSelected()
        compose.onNodeWithText("Now playing").assert(tab).assertIsNotSelected()
        compose.onNodeWithText("Files and drives").assert(tab).assertIsNotSelected().performClick()
        assertEquals("Files", picked)
    }

    // One back for the mouse back button, Esc and Alt+← on every page (M3 review).
    private var wentBack = 0
    private fun back(
        selected: String, previous: String = "Home", folders: () -> Boolean = { false }, files: (() -> Boolean)? = null,
        settings: (() -> Boolean)? = null, selection: SelectionState = SelectionState(),
        continuePicks: SelectionState = SelectionState(),
    ) = shellBack(selected, previous, folders, files, settings, selection, continuePicks) { wentBack++ }

    // Esc or the back button stops selecting in Continue watching first (canvas board 5).
    @Test fun backEndsAContinueWatchingSelectionFirst() {
        for (page in listOf("Home", "Videos")) {
            val picks = SelectionState().apply { toggle("C:/clips/a.mkv") }
            assertTrue(back(page, previous = "Folders", continuePicks = picks), page)
            assertFalse(picks.active, page)
        }
        assertEquals(0, wentBack)
    }

    @Test fun backEndsAVideosSelectionFirst() {
        val selection = SelectionState().apply { toggle("C:/clips/a.mkv") }
        assertTrue(back("Videos", selection = selection))
        assertFalse(selection.active)
        assertEquals(0, wentBack)
    }

    @Test fun backOnAPageWithNothingOfItsOwnGoesToThePreviousPage() {
        assertTrue(back("Home", previous = "Videos"))
        assertEquals(1, wentBack)
    }

    // Small batch polish, review item 4 (owner's yes, 2026-12-01): with two panes Esc goes back through the Settings
    // pages opened, then the first page, and only then leaves Settings.
    @Test fun escInTwoPaneSettingsGoesBackThroughThePagesThenLeaves() {
        val nav = SettingsNavigation().apply { openPage("Appearance"); openPage("Playback") }
        val settings = { nav.back(listShown = true) }
        assertTrue(back(SETTINGS, settings = settings))
        assertEquals("Appearance", nav.open)
        assertTrue(back(SETTINGS, settings = settings))
        assertEquals(null, nav.open, "the first page, which two panes show unasked")
        assertEquals(0, wentBack, "still in Settings")
        assertTrue(back(SETTINGS, settings = settings))
        assertEquals(1, wentBack, "nothing before: Settings is left for the page before it")
    }

    @Test fun backOnFoldersTriesTheFolderFirst() {
        assertTrue(back("Folders", folders = { true }))
        assertEquals(0, wentBack)
        assertTrue(back("Folders", folders = { false }))
        assertEquals(1, wentBack)
    }

    @Test fun backOnSettingsAsksSettingsFirst() {
        assertTrue(back(SETTINGS, settings = { true }))
        assertTrue(back("Files", files = { true }))
        assertEquals(0, wentBack)
    }

    @Test fun backWithNoPreviousPageDoesNothing() {
        assertFalse(back("Home", previous = "Home"))
        assertEquals(0, wentBack)
    }

    // Small batch (owner, 2026-12-01: "there should be back button to go back in pages"): Back on screen, greyed only
    // when it has nowhere to go.
    @Test fun theBackArrowIsGreyOnlyWhenBackHasNowhereToGo() {
        assertFalse(shellCanGoBack("Home", previous = "Home", folderDepth = false, picking = false))
        assertTrue(shellCanGoBack("Home", previous = "Videos", folderDepth = false, picking = false))
        assertTrue(shellCanGoBack("Home", previous = "Home", folderDepth = false, picking = true))
        assertTrue(shellCanGoBack(NOW_PLAYING, previous = NOW_PLAYING, folderDepth = false, picking = false))
        // Back from the player leaves the page before as this page: a folder opened inside still has somewhere to go.
        assertFalse(shellCanGoBack("Folders", previous = "Folders", folderDepth = false, picking = false))
        assertTrue(shellCanGoBack("Folders", previous = "Folders", folderDepth = true, picking = false))
        // Files and Settings may have a level of their own open: the arrow stays on there.
        assertTrue(shellCanGoBack("Files", previous = "Files", folderDepth = false, picking = false))
        assertTrue(shellCanGoBack(SETTINGS, previous = SETTINGS, folderDepth = false, picking = false))
    }

    @Test fun theRailsBackArrowDoesWhatEscDoesWideAndFolded() {
        var wide by mutableStateOf(true)
        var pressed = 0
        compose.setContent { NavRail(wide = wide, selected = "Videos", nowPlaying = null, onSelect = {}, onTogglePause = {}, canGoBack = true, onBack = { pressed++ }) }
        compose.onNodeWithText(GO_BACK).assertIsEnabled().performClick()
        wide = false
        compose.waitForIdle()
        compose.onNodeWithText(GO_BACK).assertIsEnabled().performClick()
        assertEquals(2, pressed)
    }

    @Test fun theBackArrowIsGreyWhenThereIsNowhereToGo() {
        compose.setContent { NavRail(wide = true, selected = "Home", nowPlaying = null, onSelect = {}, onTogglePause = {}, canGoBack = false, onBack = {}) }
        compose.onNodeWithText(GO_BACK).assertIsNotEnabled()
    }

    @Test fun theTopTabsStartWithTheBackArrow() {
        var pressed = 0
        compose.setContent {
            CompositionLocalProvider(LocalAdaptive provides Adaptive(680.dp, InputMode.Touch)) {
                TopTabs(selected = "Videos", nowPlaying = null, onSelect = {}, canGoBack = true, onBack = { pressed++ })
            }
        }
        compose.onNodeWithText(GO_BACK).performClick()
        assertEquals(1, pressed)
        val back = compose.onNodeWithText(GO_BACK).fetchSemanticsNode().boundsInRoot
        val home = compose.onNodeWithText("Home").fetchSemanticsNode().boundsInRoot
        assertTrue(back.right <= home.left, "Go back comes before the tabs")
    }

    @Test fun aFolderOpenIsSomewhereToGoBackTo() {
        val hub = HubState()
        assertFalse(hub.canNavigateBack())
        hub.ownId = "own-1"
        assertTrue(hub.canNavigateBack())
        hub.ownId = null
        hub.tab = 1
        hub.setId = "set-1"
        assertTrue(hub.canNavigateBack())
        hub.setId = null
        hub.folderPage = "page"
        assertTrue(hub.canNavigateBack())
    }

    @Test fun altLeftIsBackAndOtherLeftsAreNot() {
        assertTrue(isAltBack(KeyEvent.VK_LEFT, alt = true, ctrl = false, shift = false, meta = false))
        assertFalse(isAltBack(KeyEvent.VK_LEFT, alt = false, ctrl = false, shift = false, meta = false), "plain ← seeks or moves")
        assertFalse(isAltBack(KeyEvent.VK_LEFT, alt = true, ctrl = true, shift = false, meta = false))
        assertFalse(isAltBack(KeyEvent.VK_RIGHT, alt = true, ctrl = false, shift = false, meta = false))
    }

    @Test fun anEscNothingUsedIsBackExceptOnThePlayer() {
        fun esc(section: String, consumed: Boolean = false, ctrl: Boolean = false) =
            isLeftoverEscBack(KeyEvent.VK_ESCAPE, alt = false, ctrl = ctrl, shift = false, meta = false, consumed = consumed, section = section)
        assertTrue(esc("Videos"))
        assertFalse(esc("Videos", consumed = true), "a search cleared or a folder closed: that was the Esc")
        assertFalse(esc(NOW_PLAYING), "on the player Esc only leaves full screen")
        assertFalse(esc("Videos", ctrl = true))
    }

    @Test fun aCtrlFNothingUsedGoesToTheSearchExceptOnThePlayer() {
        fun ctrlF(section: String, consumed: Boolean = false, ctrl: Boolean = true, shift: Boolean = false) =
            isLeftoverSearchKey(KeyEvent.VK_F, alt = false, ctrl = ctrl, shift = shift, meta = false, consumed = consumed, section = section)
        assertTrue(ctrlF("Videos"))
        assertFalse(ctrlF("Videos", consumed = true), "the page's own Ctrl+F already took it")
        assertFalse(ctrlF(NOW_PLAYING), "the player has no search")
        assertFalse(ctrlF("Videos", shift = true))
        assertFalse(ctrlF("Videos", ctrl = false), "a plain F")
    }

    @Test fun aHeldKeyIsARepeatUntilItIsLetGo() {
        val keys = HeldKeys()
        keys.track(KeyEvent.KEY_PRESSED, KeyEvent.VK_ESCAPE)
        assertFalse(keys.repeat, "the first press")
        keys.track(KeyEvent.KEY_PRESSED, KeyEvent.VK_ESCAPE)
        assertTrue(keys.repeat, "Windows repeating the held key")
        keys.track(KeyEvent.KEY_PRESSED, KeyEvent.VK_LEFT)
        assertFalse(keys.repeat, "another key is a press of its own")
        keys.track(KeyEvent.KEY_RELEASED, KeyEvent.VK_ESCAPE)
        keys.track(KeyEvent.KEY_PRESSED, KeyEvent.VK_ESCAPE)
        assertFalse(keys.repeat, "pressed again after it was let go")
        keys.track(KeyEvent.KEY_PRESSED, KeyEvent.VK_ESCAPE)
        keys.reset()
        keys.track(KeyEvent.KEY_PRESSED, KeyEvent.VK_ESCAPE)
        assertFalse(keys.repeat, "after the window lost the focus, when the release may never come")
    }
}
