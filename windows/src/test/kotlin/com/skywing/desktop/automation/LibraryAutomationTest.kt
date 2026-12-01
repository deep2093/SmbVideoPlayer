package com.skywing.desktop.automation

import org.junit.AfterClass
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.prefs.Preferences
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The library in the packaged SkyWing, on temporary folders and isolated data: scanning, search, thumbnail caching,
 * files that disappear, and recovery from damaged settings and a damaged library index. The user's registry
 * preferences and %LOCALAPPDATA%\SkyWing are compared before and after to prove they are not touched.
 */
class LibraryAutomationTest {
    @Before
    fun requireOptIn() {
        assumeTrue("Set SKYWING_TEST_AUTOMATION=true to run UI automation", System.getenv("SKYWING_TEST_AUTOMATION") == "true")
    }

    @Test
    fun scansAFolderSearchesCachesThumbnailsAndDropsRemovedFiles() {
        val realBefore = AutomationIsolation.realUserState()
        val thumbnailFoldersBefore = AutomationIsolation.thumbnailPlayerFolders()
        lateinit var library: File
        val first = SkyWingTestApp.launch("library") { root, dir -> library = seedLibrary(root, dir) }
        // The data stays for a relaunch; delete it whatever happens, even when a step fails.
        try {
            try {
                first.activate("Videos", PlayerControls.TAB)
                first.find("2 of 2 videos", PlayerControls.LABEL, timeoutMs = 30_000)
                assertTrue(first.isAbsent("notes", PlayerControls.BUTTON), "a text file is not listed as a video")

                // Search is a button that opens the box (owner, 2026-11-30, canvas board 3).
                first.activate("Search videos", PlayerControls.BUTTON)
                first.typeInto("Search videos", "vp9")
                first.find("1 of 2 videos", PlayerControls.LABEL)
                first.waitUntil("only the VP9 clip to be listed") { s ->
                    s.nodes.any { ControlQuery.matches(it, "clip-vp9", PlayerControls.BUTTON) } &&
                        s.nodes.none { ControlQuery.matches(it, "clip-h264", PlayerControls.BUTTON) }
                }
                first.typeInto("Search videos", "", erase = 3)
                first.find("2 of 2 videos", PlayerControls.LABEL)

                val thumbs = first.dataDir.resolve("LocalAppData/SkyWing/library/thumbs").toFile()
                first.waitUntil("a cached thumbnail for each video", timeoutMs = 60_000) { thumbs.jpegs().size == 2 }
            } finally {
                first.close(keepData = true)
            }
            assertEquals(true, first.exitedGracefully)
            // SkyWing closed while its thumbnail players waited idle; their image folders go with it.
            assertEquals(emptySet(), AutomationIsolation.thumbnailPlayerFolders() - thumbnailFoldersBefore, "thumbnail players' folders left in the temp folder")
            val cached = first.dataDir.resolve("LocalAppData/SkyWing/library/thumbs").toFile().jpegs()

            assertTrue(File(library, "clip-h264.mp4").delete(), "remove one video from the folder")
            SkyWingTestApp.launch("library-relaunch", dataDir = first.dataDir).use { app ->
                app.activate("Videos", PlayerControls.TAB)
                app.find("1 of 1 videos", PlayerControls.LABEL, timeoutMs = 30_000)
                app.find("clip-vp9", PlayerControls.BUTTON)
                assertTrue(app.isAbsent("clip-h264", PlayerControls.BUTTON), "a removed file leaves the library")
                val again = app.dataDir.resolve("LocalAppData/SkyWing/library/thumbs").toFile().jpegs()
                assertTrue(again.isNotEmpty() && again.all { it in cached }, "cached thumbnails are reused, not made again: $cached -> $again")
                app.close()
                assertEquals(true, app.exitedGracefully)
            }
        } finally {
            first.close()
        }
        assertEquals(realBefore, AutomationIsolation.realUserState(), "the user's registry preferences and SkyWing data were not touched")
    }

    @Test
    fun damagedSettingsAndADamagedLibraryIndexDoNotStopSkyWing() {
        val realBefore = AutomationIsolation.realUserState()
        SkyWingTestApp.launch("damaged-settings") { root, dir ->
            seedLibrary(root, dir)
            root.node("com/skywing/desktop/playback").apply {
                put("smoothing", "NOT-A-MODE"); put("motion.vrr", "maybe"); put("motion.lowerAutomatically", "sometimes")
                put("motion.1080-sdr.stop", "many"); put("motion.1080-sdr.quality", "")
            }
            root.node("com/skywing/desktop/playback-history").apply {
                put("count", "999"); put("path.0", ""); put("position.0", "x"); put("duration.0", "-1")
            }
            root.node("com/skywing/desktop/smb-share-profiles").apply { put("count", "-4"); put("name.0", "") }
            val index = dir.resolve("LocalAppData/SkyWing/library").also { Files.createDirectories(it) }
            Files.write(index.resolve("media-index.bin"), ByteArray(4096) { (it * 7).toByte() })
        }.use { app ->
            assertTrue(app.find("Home", PlayerControls.TAB).selected, "SkyWing opens normally")
            app.activate("Videos", PlayerControls.TAB)
            app.find("2 of 2 videos", PlayerControls.LABEL, timeoutMs = 30_000)
            app.activate("Play all", PlayerControls.BUTTON)
            val player = PlayerControls(app)
            player.waitAdvancing("a video despite damaged settings")
            player.waitButton("Smoothing: Off")
            app.close()
            assertEquals(true, app.exitedGracefully)
        }
        assertEquals(realBefore, AutomationIsolation.realUserState(), "the user's registry preferences and SkyWing data were not touched")
    }

    private fun seedLibrary(root: Preferences, dir: Path): File {
        val library = dir.resolve("Library").toFile().apply { mkdirs() }
        mp4.copyTo(File(library, mp4.name))
        mkv.copyTo(File(library, mkv.name))
        File(library, "notes.txt").writeText("not a video")
        root.node("com/skywing/desktop/local-library-folders").apply { putInt("count", 1); put("folder.0", library.absolutePath) }
        return library
    }

    private fun File.jpegs(): Set<String> = listFiles { f -> f.extension == "jpg" }?.map { it.name }?.toSet().orEmpty()

    companion object {
        private lateinit var media: File
        private lateinit var mp4: File
        private lateinit var mkv: File

        @BeforeClass @JvmStatic
        fun generateMedia() {
            if (System.getenv("SKYWING_TEST_AUTOMATION") != "true") return
            media = Files.createTempDirectory("skywing-e2e-library-").toFile()
            mp4 = TestMedia.encode(media, TestMedia.MP4_H264.copy(seconds = 20))
            mkv = TestMedia.encode(media, TestMedia.MKV_VP9.copy(seconds = 20))
        }

        @AfterClass @JvmStatic
        fun deleteMedia() {
            if (::media.isInitialized) media.deleteRecursively()
        }
    }
}
