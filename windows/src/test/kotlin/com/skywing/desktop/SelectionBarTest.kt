package com.skywing.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.file.Files
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The selection bars in a smaller window (owner, 2026-11-29): the buttons that don't fit go, from the last one back,
 * into a ⋮ menu at the end of the bar, instead of being cut off.
 */
class SelectionBarTest {
    @get:Rule val compose = createComposeRule()

    private val folder = Files.createTempDirectory("skywing-selection-bar")

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    // Nothing ticked is watched, so Mark as unwatched isn't there (small batch polish).
    private val order = listOf("Select all", "Play", "Mark as watched", "Add to folder", "Add to virtual folder", "Delete…")
    private val deleted = mutableListOf<List<File>>()

    /** The Videos page's bar, [width] wide, with one of two videos ticked (so Select all shows). */
    private fun videosBar(width: Dp, watched: Boolean = false) {
        val video = folder.resolve("Clip.mkv").toFile()
        val entry = WindowsMediaEntry(video.path, "PC", "This PC", "Videos", 1, 1)
        val other = WindowsMediaEntry(folder.resolve("Other.mkv").toString(), "PC", "This PC", "Videos", 1, 1)
        val selection = SelectionState().apply { paths = setOf(entry.path) }
        val organizer = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))
        compose.setContent {
            // requiredWidth: the test window is about 1024 px, and a wider bar must not be squeezed into it.
            Box(Modifier.requiredWidth(width)) {
                SelectionBar(selection, listOf(entry, other), organizer, { _, _ -> }, { _, _ -> }, onDelete = { deleted += it }, isWatched = { watched })
            }
        }
        compose.waitForIdle()
    }

    /** The buttons on screen, left to right. */
    private fun buttons(): List<String> = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        .fetchSemanticsNodes()
        .sortedBy { it.positionInRoot.x }
        .mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text }

    @Test fun aWideBarShowsEveryButtonAndNoMoreMenu() {
        videosBar(1800.dp)

        assertEquals(order, buttons().filter { it in order })
        compose.onNodeWithText("More actions").assertDoesNotExist()
    }

    // Small batch polish (owner: "mark unwatched button should only come if app can tell this videos already been played fully").
    @Test fun markAsUnwatchedOnlyForWatchedVideos() {
        videosBar(1800.dp, watched = true)

        compose.onNodeWithText("Mark as unwatched").assertExists()
        compose.onNodeWithText("Mark as watched").assertDoesNotExist()
    }

    @Test fun aNarrowBarKeepsTheFirstButtonsAndPutsTheRestInTheMoreMenu() {
        videosBar(330.dp)

        val shown = buttons().filter { it in order }
        assertTrue(shown.size in 1 until order.size, "some buttons fit, not all: $shown")
        assertEquals(order.take(shown.size), shown, "the first ones stay, in order")
        compose.onNodeWithText("Delete…").assertDoesNotExist()

        compose.onNodeWithText("More actions").performClick()
        compose.waitForIdle()

        order.drop(shown.size).forEach { compose.onNodeWithText(it).assertExists("\"$it\" is in the ⋮ menu") }
    }

    @Test fun aButtonInTheMoreMenuStillWorks() {
        videosBar(330.dp)
        compose.onNodeWithText("More actions").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Delete…").performClick()
        compose.waitForIdle()

        assertEquals(listOf("Clip.mkv"), deleted.single().map { it.name })
    }

    @Test fun theFolderPagesBarPutsItsLastButtonsInTheMoreMenuToo() {
        var asked = false
        compose.setContent {
            Box(Modifier.width(300.dp)) {
                FolderSelectionBar(
                    count = 1, total = 3, onClose = {}, onSelectAll = {},
                    actions = listOf("Play", "Mark as watched", "Mark as unwatched", "Add to folder", "Add to virtual folder")
                        .map { MenuAction(it) },
                    confirm = MenuAction("Take out…") { asked = true },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Take out…").assertDoesNotExist()

        compose.onNodeWithText("More actions").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Take out…").performClick()
        compose.waitForIdle()

        // Take out still asks first.
        compose.onNodeWithText("Take out 1 item?").assertExists()
        assertEquals(false, asked)
    }
}
