package com.skywing.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.skywing.desktop.network.DriveActions
import com.skywing.desktop.network.DriveForget
import com.skywing.desktop.network.DriveStatus
import com.skywing.desktop.network.Remembered
import com.skywing.desktop.network.WINDOWS_SIGN_IN
import com.skywing.desktop.network.connectedVia
import java.io.File
import java.nio.file.Files
import java.util.prefs.Preferences
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking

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

    /** The saved drives in a unique test node; the stores in the temporary folder; Windows never called. */
    private val nodeName = "test-files-screen-" + System.nanoTime()
    private val profiles = WindowsShareProfileStore(nodeName)

    @AfterTest fun dropTestDrives() {
        val parent = Preferences.userNodeForPackage(WindowsShareProfileStore::class.java)
        if (parent.nodeExists(nodeName)) parent.node(nodeName).removeNode()
        parent.flush()
    }

    private fun drives(library: LibraryModel, scan: suspend (String, String, Set<String>) -> String? = { _, _, _ -> null }) = DriveActions(
        profiles = profiles,
        forget = DriveForget(
            index = library.store,
            history = WindowsPlaybackHistoryStore(folder.resolve("history.json"), legacy = { null }),
            watched = WindowsWatchedStore(folder.resolve("watched.json")),
            news = NewVideoStore(folder.resolve("new-videos.json")),
            lengths = VideoLengthStore(folder.resolve("lengths.json")),
            thumbnails = { it.size }, artwork = { 0 }, clearArtwork = {}, matchFolders = { emptyList() },
            folders = { true }, views = {}, profiles = profiles, signOut = { _, _ -> },
        ),
        remember = { _, _, _ -> Remembered.Saved },
        scan = scan,
    )

    /** Files and drives on its Network shares part, with [found] as the letters Windows maps. */
    private fun networkPage(found: List<Pair<Char, String>> = emptyList(), library: LibraryModel = library(), drives: DriveActions = drives(library)) {
        compose.setContent {
            CompositionLocalProvider(LocalLibraryViews provides views) {
                FilesScreen(library, { _, _ -> }, {}, folderStore = store(), drives = drives, foundOnThisPc = { found })
            }
        }
        compose.onNodeWithText("Network shares").performClick()
    }

    // Fix round 1, finding 2: the one-at-a-time state outlives the page, and the page reads the drives when a change ends.
    @Test fun thePageSeesADriveChangeThatFinishedWhileAway() {
        val library = library()
        val scanning = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val drives = drives(library) { _, _, _ ->
            scanning.complete(Unit)
            release.await()
            null
        }
        // An add started on an earlier visit to the page, still scanning the share.
        val adding = CoroutineScope(Dispatchers.IO).async {
            drives.add(WindowsShareProfile("USB", """\\192.0.2.250\USB""", "", SignInKind.PASSWORD), null, null, playing = null)
        }
        runBlocking { scanning.await() }
        networkPage(library = library, drives = drives)

        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Adding USB…")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("USB")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Remove").assertIsNotEnabled()
        compose.onNodeWithText("Add network drive").assertIsNotEnabled()

        release.complete(Unit)
        assertEquals("USB was added.", runBlocking { adding.await() })
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Remove") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }

        // A remove that ends while the page shows: its row goes without the page starting again.
        assertEquals("USB was removed.", runBlocking { drives.remove("USB", playing = null) })
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("USB")).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun theNetworkPageHasAnAddButtonAndNoBoxes() {
        networkPage()

        compose.onNodeWithText("Add network drive").assertExists()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("No network drives yet.", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        // The three unlabelled boxes of before, and their Open share and Save, are gone.
        compose.onNodeWithText("Name (for example Home server)").assertDoesNotExist()
        compose.onNodeWithText("\\\\server\\share").assertDoesNotExist()
        compose.onNodeWithText("Other addresses, e.g. 192.0.2.249").assertDoesNotExist()
        compose.onNodeWithText("Open share").assertDoesNotExist()
    }

    @Test fun aSavedDriveHasItsFourButtons() {
        profiles.save(WindowsShareProfile("USB", """\\192.0.2.250\USB""", "", SignInKind.PASSWORD))
        networkPage()

        compose.waitUntil(10_000) { compose.onAllNodes(hasText("USB")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("""\\192.0.2.250\USB""").assertExists()
        listOf("Open", "Edit", "Check connection", "Remove").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText(WINDOWS_SIGN_IN).assertDoesNotExist()
    }

    @Test fun aWindowsSignInDriveSaysSo() {
        profiles.save(WindowsShareProfile("Media", """\\198.51.100.5\Media""", ""))
        networkPage()

        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Media")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Uses this PC's Windows sign-in").assertExists()
    }

    @Test fun aLetterWindowsMapsIsFoundOnThisPc() {
        profiles.save(WindowsShareProfile("Media", """\\198.51.100.5\Media""", ""))
        networkPage(found = listOf('Y' to """\\192.0.2.250\USB""", 'Z' to """\\198.51.100.5\Media"""))

        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Found on this PC")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("""Y: on \\192.0.2.250\USB""").assertExists()
        compose.onNodeWithText("Add Y:").assertExists()
        compose.onNodeWithText("Add Z:").assertDoesNotExist()
    }

    // Task 10: the reconnect at start writes the rows' status before the page is ever opened; the page reads it.
    @Test fun aStatusFromTheReconnectShowsOnTheDrivesRow() {
        profiles.save(WindowsShareProfile("USB", """\\192.0.2.250\USB""", "", SignInKind.PASSWORD))
        val library = library()
        val drives = drives(library)
        drives.showStatus("USB", DriveStatus(true, connectedVia("192.0.2.250", "Ethernet")))
        networkPage(library = library, drives = drives)

        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Connected via 192.0.2.250 · Ethernet")).fetchSemanticsNodes().isNotEmpty() }
        // One that comes while the page shows replaces it.
        drives.showStatus("USB", DriveStatus(false, "Not connected"))
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Not connected")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Connected via 192.0.2.250 · Ethernet").assertDoesNotExist()
    }

    @Test fun aShareEntryHasOpenRenameAndDelete() {
        assertEquals(listOf("Play", "Rename file…", "Delete…"), shareEntryMenu(directory = false, {}, {}, {}).map { it.label })
        assertEquals(listOf("Open", "Delete folder…"), shareEntryMenu(directory = true, {}, {}, {}).map { it.label })
        assertEquals(listOf("Open"), shareEntryMenu(directory = true, {}, {}, null).map { it.label })
    }
}
