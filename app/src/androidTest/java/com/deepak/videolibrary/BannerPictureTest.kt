package com.deepak.videolibrary

import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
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
}
