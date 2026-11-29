package com.skywing.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.io.File
import java.nio.file.Files
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Files and drives (M3 review): one name for the page, and a folder chosen on Home or Videos is added here at once. */
@OptIn(ExperimentalTestApi::class)
class FilesScreenTest {
    @get:Rule val compose = createComposeRule()

    private val folder = Files.createTempDirectory("skywing-filesscreen")

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    private fun library() = LibraryModel(WindowsMediaIndex(folder.resolve("media-index.bin")))

    private fun store() = LocalFolderStore(folder.resolve("local-folders.json")) { null }

    private val views = LibraryViews(LibraryViewStore(null), FolderPrefs())

    @Test fun theTitleIsTheNavigationsFullName() {
        compose.setContent {
            CompositionLocalProvider(LocalLibraryViews provides views) {
                FilesScreen(library(), { _, _ -> }, {}, folderStore = store())
            }
        }
        compose.onNodeWithText("Files and drives").assertExists()
        compose.onNodeWithText("Files").assertDoesNotExist()
    }

    @Test fun aPendingFolderIsAddedAndScanned() {
        val videos = Files.createDirectories(folder.resolve("Videos"))
        Files.write(videos.resolve("Jane Roe - Scene.mp4"), ByteArray(16))
        val store = store()
        var taken = 0
        compose.setContent {
            CompositionLocalProvider(LocalLibraryViews provides views) {
                FilesScreen(library(), { _, _ -> }, {}, pendingFolder = videos.toString(), onPendingTaken = { taken++ }, folderStore = store)
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("1 videos found", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(store.load().any { it.equals(videos.toString(), ignoreCase = true) }, "the chosen folder is kept")
        assertEquals(1, taken, "the pending folder is taken once")
    }

    @Test fun aFolderOnThisPcCanBeDeletedFromItsMenu() {
        val videos = Files.createDirectories(folder.resolve("Old Videos"))
        val store = store().apply { add(videos.toString()) }
        val deleted = mutableListOf<File>()
        compose.setContent {
            CompositionLocalProvider(LocalLibraryViews provides views) {
                // A stand-in for the Recycle Bin: the folder only goes away.
                FilesScreen(library(), { _, _ -> }, {}, folderStore = store, delete = { files -> deleted += files; files.forEach { it.deleteRecursively() } })
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Options for Old Videos")).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText("Options for Old Videos").performClick()
        compose.onNodeWithText("Remove from SkyWing").assertExists()
        compose.onNodeWithText("Delete folder…").performClick()
        compose.onNodeWithText("“Old Videos” and everything inside it go to the Recycle Bin.").assertExists()
        compose.onNodeWithText("Delete").performClick()

        compose.waitUntil(10_000) { store.load().isEmpty() }
        assertEquals(listOf(videos.toFile()), deleted)
    }

    @Test fun aWholeDriveHasNoDelete() {
        assertTrue(localFolderMenu("D:\\", {}, {}).none { it.label == "Delete folder…" })
        assertEquals(
            listOf("Show in File Explorer", "Remove from SkyWing", "Delete folder…"),
            localFolderMenu("D:\\Videos", {}, {}).map { it.label },
        )
    }

    @Test fun aShareEntryHasOpenRenameAndDelete() {
        assertEquals(listOf("Play", "Rename file…", "Delete…"), shareEntryMenu(directory = false, {}, {}, {}).map { it.label })
        assertEquals(listOf("Open", "Delete folder…"), shareEntryMenu(directory = true, {}, {}, {}).map { it.label })
        assertEquals(listOf("Open"), shareEntryMenu(directory = true, {}, {}, null).map { it.label })
    }
}
