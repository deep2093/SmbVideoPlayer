package com.deepak.videolibrary

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.ui.LibraryPlayerControls
import com.deepak.videolibrary.ui.PlayerMenu
import com.deepak.videolibrary.ui.VideoLibraryTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class LibraryPlayerControlsTest {
    @get:Rule val rule = appComposeRule()

    /**
     * D-176. The picture of the first place is slow to come. The finger is elsewhere by then: that place's picture doesn't wait for
     * the first one, and stays when the first one comes after it.
     */
    @Test fun thePictureOverTheSeekBarIsTheNewestPlaces() {
        val slow = CompletableDeferred<Unit>()
        val asked = CopyOnWriteArrayList<Long>()
        fun picture(color: Color) = android.graphics.Bitmap.createBitmap(32, 18, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(color.toArgb()) }
        val stills: suspend (Long) -> android.graphics.Bitmap? = { at ->
            asked += at
            if (asked.size == 1) { slow.await(); picture(Color.Red) } else picture(Color.Green)
        }
        rule.setContent {
            VideoLibraryTheme {
                LibraryPlayerControls(title = "Sample", position = 0, duration = 100_000, isPlaying = true, onBack = {}, onTogglePlayback = {}, onSeek = {}, onOptions = {}, stillAt = stills)
            }
        }
        fun shows(color: Color): Boolean = rule.onRoot().captureToImage().toPixelMap().let { screen ->
            (0 until screen.height step 9).any { y -> (0 until screen.width step 9).any { x -> screen[x, y] == color } }
        }
        val bar = rule.onNodeWithContentDescription("Playback position")
        bar.performTouchInput { down(percentOffset(0.2f, 0.5f)); moveTo(percentOffset(0.3f, 0.5f)) }
        rule.waitUntil("the first place is asked for", 5_000) { asked.isNotEmpty() }
        bar.performTouchInput { moveTo(percentOffset(0.7f, 0.5f)) }
        rule.waitUntil("the next one doesn't wait for it", 5_000) { asked.size >= 2 }
        rule.waitUntil("its picture is there", 5_000) { shows(Color.Green) }
        slow.complete(Unit)
        rule.mainClock.advanceTimeBy(500)
        assertTrue(shows(Color.Green))
        assertFalse("an older place's picture", shows(Color.Red))
        bar.performTouchInput { up() }
        rule.waitUntil("it goes with the finger", 5_000) { !shows(Color.Green) }
    }

    @Test fun transportHasTapAlternativesAndSeekStaysInsideMedia() {
        var toggles = 0
        var seek = -1L
        var next = 0
        var previous = 0
        var options = 0
        rule.setContent {
            VideoLibraryTheme {
                LibraryPlayerControls(
                    title = "Playback test.mp4", position = 25_000, duration = 30_000,
                    isPlaying = true, canNext = true,
                    onBack = {}, onTogglePlayback = { toggles++ }, onSeek = { seek = it },
                    onPrevious = { previous++ }, onNext = { next++ },
                    onOptions = { options++ },
                )
            }
        }
        rule.onNodeWithContentDescription("Pause").performClick()
        rule.runOnIdle { assertEquals(1, toggles) }
        // Quick -10 / +10 taps add up and the player jumps once, shortly after the last tap.
        rule.onNodeWithContentDescription("Forward 10 seconds").performClick()
        rule.waitUntil(3_000) { seek == 30_000L }
        rule.onNodeWithContentDescription("Rewind 10 seconds").performClick()
        rule.onNodeWithContentDescription("Rewind 10 seconds").performClick()
        rule.waitUntil(3_000) { seek == 5_000L }
        rule.onNodeWithContentDescription("Previous video").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Next video").performClick()
        rule.onNodeWithContentDescription("Playback options").performClick()
        rule.onNodeWithContentDescription("Playback position").assertExists()
        rule.runOnIdle {
            assertEquals(0, previous)
            assertEquals(1, next)
            assertEquals(1, options)
        }
    }
    @Test fun unknownLengthDisablesSeekingButKeepsEngineActions() {
        var seeks = 0
        var queue = 0
        rule.setContent {
            VideoLibraryTheme {
                LibraryPlayerControls(title = "Unknown duration", position = 0, duration = 0,
                    isPlaying = false, canPlay = false, onBack = {}, onTogglePlayback = {},
                    onSeek = { seeks++ }, onOptions = {},
                    onQueue = { queue++ })
            }
        }
        rule.onNodeWithContentDescription("Play").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Forward 10 seconds").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Rewind 10 seconds").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Playback queue").performClick()
        rule.runOnIdle { assertEquals(0, seeks); assertEquals(1, queue) }
    }

    /** A film can take seconds to open away from home (Phase 5B): the bar must not look as if it had ended. */
    @Test fun aFilmStillOpeningIsNotShownAtItsEnd() {
        rule.setContent {
            VideoLibraryTheme {
                LibraryPlayerControls(title = "Sample", position = 62_000, duration = 0, isPlaying = true, onBack = {}, onTogglePlayback = {}, onSeek = {}, onOptions = {})
            }
        }
        rule.onNodeWithContentDescription("Playback position").assertRangeInfoEquals(androidx.compose.ui.semantics.ProgressBarRangeInfo(0f, 0f..1f))
    }

    // The owner's design request (2026-12-14): fewer, smaller buttons in the player.
    @Test fun oneVideoShowsACompactPlayer() {
        rule.setContent {
            VideoLibraryTheme {
                LibraryPlayerControls(title = "One video", position = 10_000, duration = 60_000,
                    isPlaying = true, aspectLabel = "Fit", onBack = {}, onTogglePlayback = {},
                    onSeek = {}, onOptions = {}, onRotate = {}, onQueue = {}, onLock = {}, onSmooth = {})
            }
        }
        rule.onNodeWithContentDescription("Previous video").assertDoesNotExist()
        rule.onNodeWithContentDescription("Next video").assertDoesNotExist()
        rule.onNodeWithContentDescription("Picture in picture").assertDoesNotExist()
        listOf("Rotate", "Queue", "Lock").forEach { rule.onNodeWithText(it).assertDoesNotExist() }
        listOf("Rotate screen", "Playback queue", "Lock the screen against touches").forEach { rule.onNodeWithContentDescription(it).assertExists() }
        // The plan keeps a short word on 60 fps, like speed (review finding 3).
        rule.onNodeWithText("60").assertExists()
    }

    /** All of the main player's buttons, on a screen [width] by [height] dp. */
    private fun fullPlayer(width: Int, height: Int, onAspect: () -> Unit = {}) = rule.setContent {
        VideoLibraryTheme {
            Box(Modifier.requiredSize(width.dp, height.dp).testTag("screen")) {
                LibraryPlayerControls(title = "A film with a rather long name that never fits beside the buttons", position = 10_000,
                    duration = 60_000, isPlaying = true, canNext = true, queueLabel = "1 / 5", aspectLabel = "Stretch", speedLabel = "1.25×",
                    onBack = {}, onTogglePlayback = {}, onSeek = {}, onOptions = {}, onAspect = onAspect, onRotate = {},
                    onQueue = {}, onLock = {}, onSmooth = {}, onSpeed = {})
            }
        }
    }

    private fun button(words: String): DpRect = rule.onNodeWithContentDescription(words, substring = true).getUnclippedBoundsInRoot()

    private val top = listOf("Back to library", "Lock the screen", "Playback queue", "Playback options")
    private val bottom = listOf("60 fps smoothing", "Playback speed", "Zoom and aspect ratio", "Rotate screen")

    /** The owner's order (2026-12-21): the least used at the top (lock, queue, menu), the rest at the bottom. */
    @Test fun rarelyUsedButtonsAreAtTheTop() {
        fullPlayer(640, 360)
        val pause = button("Pause")
        top.forEach { assertTrue("$it is above the middle", button(it).bottom <= pause.top) }
        bottom.forEach { assertTrue("$it is under the middle", button(it).top >= pause.bottom) }
        assertEquals(top, top.sortedBy { button(it).left })
        assertEquals(bottom, bottom.sortedBy { button(it).left })
    }

    @Test fun onANarrowPhoneTheTitleHasItsOwnLine() {
        fullPlayer(360, 640)
        val title = rule.onNodeWithText("A film with", substring = true).getUnclippedBoundsInRoot()
        top.forEach { assertTrue("the title is under $it", title.top >= button(it).bottom) }
        assertTrue("the title has the width (${title.right - title.left})", title.right - title.left > 280.dp)
        val screen = rule.onNodeWithTag("screen").getUnclippedBoundsInRoot()
        val all = (top + bottom).map { it to button(it) }
        all.forEach { (name, at) -> assertTrue("$name is on the screen", at.left >= screen.left && at.right <= screen.right) }
        all.forEachIndexed { i, (name, a) ->
            all.drop(i + 1).forEach { (other, b) ->
                assertTrue("$name and $other apart", a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top)
            }
        }
    }

    /** Owner, 2026-12-21: "Instead of fit use crop sign". A screen reader still hears the mode. */
    @Test fun zoomIsASignThatSaysItsMode() {
        var taps = 0
        fullPlayer(640, 360) { taps++ }
        rule.onNodeWithText("Stretch").assertDoesNotExist()
        rule.onNodeWithContentDescription("Zoom and aspect ratio: Stretch").performClick()
        rule.runOnIdle { assertEquals(1, taps) }
    }

    /** Owner, 2026-12-21: "Move subtitle inside 3 dot menu". */
    @Test fun subtitlesAreInTheMenuNotAmongTheButtons() {
        val done = mutableListOf<String>()
        rule.setContent {
            VideoLibraryTheme {
                LibraryPlayerControls(title = "One video", position = 0, duration = 60_000, isPlaying = true, onBack = {}, onTogglePlayback = {}, onSeek = {}, onOptions = {})
                PlayerMenu(onTracks = { done += "tracks" }, onPip = { done += "pip" }, onResetZoom = { done += "zoom" })
            }
        }
        rule.onNodeWithContentDescription("Audio and subtitles").assertDoesNotExist()
        listOf("Audio and subtitles", "Picture in picture", "Reset zoom").forEach { rule.onNodeWithText(it).performClick() }
        rule.runOnIdle { assertEquals(listOf("tracks", "pip", "zoom"), done) }
        listOf("Hold to speed up", "Keep playing in calls", "Show frame rate", "Smooth HDR (test)").forEach { rule.onNodeWithText(it).assertDoesNotExist() }
    }

    @Test fun aQueueShowsPreviousAndNext() {
        rule.setContent {
            VideoLibraryTheme {
                LibraryPlayerControls(title = "Two videos", position = 0, duration = 60_000, isPlaying = true,
                    canNext = true, onBack = {}, onTogglePlayback = {}, onSeek = {}, onOptions = {})
            }
        }
        rule.onNodeWithContentDescription("Previous video").assertExists().assertIsNotEnabled()
        rule.onNodeWithContentDescription("Next video").assertIsEnabled()
    }
}

