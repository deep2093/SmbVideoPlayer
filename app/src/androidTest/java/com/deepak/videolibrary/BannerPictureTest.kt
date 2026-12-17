package com.deepak.videolibrary

import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.IntSize
import com.deepak.videolibrary.ui.BannerFocus
import com.deepak.videolibrary.ui.BannerGuides
import com.deepak.videolibrary.ui.BannerFace
import com.deepak.videolibrary.ui.BannerEditor
import com.deepak.videolibrary.ui.BannerPlacement
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.ui.BannerPicture
import com.deepak.videolibrary.ui.VideoLibraryTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

/** The Videos banner's picture (owner, 2026-12-16: "high quality banner"): the small one at once, then the sharp one. */
class BannerPictureTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var dir: File

    @Before fun open() {
        dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "banner-picture-${System.nanoTime()}").apply { mkdirs() }
    }

    @After fun close() {
        dir.deleteRecursively()
    }

    /** A made-up picture of one colour. */
    private fun picture(name: String, color: Int, width: Int): File = File(dir, name).also { file ->
        val bitmap = Bitmap.createBitmap(width, width * 9 / 16, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
    }

    /** The strongest of the three colours in the middle of the banner's picture; "none" while there is no picture. */
    private fun shown(): String {
        val pixels = rule.onNodeWithTag("picture").captureToImage().toPixelMap()
        val colour: Color = pixels[pixels.width / 2, pixels.height / 2]
        return when {
            colour.red > 0.8f && colour.green < 0.2f && colour.blue < 0.2f -> "red"
            colour.green > 0.8f && colour.red < 0.2f && colour.blue < 0.2f -> "green"
            colour.blue > 0.8f && colour.red < 0.2f && colour.green < 0.2f -> "blue"
            else -> "none"
        }
    }

    private fun waitFor(colour: String) = rule.waitUntil(5_000) { shown() == colour }

    private val size = Modifier.size(160.dp, 90.dp).testTag("picture")

    @Test fun theSmallPictureShowsAtOnceAndTheSharpOneTakesItsPlace() {
        val small = picture("small.jpg", android.graphics.Color.RED, 480)
        val sharp = picture("sharp.jpg", android.graphics.Color.BLUE, 1920)
        val answer = CompletableDeferred<File?>()
        rule.setContent { VideoLibraryTheme { BannerPicture(small, largeOf = { answer.await() }, modifier = size) } }
        waitFor("red")
        answer.complete(sharp)
        waitFor("blue")
    }

    /** A tall frame with a coloured upper band and green in the middle. */
    private fun bandedPicture(name: String, width: Int, top: Int, frames: Int = 1): File = File(dir, name).also { file ->
        val height = width * 2
        val bitmap = Bitmap.createBitmap(width, height * frames, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.GREEN)
        val paint = android.graphics.Paint().apply { color = top }
        val canvas = android.graphics.Canvas(bitmap)
        repeat(frames) { frame ->
            val y = (frame * height).toFloat()
            canvas.drawRect(0f, y, width.toFloat(), y + height * 0.375f, paint)
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
    }

    @Test fun cropSurvivesTheSharpPictureAndRecenteringDoesNotReloadIt() {
        val small = bandedPicture("small.jpg", 160, android.graphics.Color.RED)
        val sharp = bandedPicture("sharp.jpg", 640, android.graphics.Color.BLUE)
        val answer = CompletableDeferred<File?>()
        var requests = 0
        var alignment by mutableStateOf<Alignment>(Alignment.Center)
        rule.setContent {
            VideoLibraryTheme {
                BannerPicture(small, largeOf = {
                    requests++
                    answer.await()
                }, modifier = size, alignment = alignment)
            }
        }
        waitFor("green")
        rule.runOnIdle { alignment = BiasAlignment(0f, -0.6f) }
        waitFor("red")
        answer.complete(sharp)
        waitFor("blue")
        rule.runOnIdle { alignment = Alignment.Center }
        waitFor("green")
        rule.runOnIdle { assertEquals(1, requests) }
    }

    @Test fun aStripIsCroppedInsideEachFrame() {
        val strip = bandedPicture("movie.strip2.jpg", 160, android.graphics.Color.RED, frames = 2)
        checkMovingCover(strip)
    }

    @Test fun aGifFollowsTheCropWhilePlaying() {
        // Two 4 × 8 frames. Both have a red top and green middle. The last pixel changes colour.
        val data = "R0lGODlhBAAIAPEAAP8AAAD/AAAA/wAAACH5BAAZAAAALAAAAAAEAAgAAAIZBEEQBEEQBEEQDMMwDMMw" +
            "DMMwDMMwDMMwBQAh+QQAGQAAACwAAAAABAAIAAACGQRBEARBEARBEAzDMAzDMAzDMAzDMAzDUAUAOw=="
        val gif = File(dir, "movie.gif").apply { writeBytes(java.util.Base64.getDecoder().decode(data)) }
        checkMovingCover(gif)
    }

    private fun checkMovingCover(file: File) {
        var alignment by mutableStateOf<Alignment>(Alignment.TopCenter)
        rule.setContent { VideoLibraryTheme { BannerPicture(file, largeOf = { null }, modifier = size, alignment = alignment) } }
        waitFor("red")
        rule.runOnIdle { alignment = Alignment.Center }
        waitFor("green")
    }

    @Test fun withoutASharpOneTheSmallPictureStays() {
        val small = picture("small.jpg", android.graphics.Color.RED, 480)
        val broken = File(dir, "broken.jpg").apply { writeText("not a picture") }
        var answer by mutableStateOf<File?>(null)
        rule.setContent { VideoLibraryTheme { BannerPicture(small, largeOf = { answer }, askAgain = answer, modifier = size) } }
        waitFor("red")
        answer = broken
        rule.waitForIdle()
        Thread.sleep(500) // time for the decoder to try it
        assertEquals("red", shown())
    }

    @Test fun anotherPictureIsNeverCoveredByTheSharpOneOfTheLast() {
        val first = picture("first.jpg", android.graphics.Color.RED, 480)
        val sharp = picture("sharp.jpg", android.graphics.Color.BLUE, 1920)
        val second = picture("second.jpg", android.graphics.Color.GREEN, 480)
        var small by mutableStateOf(first)
        rule.setContent { VideoLibraryTheme { BannerPicture(small, largeOf = { if (it == first) sharp else null }, modifier = size) } }
        waitFor("blue")
        small = second // a cover chosen by hand meanwhile
        waitFor("green")
    }

    @Test fun itAsksAgainWhenTheServerComesIntoReach() {
        val small = picture("small.jpg", android.graphics.Color.RED, 480)
        val sharp = picture("sharp.jpg", android.graphics.Color.BLUE, 1920)
        var connected by mutableStateOf(false)
        rule.setContent {
            VideoLibraryTheme { BannerPicture(small, largeOf = { if (connected) sharp else null }, askAgain = connected, modifier = size) }
        }
        waitFor("red")
        connected = true
        waitFor("blue")
    }

    @Test fun choosingAThumbnailKeepsTheTwoDraftsSeparateAndHonoursTheTitleSwitch() {
        val cover = bandedPicture("art.jpg", 160, android.graphics.Color.RED)
        val other = bandedPicture("thumbnail.jpg", 160, android.graphics.Color.BLUE)
        var answer: Triple<Boolean, BannerPlacement, Boolean>? = null
        rule.setContent {
            VideoLibraryTheme {
                BannerEditor(
                    cover, other, IntSize(1600, 700), "Film", false, false,
                    BannerPlacement(y = 20), BannerPlacement(y = 60), {},
                ) { alternate, crop, text -> answer = Triple(alternate, crop, text) }
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("+20%").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Use thumbnail").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("+60%").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Title and details").performScrollTo().performClick()
        rule.onNodeWithText("Save").performClick()
        rule.runOnIdle { assertEquals(Triple(true, BannerPlacement(y = 60), true), answer) }
    }

    @Test fun cannotSaveAnUnreadableAlternativePicture() {
        val cover = bandedPicture("art.jpg", 160, android.graphics.Color.RED)
        val other = File(dir, "invalid.jpg").apply { writeText("unreadable") }
        rule.setContent {
            VideoLibraryTheme {
                BannerEditor(
                    cover, other, IntSize(1600, 700), "Film", true, false,
                    BannerPlacement(), BannerPlacement(), {},
                ) { _, _, _ -> error("Invalid image saved") }
            }
        }
        rule.onNodeWithText("Use thumbnail").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Picture unavailable", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onNodeWithText("Use thumbnail").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("banner position")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun autoFramingCanBeCentredThenReturnedToAutomaticBeforeSaving() {
        val image = picture("banner.jpg", android.graphics.Color.GREEN, 640)
        val focus = BannerFocus(640, 360, listOf(BannerFace(0.37f, 0.168f, 0.55f, 0.468f)))
        val guides = BannerGuides(1691f, 797f, 98f, 34f, true, true, false, true, 1f, null)
        var answer: BannerPlacement? = null
        rule.setContent {
            VideoLibraryTheme {
                BannerEditor(
                    image, null, IntSize(2960, 1396), "Film", true, false,
                    BannerPlacement(), BannerPlacement(), {}, guides, focus,
                ) { _, crop, _ -> answer = crop }
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Automatic · Faces").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Center picture").performScrollTo().performClick()
        rule.onNodeWithText("Manual position").assertExists()
        rule.onNodeWithText("Centered").assertExists()
        rule.onNodeWithText("Reset to automatic").performScrollTo().performClick()
        rule.onNodeWithText("Automatic · Faces").assertExists()
        rule.onNodeWithText("Save").performClick()
        rule.runOnIdle { assertEquals(BannerPlacement(), answer) }
    }
}
