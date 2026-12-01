package com.skywing.desktop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import com.skywing.desktop.artwork.ArtworkKeys
import com.skywing.desktop.artwork.ArtworkMode
import com.skywing.desktop.artwork.ArtworkPreferences
import com.skywing.desktop.artwork.ArtworkRepository
import com.skywing.desktop.artwork.PortraitLookup
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.prefs.Preferences
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Surface
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Small batch, Reset SkyWing (owner, 2026-12-01): "popup should come with 2 options want to reset all kind of artworks,
 * custome photos, thumbnails ... and other option is full reset which clear everything so user have to setup app from
 * scratch". Unit tests run with file-backed preferences and their own LOCALAPPDATA, so nothing here reaches real data.
 */
class SkyWingResetTest {
    @get:Rule val compose = createComposeRule()

    private val folders = listOf("artwork/a.jpg", "library/media-index.bin", "library/thumbs/t.jpg", "motion-scripts/s.vpy",
        "playback-logs/l.csv", "browser/chromium.bin")

    /** A data folder and a settings tree like SkyWing's, in a temporary place. */
    private fun <T> withData(block: (root: File, prefs: Preferences) -> T): T {
        val root = Files.createTempDirectory("skywing-reset").toFile()
        val prefs = Preferences.userRoot().node("com/skywing/test-reset-" + System.nanoTime())
        try {
            folders.forEach { File(root, it).apply { parentFile.mkdirs(); writeText("x") } }
            prefs.node("appearance").put("theme", "ink")
            prefs.node("smb-share-profiles").put("count", "1")
            prefs.flush()
            return block(root, prefs)
        } finally {
            if (Preferences.userRoot().nodeExists(prefs.absolutePath())) prefs.removeNode()
            root.deleteRecursively()
        }
    }

    @Test fun everythingDeletesTheDataAndSettingsButKeepsTheBrowserDownload() = withData { root, prefs ->
        val path = prefs.absolutePath()
        assertEquals(emptyList(), SkyWingReset.everything(root, prefs))
        assertFalse(Preferences.userRoot().nodeExists(path), "every setting is gone")
        listOf("artwork", "library", "motion-scripts", "playback-logs").forEach { assertFalse(File(root, it).exists(), "$it is gone") }
        assertTrue(File(root, "browser/chromium.bin").isFile, "the browser download stays")
    }

    @Test fun everythingReportsWhatItCouldNotDelete() = withData { root, prefs ->
        // A file another program holds open can't be deleted on Windows.
        FileInputStream(File(root, "library/media-index.bin")).use {
            assertEquals(listOf("library"), SkyWingReset.everything(root, prefs))
        }
        assertFalse(File(root, "artwork").exists())
    }

    @Test fun aResetIsDoneAtTheNextStartBeforeAnythingOpensItsData() = withData { root, prefs ->
        assertFalse(SkyWingReset.finishPending(root, prefs), "nothing asked: nothing happens")
        assertTrue(File(root, "library/media-index.bin").isFile)
        SkyWingReset.markPending(root)
        assertTrue(SkyWingReset.finishPending(root, prefs))
        assertFalse(File(root, "library").exists())
        assertTrue(File(root, "browser/chromium.bin").isFile)
        assertFalse(SkyWingReset.finishPending(root, prefs), "done once")
    }

    // Review 2026-12-01: the old SkyWing may still be letting go of its files when the new one starts deleting.
    @Test fun aResetWaitsBrieflyForFilesTheOldSkyWingStillHolds() = withData { root, prefs ->
        SkyWingReset.markPending(root)
        val held = FileInputStream(File(root, "library/media-index.bin"))
        thread { Thread.sleep(1_500); held.close() }
        assertTrue(SkyWingReset.finishPending(root, prefs))
        assertFalse(File(root, "library").exists(), "deleted once the file was let go")
    }

    // Review 2026-12-01: a lookup that is only told to stop can still write a portrait after Reset pictures cleared them.
    @Test fun stoppingALookupWaitsUntilItHasEnded() = runBlocking {
        val root = Files.createTempDirectory("skywing-art")
        val node = Preferences.userRoot().node("com/skywing/desktop/test-artwork-" + System.nanoTime())
        try {
            val repo = ArtworkRepository(root, ArtworkPreferences(node))
            repo.updateSettings { it.copy(enabled = true, adultConsent = true) }
            val lookup = PortraitLookup(repo)
            val started = CountDownLatch(1)
            val ended = AtomicBoolean(false)
            lookup.start(forced = true) {
                started.countDown()
                Thread.sleep(300)
                ended.set(true)
                emptyList()
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            lookup.stop()
            assertTrue(ended.get(), "stop returns only once the lookup has ended")
        } finally {
            node.removeNode()
            root.toFile().deleteRecursively()
        }
    }

    @Test fun theRestartIsSkyWingItselfNeverADevelopmentJava() {
        val app = "C:\\Program Files\\SkyWing\\SkyWing.exe"
        assertEquals(listOf(app), SkyWingReset.relaunchCommand(app))
        assertNull(SkyWingReset.relaunchCommand("C:\\jdk\\bin\\java.exe"))
        assertNull(SkyWingReset.relaunchCommand("C:\\jdk\\bin\\javaw.exe"))
        assertNull(SkyWingReset.relaunchCommand(null))
    }

    @Test fun picturesClearsEveryArtworkRowAndKeepsTheSettings() = runBlocking {
        val root = Files.createTempDirectory("skywing-art")
        val node = Preferences.userRoot().node("com/skywing/desktop/test-artwork-" + System.nanoTime())
        try {
            val repo = ArtworkRepository(root, ArtworkPreferences(node))
            repo.updateSettings { it.copy(collageTiles = 6) }
            val settings = repo.settings
            val picture = Surface.makeRasterN32Premul(120, 90).makeImageSnapshot()
            val chosen = ArtworkKeys.virtualFolder("a folder")
            val video = "video:C:/v/one.mp4"
            repo.saveImage(chosen, ArtworkMode.CUSTOM, picture, manual = true)
            repo.saveImage(video, ArtworkMode.CUSTOM, picture, manual = true)
            SkyWingReset.pictures(repo, PortraitLookup(repo))
            assertNull(repo.row(chosen))
            assertNull(repo.row(video))
            assertEquals(settings, repo.settings)
        } finally {
            node.removeNode()
            root.toFile().deleteRecursively()
        }
    }

    @Test fun resetWaitsForAChoice() {
        var picked: String? = null
        compose.setContent { ResetDialog(onDismiss = {}, onPictures = { picked = "pictures" }, onEverything = { picked = "everything" }) }
        compose.onNodeWithText("Your video files are never touched. This can't be undone.").assertExists()
        compose.onNodeWithText("Reset").assertIsNotEnabled()
        compose.onNodeWithText("Reset pictures").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Reset").assertIsEnabled()
        compose.onNodeWithText("Reset everything").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Reset").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals("everything", picked)
    }
}
