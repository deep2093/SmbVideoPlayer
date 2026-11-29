package com.skywing.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Toolbars that fit (owner, 2026-11-30, canvas board 3; M3 design brief 5.6: Compact always fits, down to the 640 dp
 * minimum window). A page's bar stays on one line: Search, View, the ⋮ and Play all always show; the other buttons
 * show while there is room and move into the top of the ⋮ when there isn't. Every button keeps its own width.
 */
class HeaderLineTest {
    @get:Rule val compose = createComposeRule()

    private val box = SearchBox()

    /** An opened Custom folder's header, with the buttons OwnPage gives it. */
    @Composable
    private fun OpenedFolder() = FolderHeader(
        "A folder with quite a long name", "12 videos", {},
        optional = listOf(
            BarButton(MenuAction("Rename folder", SkyIcon.Edit), iconOnly = true),
            BarButton(MenuAction("New folder inside", SkyIcon.Add), iconOnly = true),
            BarButton(MenuAction("Select", SkyIcon.SelectBox)),
        ),
        more = listOf(MenuAction("Add or remove files/folders…", SkyIcon.FolderAdd)),
        primary = { SkyButton("Play all", {}, Modifier.testTag("play"), icon = SkyIcon.Play) },
    ) {
        SearchButton(box, "", {}, "Search here")
        SkyMenuButton(SkyIcon.Grid, "View", emptyList())
    }

    /** The bar inside a window's content of [width], with a free-standing Play all to compare against. */
    private fun show(width: Dp, header: @Composable () -> Unit) = compose.setContent {
        Column {
            Box(Modifier.width(width).testTag("line")) { header() }
            SkyButton("Play all", {}, Modifier.testTag("reference"), icon = SkyIcon.Play)
        }
    }

    private fun node(tag: String): SemanticsNode = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun assertPlayAllWhole() {
        val play = node("play")
        val line = node("line").boundsInRoot
        assertEquals(node("reference").size.width, play.size.width, "Play all keeps its own width")
        assertTrue(play.boundsInRoot.right <= line.right + 0.5f, "Play all ends inside the line: ${play.boundsInRoot} in $line")
    }

    private fun assertOnTheTitlesLine() {
        val title = compose.onNodeWithText("A folder with quite a long name").fetchSemanticsNode().boundsInRoot
        assertTrue(node("play").boundsInRoot.top < title.bottom, "the buttons stay on the title's line")
    }

    @Test fun anOpenedFolderKeepsOneLineAtTheNarrowestWindow() {
        // 640 dp less the page's own padding.
        show(608.dp) { OpenedFolder() }
        assertPlayAllWhole()
        assertOnTheTitlesLine()
        assertTrue(!shown("Rename folder") && !shown("New folder inside"), "the buttons that don't fit are not on the bar")
        compose.onNode(hasText("Folder options") and hasClickAction()).performClick()
        compose.waitForIdle()
        listOf("Rename folder", "New folder inside", "Add or remove files/folders…").forEach { assertTrue(shown(it), "the ⋮ has $it") }
    }

    @Test fun anOpenedFolderShowsItsButtonsWhenThereIsRoom() {
        show(1100.dp) { OpenedFolder() }
        assertPlayAllWhole()
        assertOnTheTitlesLine()
        assertTrue(shown("Rename folder") && shown("New folder inside") && shown("Select"))
        assertEquals(node("line").boundsInRoot.right, node("play").boundsInRoot.right, 0.5f, "Play all ends the line")
    }

    @Test fun withTheSearchOpenTheLineStillFitsAtTheNarrowestWindow() {
        box.open = true
        show(608.dp) { OpenedFolder() }
        assertPlayAllWhole()
        assertOnTheTitlesLine()
    }

    /** The Videos page's second line: the source chips, then Select, View, the ⋮ (Sort by) and Play all. */
    @Composable
    private fun VideosToolbar() = ToolbarLine(
        lead = { SkyChipBar(listOf("All", "This PC", "Network"), 0, {}) },
        optional = listOf(BarButton(MenuAction("Select", SkyIcon.SelectBox))),
        more = listOf(MenuAction("Sort by", SkyIcon.Sort, hint = "Name")),
        primary = { SkyButton("Play all", {}, Modifier.testTag("play"), icon = SkyIcon.Play) },
    ) {
        SkyMenuButton(SkyIcon.Grid, "View", emptyList())
    }

    private fun chips() = compose.onNodeWithText("Network", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test fun theVideosToolbarKeepsOneLineAtTheNarrowestWindow() {
        show(608.dp) { VideosToolbar() }
        assertPlayAllWhole()
        assertTrue(node("play").boundsInRoot.top < chips().bottom, "the buttons stay on the chips' line")
    }

    @Test fun theVideosToolbarShowsSelectWhenThereIsRoom() {
        show(1100.dp) { VideosToolbar() }
        assertPlayAllWhole()
        assertTrue(shown("Select"))
        assertEquals(node("line").boundsInRoot.right, node("play").boundsInRoot.right, 0.5f, "Play all ends the line")
    }
}
