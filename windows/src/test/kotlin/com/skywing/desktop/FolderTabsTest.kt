package com.skywing.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.Adaptive
import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import java.nio.file.Files
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Folders tabs (owner, 2026-11-29): drag one onto the other to swap them, or use Move left / Move right. */
@OptIn(ExperimentalTestApi::class)
class FolderTabsTest {
    @get:Rule val compose = createComposeRule()

    private val folder = Files.createTempDirectory("skywing-foldertabs")

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    private val views = LibraryViews(LibraryViewStore(null), FolderPrefs())
    private val organizer = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))
    private val hub = HubState()

    private fun page(input: InputMode? = null) {
        val library = LibraryModel(WindowsMediaIndex(folder.resolve("media-index.bin")))
        compose.setContent {
            CompositionLocalProvider(LocalLibraryViews provides views) {
                val screen = @androidx.compose.runtime.Composable {
                    Box(Modifier.size(1000.dp, 650.dp)) {
                        FoldersScreen(library, organizer, hub, emptyMap(), { _, _ -> }, {}, { _, _, _, _ -> }, {}, { _, _ -> })
                    }
                }
                if (input == null) screen() else CompositionLocalProvider(LocalAdaptive provides Adaptive(1000.dp, input)) { screen() }
            }
        }
        compose.waitForIdle()
    }

    // Owner, 2026-12-01 (a picture of the switch): "virtual folder selected highlighted box is not aligned to the
    // original box properly". Every piece of the switch is one height, so the box has the same gap above and below.
    @Test fun theSelectedTabsBoxHasEvenGapsWithAMouse() = evenGaps(InputMode.Mouse)

    @Test fun theSelectedTabsBoxHasEvenGapsWithAFinger() = evenGaps(InputMode.Touch)

    private fun evenGaps(input: InputMode) {
        hub.tab = 1
        page(input)
        val selected = tab("Virtual folders").fetchSemanticsNode().boundsInRoot
        val rename = compose.onNode(hasText("Rename Virtual folders section") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .fetchSemanticsNode().boundsInRoot
        assertEquals(rename.top, selected.top, "$input: the selected box starts where the pencil does")
        assertEquals(rename.bottom, selected.bottom, "$input: and ends where it does, so the gap below matches the gap above")
    }

    private fun tab(name: String) = compose.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    private fun x(name: String) = tab(name).fetchSemanticsNode().positionInRoot.x

    /** Drags the tab [name] sideways by [dx] pixels, in small steps as a hand would. */
    private fun drag(name: String, dx: Float) {
        tab(name).performMouseInput {
            moveTo(center)
            press()
            repeat(10) { moveBy(Offset(dx / 10, 0f)) }
            release()
        }
        compose.waitForIdle()
    }

    private fun width(name: String) = tab(name).fetchSemanticsNode().size.width.toFloat()

    @Test fun aMoveKeepsTheOtherTabsInOrder() {
        assertEquals(listOf(1, 0), FolderTabs.moved(listOf(0, 1), tab = 0, to = 1))
        assertEquals(listOf(0, 1), FolderTabs.moved(listOf(1, 0), tab = 0, to = 0))
        assertEquals(listOf(0, 1), FolderTabs.moved(listOf(0, 1), tab = 1, to = 5), "past the end stays last")
        assertEquals(listOf(0, 1), FolderTabs.moved(listOf(0, 1), tab = 0, to = -3), "before the start stays first")
        assertEquals(listOf(1), FolderTabs.moved(listOf(1), tab = 0, to = 0), "a move never shows a hidden tab")
    }

    @Test fun aTabLandsPastANeighboursMiddle() {
        // Two tabs 100 px wide, 4 px apart.
        val places = mapOf(0 to (0f to 100f), 1 to (104f to 100f))
        assertEquals(0, tabDropIndex(listOf(0, 1), places, tab = 1, offset = -60f), "its left edge passed the first tab's middle")
        assertEquals(1, tabDropIndex(listOf(0, 1), places, tab = 1, offset = -40f), "not yet")
        assertEquals(1, tabDropIndex(listOf(0, 1), places, tab = 0, offset = 60f))
        assertEquals(0, tabDropIndex(listOf(0, 1), places, tab = 0, offset = 40f))
    }

    @Test fun draggingATabOntoTheOtherSwapsThem() {
        page()
        drag("Virtual folders", -width("Custom folders"))

        assertEquals(listOf(1, 0), organizer.data.prefs.tabs)
        assertTrue(x("Virtual folders") < x("Custom folders"), "the order on screen follows")
        assertEquals(0, hub.tab, "a drag does not open the tab it moved")
    }

    @Test fun theOtherTabMakesRoomOncePassedItsMiddle() {
        // Owner, 2026-11-29: the other tab slides aside while you drag, not only when you let go.
        // Two tabs 100 px wide, 4 px apart.
        val places = mapOf(0 to (0f to 100f), 1 to (104f to 100f))
        assertEquals(104f, tabShift(listOf(0, 1), places, tab = 1, offset = -60f, other = 0, gap = 4f), "Custom slides right by Virtual's width and the gap")
        assertEquals(0f, tabShift(listOf(0, 1), places, tab = 1, offset = -40f, other = 0, gap = 4f), "not yet")
        assertEquals(-104f, tabShift(listOf(0, 1), places, tab = 0, offset = 60f, other = 1, gap = 4f))
        assertEquals(0f, tabShift(listOf(0, 1), places, tab = 0, offset = 60f, other = 0, gap = 4f), "the dragged tab follows the pointer instead")
    }

    @Test fun theOtherTabSlidesAsideBeforeTheTabIsLetGo() {
        page()
        val custom = x("Custom folders")
        val step = -width("Custom folders") / 10
        tab("Virtual folders").performMouseInput {
            moveTo(center)
            press()
            repeat(10) { moveBy(Offset(step, 0f)) }
        }
        compose.waitForIdle()

        assertTrue(x("Custom folders") > custom + width("Virtual folders") / 2, "Custom folders moved over while the button is still down")
        assertEquals(listOf(0, 1), organizer.data.prefs.tabs, "nothing is saved yet")

        tab("Virtual folders").performMouseInput { release() }
        compose.waitForIdle()
        assertEquals(listOf(1, 0), organizer.data.prefs.tabs)
        assertTrue(x("Virtual folders") < x("Custom folders"))
    }

    // The View menu's picture rows follow what the page holds, not what its search shows (review, 2026-11-30).
    @Test fun aSearchThatHidesEveryFolderKeepsFolderPicturesInTheViewMenu() {
        val parent = organizer.createSet("Folder name")!!
        organizer.createSet("Subfolder", parentId = parent)
        hub.tab = 1
        hub.setId = parent
        page()
        compose.onNodeWithText("Subfolder").assertExists()

        compose.runOnIdle { hub.query = "nothing like this" }
        compose.waitForIdle()
        compose.onNodeWithText("Subfolder").assertDoesNotExist()
        // View is in the page's ⋮ (owner, 2026-12-01).
        compose.onNodeWithText("Folder options").performClick()
        compose.waitForIdle()
        compose.onNode(hasText("View") and hasAnyAncestor(isPopup())).performClick()
        compose.waitForIdle()

        compose.onNode(hasText("Folder pictures") and hasAnyAncestor(isPopup())).assertExists()
    }

    @Test fun foldersOpensOnTheTabUsedLast() {
        val path = folder.resolve("views.json")
        val first = LibraryViews(LibraryViewStore(path), FolderPrefs())
        var opened: HubState? = null
        compose.setContent { opened = rememberHub(first) }
        compose.waitForIdle()
        assertEquals(1, opened!!.tab, "Virtual folders the first time")

        compose.runOnIdle { opened!!.tab = 0 }
        compose.waitForIdle()
        first.flush()

        assertEquals(0, LibraryViews(LibraryViewStore(path), FolderPrefs()).data.foldersTab, "the next start opens Custom folders")
    }

    @Test fun aShortDragChangesNothing() {
        page()
        drag("Virtual folders", -width("Custom folders") / 4)

        assertEquals(listOf(0, 1), organizer.data.prefs.tabs)
    }

    @Test fun aClickStillOpensTheTab() {
        page()
        tab("Virtual folders").performClick()
        compose.waitForIdle()

        assertEquals(1, hub.tab)
        assertEquals(listOf(0, 1), organizer.data.prefs.tabs)
    }

    @Test fun theTabMenuMovesItLeftOrRight() {
        page()
        tab("Custom folders").performMouseInput { rightClick(center) }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Move left").fetchSemanticsNodes().size, "the first tab can't go left")
        compose.onNodeWithText("Move right").performClick()
        compose.waitForIdle()
        assertEquals(listOf(1, 0), organizer.data.prefs.tabs)

        tab("Custom folders").performMouseInput { rightClick(center) }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Move right").fetchSemanticsNodes().size, "the last tab can't go right")
        compose.onNodeWithText("Move left").performClick()
        compose.waitForIdle()
        assertEquals(listOf(0, 1), organizer.data.prefs.tabs)
    }

    @Test fun aMoveKeepsTheNamesAndAHiddenTabStaysHidden() {
        organizer.updatePrefs { it.copy(tabNames = mapOf(0 to "My picks")) }
        page()
        drag("Virtual folders", -width("My picks"))
        assertEquals(listOf(1, 0), organizer.data.prefs.tabs)
        assertEquals(mapOf(0 to "My picks"), organizer.data.prefs.tabNames)

        organizer.updatePrefs { it.copy(tabs = listOf(1)) }
        compose.waitForIdle()
        tab("Virtual folders").performMouseInput { rightClick(center) }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Move left").fetchSemanticsNodes().size + compose.onAllNodesWithText("Move right").fetchSemanticsNodes().size)
        assertEquals(listOf(1), organizer.data.prefs.tabs)
    }
}
