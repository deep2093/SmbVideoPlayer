package com.skywing.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.file.Files
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A Virtual folder's page shows what it reads and gathers the ways to add in one menu (M3 review). */
class VirtualSourcesTest {
    @get:Rule val compose = createComposeRule()

    private val folder = Files.createTempDirectory("skywing-virtual-sources")
    private val views = LibraryViews(LibraryViewStore(null), FolderPrefs())
    private lateinit var organizer: Organizer
    private lateinit var library: File

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    /** The real Folders screen with a Virtual folder "Mix" that reads one folder of two videos; [open]: its page, else the list. */
    private fun showMix(open: Boolean = true) {
        library = folder.resolve("Library").toFile().apply { mkdirs() }
        FolderOrganizerStore(folder.resolve("folders.bin")).save(
            OrganizerData(sets = listOf(VirtualSet(id = "mix", name = "Mix", folders = listOf(library.absolutePath)))),
        )
        organizer = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))
        val model = LibraryModel(WindowsMediaIndex(folder.resolve("media-index.bin")))
        model.all = listOf("Ada Moss - one.mp4", "Bea Lund - two.mkv").mapIndexed { i, name ->
            WindowsMediaEntry(File(library, name).absolutePath, "local", "PC", "Library", 1, 1_000L + i)
        }
        val hub = HubState().apply { tab = 1; if (open) setId = "mix" }
        compose.setContent {
            CompositionLocalProvider(LocalLibraryViews provides views) {
                Box(Modifier.size(1100.dp, 700.dp)) {
                    FoldersScreen(model, organizer, hub, emptyMap(), { _, _ -> }, {}, { _, _, _, _ -> }, {}, { _, _ -> })
                }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(if (open) "Ada Moss" else "Mix").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun click(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test fun theVirtualFolderPageListsTheFoldersItReads() {
        showMix()
        assertTrue(shown("Reads from"))
        assertTrue(shown(library.absolutePath), "screen readers hear the folder's whole path")
        assertTrue(shown("Stop reading Library"))
    }

    @Test fun theCrossTakesAFolderOut() {
        showMix()
        click("Stop reading Library")
        assertEquals(emptyList(), organizer.data.sets.first { it.id == "mix" }.folders)
    }

    @Test fun theAddMenuHoldsTheThreeWaysToAdd() {
        showMix()
        assertTrue(!shown("Add or remove files/folders") && !shown("Add SMB directly"), "the old buttons are gone")
        click("Add")
        listOf("Folders to sort by name…", "A folder as it is…", "New folder inside…").forEach { assertTrue(shown(it), "the Add menu has $it") }
    }

    @Test fun theVirtualListAddsANewFolderOrDriveFolders() {
        showMix(open = false)
        click("Add")
        assertTrue(shown("New virtual folder") && shown("Add drive folders"))
    }
}
