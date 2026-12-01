package com.skywing.desktop

import com.skywing.desktop.automation.LongPathFixture
import com.skywing.desktop.automation.TestMedia
import com.skywing.desktop.playback.EmbeddedMpv
import com.skywing.desktop.playback.ThumbnailExtractor
import java.awt.Canvas
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * M4 item 7 (design 5.8): a video whose full path is over 260 characters scans, plays, gets its picture and keeps its
 * place, on this PC and through the read-only loopback admin share (`\\localhost\C$`). Each test makes its clip under
 * the temp folder with [LongPathFixture] and deletes it again; nothing is written to the share. The layer tests need
 * the pinned libmpv (SKYWING_TEST_MPV=true); playing opens a small window.
 */
class LongPathTest {
    @Test fun shortPathsAreUnchanged() {
        val longest = "C:\\" + "a".repeat(252) + ".mp4"
        assertEquals(259, longest.length)
        for (path in listOf("C:\\Videos\\clip.mp4", "\\\\server\\share\\clip.mp4", longest)) {
            assertEquals(path, LongPaths.native(path))
        }
    }

    @Test fun aLongLocalPathGetsThePrefix() {
        val long = "C:\\" + "folder\\".repeat(40) + "clip.mp4"
        assertEquals("\\\\?\\$long", LongPaths.native(long))
        val exactly260 = "C:\\" + "a".repeat(253) + ".mp4"
        assertEquals("\\\\?\\$exactly260", LongPaths.native(exactly260))
        assertEquals("\\\\?\\$long", LongPaths.native("\\\\?\\$long"), "a path that has the prefix keeps it once")
    }

    @Test fun aLongSharePathGetsTheUncPrefix() {
        val rest = "folder\\".repeat(40) + "clip.mp4"
        assertEquals("\\\\?\\UNC\\server\\share\\$rest", LongPaths.native("\\\\server\\share\\$rest"))
        assertEquals("\\\\?\\UNC\\server\\share\\$rest", LongPaths.native("\\\\?\\UNC\\server\\share\\$rest"))
    }

    @Test(timeout = 180_000)
    fun aLongPathIsScanned() = onBothPaths { clip ->
        val found = runBlocking {
            if (clip.onShare) WindowsShareBrowser().scan(clip.folder, clip.folder).files
            else LocalVideoScanner.scan(listOf(clip.folder.toString())).files
        }
        val video = found.singleOrNull()
        assertNotNull(video, "${clip.form}: the scan found ${found.size} videos")
        assertEquals(clip.video.absolutePath, video.file.absolutePath, "${clip.form}: the path the scan gives")
        assertEquals(clip.video.length(), video.size, "${clip.form}: the size the scan gives")
    }

    @Test(timeout = 180_000)
    fun aLongPathPlays() = onBothPaths { clip ->
        assumeTrue(!GraphicsEnvironment.isHeadless())
        val check = VideoReach().check(clip.video, listOf(clip.video))
        assertTrue(check is PlayCheck.Ready, "${clip.form}: the check before playing says $check")
        withPlayer { player ->
            assertTrue(player.open(clip.video), "${clip.form}: open: ${player.lastError}")
            waitUntilPlaying(player, clip)
            assertEquals(LENGTH.toDouble(), player.playbackDuration()!!, 0.3, "${clip.form}: length")
            // mpv gives back the path it was given; the smoothing check compares it with the prefixed path.
            assertEquals(LongPaths.native(clip.video.absolutePath), player.diagnosticProperty("path"), "${clip.form}: mpv's path")
        }
    }

    @Test(timeout = 180_000)
    fun aLongPathGetsItsPicture() = onBothPaths { clip ->
        try {
            val picture = File(clip.scratch, "${clip.form}.jpg")
            val result = ThumbnailExtractor.extractDetailed(clip.video, picture)
            assertTrue(result.success, "${clip.form}: picture: ${result.reason}")
            assertEquals(480, ImageIO.read(picture).width, "${clip.form}: picture width")
            val length = ThumbnailExtractor.durationSeconds(clip.video)
            assertNotNull(length, "${clip.form}: the length for the card")
            assertEquals(LENGTH.toDouble(), length, 0.3, "${clip.form}: length")
        } finally {
            ThumbnailExtractor.closeIdle()
        }
    }

    @Test(timeout = 180_000)
    fun aLongPathKeepsItsPosition() = onBothPaths { clip ->
        assumeTrue(!GraphicsEnvironment.isHeadless())
        val history = WindowsPlaybackHistoryStore(clip.scratch.toPath().resolve("history-${clip.form}.json")) { null }
        withPlayer { player ->
            assertTrue(player.open(clip.video), "${clip.form}: open: ${player.lastError}")
            waitUntilPlaying(player, clip)
            assertTrue(player.seekAbsolute(6.0))
            waitFor("${clip.form}: the seek to 6 s") { (player.playbackPosition() ?: 0.0) in 5.8..8.5 }
            val position = player.playbackPosition()!!
            history.saveProgress(clip.video, position, player.playbackDuration()!!)
            val record = history.load().single()
            assertEquals(ShareHosts.canonical(clip.video.absolutePath), record.path, "${clip.form}: the path the history keeps")
            assertEquals(position, record.position, 0.01, "${clip.form}: the position the history keeps")

            // Played again, it goes back there, as Resume does: open, then seek to the kept position.
            assertTrue(player.stop())
            waitFor("${clip.form}: the player to become idle") { player.diagnosticProperty("idle-active") == "yes" }
            assertTrue(player.open(File(record.path)), "${clip.form}: open again: ${player.lastError}")
            waitUntilPlaying(player, clip)
            assertTrue(player.seekAbsolute(record.position))
            waitFor("${clip.form}: the resume at ${record.position} s") {
                (player.playbackPosition() ?: 0.0) in record.position - 0.3..record.position + 2.5
            }
        }
    }

    /** A 300+ character copy of the clip: [folder] holds only it; [scratch] is a short folder for the test's own files. */
    private class LongClip(val video: File, val folder: Path, val scratch: File, val onShare: Boolean) {
        val form: String get() = if (onShare) "share path" else "local path"
    }

    /**
     * Runs [check] on a clip at a path of 300+ characters on this PC, then on the same file through the loopback admin
     * share. Without that share only the local path is checked, and the test says so as skipped.
     */
    private fun onBothPaths(check: (LongClip) -> Unit) {
        assumeTrue(System.getenv("SKYWING_TEST_MPV") == "true")
        val root = Files.createTempDirectory("skywing-long-path-")
        try {
            val scratch = Files.createDirectories(root.resolve("scratch")).toFile()
            val clip = TestMedia.encode(scratch, TestMedia.MP4_H264.copy(seconds = LENGTH))
            val folder = root.resolve("deep")
            val local = LongPathFixture.make(folder, clip.toPath(), minLength = 300).toFile()
            assertTrue(local.absolutePath.length >= 300, "the local path has ${local.absolutePath.length} characters")
            check(LongClip(local, folder, scratch, onShare = false))

            val share = LongPathFixture.loopback(local.absolutePath)?.let(::File)
            assumeTrue("The loopback admin share is not reachable, so only the local path was checked", share?.isFile == true)
            assertTrue(share!!.absolutePath.length >= 300, "the share path has ${share.absolutePath.length} characters")
            check(LongClip(share, Paths.get(LongPathFixture.loopback(folder.toString())!!), scratch, onShare = true))
        } finally {
            LongPathFixture.delete(root)
        }
    }

    private fun waitUntilPlaying(player: EmbeddedMpv, clip: LongClip) =
        waitFor("${clip.form} (${clip.video.absolutePath.length} characters) to start playing") {
            (player.playbackPosition() ?: 0.0) > 0.3
        }

    private fun withPlayer(block: (EmbeddedMpv) -> Unit) {
        val player = EmbeddedMpv()
        lateinit var frame: Frame
        lateinit var canvas: Canvas
        SwingUtilities.invokeAndWait {
            frame = Frame("SkyWing long path test")
            canvas = Canvas()
            frame.add(canvas)
            frame.setSize(480, 300)
            frame.isVisible = true
        }
        try {
            waitFor("the video surface") { canvas.isDisplayable }
            var attached = false
            SwingUtilities.invokeAndWait { attached = player.attach(canvas) }
            assertTrue(attached, "attach failed: ${player.lastError}")
            block(player)
        } finally {
            player.close()
            SwingUtilities.invokeAndWait { frame.dispose() }
        }
    }

    private fun waitFor(what: String, timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (System.nanoTime() < deadline) {
            if (condition()) return
            Thread.sleep(50)
        }
        fail("Timed out waiting for $what")
    }

    private companion object {
        const val LENGTH = 10
    }
}
