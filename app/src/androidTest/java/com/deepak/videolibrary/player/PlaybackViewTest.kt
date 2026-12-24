package com.deepak.videolibrary.player

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the main player draws subtitles (D-179): looked at as a picture, over a film that is all green. */
@OptIn(UnstableApi::class)
class PlaybackViewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** The screen of a phone, whatever this device has: how many dots the edge is wide depends on it. */
    private val phone = instrumentation.targetContext.run { createConfigurationContext(Configuration(resources.configuration).apply { densityDpi = 420 }) }
    private val captions = "accessibility_captioning_"
    private val asFound = listOf("enabled", "preset", "foreground_color", "background_color").associateWith { shell("settings get secure $captions$it").trim() }

    @After
    fun captionsAreAsFound() {
        for ((name, value) in asFound) shell(if (value == "null") "settings delete secure $captions$name" else "settings put secure $captions$name $value")
    }

    @Test
    fun theWordsHaveNoBoxBehindThemAndADarkEdge() {
        shell("settings put secure ${captions}enabled 0")
        val words = drawn("Where are you going?")

        assertTrue("the film shows between the letters, on ${words.share(FILM)} of their place", words.share(FILM) > .3f)
        assertTrue("white letters", words.share(Color.WHITE) > .05f)
        assertTrue("with a dark edge", words.share(Color.BLACK) > .05f)
        assertEquals("letters that touch the film, so that they would be lost on a bright one", 0, words.whiteBesideTheFilm())
    }

    @Test
    fun captionsSetUpInAndroidKeepTheirOwnLook() {
        shell("settings put secure ${captions}preset -1")
        shell("settings put secure ${captions}foreground_color ${Color.YELLOW}")
        shell("settings put secure ${captions}background_color ${Color.BLUE}")
        shell("settings put secure ${captions}enabled 1")
        val words = drawn("Where are you going?")

        assertTrue("yellow letters", words.share(Color.YELLOW) > .05f)
        assertTrue("on the blue box", words.share(Color.BLUE) > .4f)
    }

    @Test
    fun aBoxTheFileAsksForStays() {
        val sign = SpannableString("A sign on the wall").apply { setSpan(BackgroundColorSpan(Color.RED), 0, length, 0) }

        assertTrue(drawn(sign).share(Color.RED) > .4f)
    }

    /** [text] as the player's view draws it. */
    private fun drawn(text: CharSequence): Drawn {
        val picture = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888).apply { eraseColor(FILM) }
        instrumentation.runOnMainSync {
            val view = playbackView(phone)
            view.measure(View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 1280, 720)
            val subtitles = checkNotNull(view.subtitleView)
            subtitles.setCues(listOf(Cue.Builder().setText(text).build()))
            subtitles.draw(Canvas(picture))
        }
        return Drawn(picture)
    }

    /** What was drawn, and the place it takes: the smallest box around all that isn't film. */
    private class Drawn(private val picture: Bitmap) {
        private val changed = (0 until picture.height).flatMap { y -> (0 until picture.width).filter { x -> picture.getPixel(x, y) != FILM }.map { x -> x to y } }
        private val across = changed.minOf { it.first }..changed.maxOf { it.first }
        private val down = changed.minOf { it.second }..changed.maxOf { it.second }

        fun share(color: Int): Float =
            down.sumOf { y -> across.count { x -> picture.getPixel(x, y) == color } }.toFloat() / (down.count() * across.count())

        fun whiteBesideTheFilm(): Int = changed.count { (x, y) ->
            picture.getPixel(x, y) == Color.WHITE &&
                listOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1).any { (a, b) -> a in 0 until picture.width && b in 0 until picture.height && picture.getPixel(a, b) == FILM }
        }
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes().decodeToString() }

    private companion object {
        const val FILM = Color.GREEN
    }
}
