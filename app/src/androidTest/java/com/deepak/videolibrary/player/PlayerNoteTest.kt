package com.deepak.videolibrary.player

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.appComposeRule
import com.deepak.videolibrary.ui.PLAYER_NOTE_TAG
import com.deepak.videolibrary.ui.PlayerNoteHost
import com.deepak.videolibrary.ui.PlayerNoteLayer
import com.deepak.videolibrary.ui.PlayerNoteState
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The player's own short note over the picture. It wraps and is never cut: upright and sideways, on a narrow screen,
 * with the largest letters, beside a camera hole. It goes by itself after about four seconds, TalkBack reads it out,
 * and the small floating window has none.
 */
class PlayerNoteTest {
    @get:Rule val rule = appComposeRule()

    private class Case(val name: String, val size: DpSize, val letters: Float, val left: Dp = 0.dp, val top: Dp = 0.dp, val right: Dp = 0.dp)

    private val sizes = listOf(
        "narrow phone upright" to DpSize(320.dp, 640.dp), "narrow phone sideways" to DpSize(640.dp, 320.dp),
        "phone upright" to DpSize(412.dp, 915.dp), "phone sideways" to DpSize(915.dp, 412.dp),
        "tablet" to DpSize(1280.dp, 800.dp), "tablet upright" to DpSize(800.dp, 1280.dp),
    )
    private val cases = sizes.flatMap { (name, size) ->
        listOf(1f, 2f).flatMap { letters ->
            listOf(
                Case("$name, letters x$letters", size, letters),
                Case("$name, letters x$letters, a camera hole on the left", size, letters, left = 48.dp),
                Case("$name, letters x$letters, a camera hole on the right", size, letters, right = 48.dp),
                Case("$name, letters x$letters, a camera hole at the top", size, letters, top = 48.dp),
            )
        }
    }

    /** The texts the player shows this way: the two about HDR, and the longest of those about what the smoothing does by itself. */
    private val texts = NoSixty.values().map { it.note } + "GPU smoothing could not keep up even at 720p; switched to the CPU engine"

    /**
     * [content] on a screen of [size], made small enough to fit this one; the tag "screen" is all of it. Only laid out,
     * not drawn: drawing at a size that is not the emulator's own brings GitHub's Android 15 emulator down.
     */
    @Composable
    private fun OnScreen(size: DpSize, letters: Float, content: @Composable () -> Unit) {
        val device = Configuration(LocalConfiguration.current).apply {
            screenWidthDp = size.width.value.toInt()
            screenHeightDp = size.height.value.toInt()
            smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
            orientation = if (screenWidthDp > screenHeightDp) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            fontScale = letters
        }
        DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
            CompositionLocalProvider(
                LocalConfiguration provides device,
                LocalDensity provides Density(LocalDensity.current.density, fontScale = letters),
            ) {
                Box(Modifier.fillMaxSize().testTag("screen").drawWithContent { }) { content() }
            }
        }
    }

    @Test fun theWholeNoteIsOnTheScreenInEverySizeWithTheLargestLettersAndBesideACameraHole() {
        var case by mutableStateOf(cases.first())
        var text by mutableStateOf(texts.first())
        rule.setContent {
            VideoLibraryTheme {
                OnScreen(case.size, case.letters) {
                    PlayerNoteLayer(text, WindowInsets(left = case.left, top = case.top, right = case.right))
                }
            }
        }
        for (c in cases) for (t in texts) {
            rule.runOnIdle { case = c; text = t }
            rule.waitForIdle()
            val what = "${c.name}: \"$t\""
            val screen = rule.onNodeWithTag("screen").getUnclippedBoundsInRoot()
            val note = rule.onNodeWithTag(PLAYER_NOTE_TAG).getUnclippedBoundsInRoot()
            // Inside the screen, clear of the camera hole, with a little room at every edge.
            assertTrue("$what: left ${note.left}", note.left >= screen.left + c.left + 8.dp)
            assertTrue("$what: right ${note.right} of ${screen.right}", note.right <= screen.right - c.right - 8.dp)
            assertTrue("$what: top ${note.top}", note.top >= screen.top + c.top + 8.dp)
            assertTrue("$what: bottom ${note.bottom} of ${screen.bottom}", note.bottom <= screen.bottom - 8.dp)
            // In the upper half: over the picture, above the row of buttons at the bottom.
            assertTrue("$what: its middle ${(note.top + note.bottom) / 2} of ${screen.bottom}", (note.top + note.bottom) / 2 < (screen.top + screen.bottom) / 2)
            // Every letter is laid out, on as many lines as it takes: nothing cut, no dots at the end.
            val node = rule.onNodeWithTag(PLAYER_NOTE_TAG).fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            val layout = layouts.single()
            assertEquals(what, t, layout.layoutInput.text.text)
            val sizes = "laid out ${layout.size}, ${layout.lineCount} lines of ${layout.multiParagraph.height} high, the note ${node.size}"
            // Not too high for its note, and no line wider than it. (A one-line text is laid out for reading aloud at
            // the full width it might have had, so that width says nothing; its lines do.)
            assertFalse("$what: the text is too high: $sizes", layout.didOverflowHeight)
            for (line in 0 until layout.lineCount) {
                val wide = layout.getLineRight(line) - layout.getLineLeft(line)
                // One point of the screen for the rounding of a line's two ends.
                assertTrue("$what: line $line is $wide wide: $sizes", wide <= node.size.width + 1)
            }
            assertEquals("$what: the last line ends before the text does", t.length, layout.getLineEnd(layout.lineCount - 1))
            for (line in 0 until layout.lineCount) assertFalse("$what: line $line is cut short", layout.isLineEllipsized(line))
            assertTrue("$what: the text is taller than its note", layout.size.height <= node.size.height && layout.size.width <= node.size.width)
        }
    }

    /** TalkBack reads a note out when it comes, without the listener having to find it. */
    @Test fun talkBackReadsItOut() {
        rule.setContent { VideoLibraryTheme { PlayerNoteLayer(NoSixty.HDR.note, WindowInsets(0.dp)) } }
        val node = rule.onNodeWithTag(PLAYER_NOTE_TAG).fetchSemanticsNode()
        assertEquals(LiveRegionMode.Polite, node.config.getOrNull(SemanticsProperties.LiveRegion))
        assertEquals(NoSixty.HDR.note, node.config.getOrNull(SemanticsProperties.Text)?.single()?.text)
    }

    @Test fun itGoesByItselfAfterAboutFourSeconds() {
        val state = PlayerNoteState()
        rule.mainClock.autoAdvance = false
        rule.setContent { VideoLibraryTheme { PlayerNoteHost(state, floating = false, insets = WindowInsets(0.dp)) } }
        rule.runOnUiThread { state.show(NoSixty.DOLBY_VISION.note) }
        rule.mainClock.advanceTimeBy(3_500)
        assertEquals(1, rule.onAllNodes(androidx.compose.ui.test.hasTestTag(PLAYER_NOTE_TAG)).fetchSemanticsNodes().size)
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(0, rule.onAllNodes(androidx.compose.ui.test.hasTestTag(PLAYER_NOTE_TAG)).fetchSemanticsNodes().size)
        assertNull(state.text)
    }

    /** A second tap while the note is there starts its time anew. */
    @Test fun shownAgainItStaysItsFullTimeAgain() {
        val state = PlayerNoteState()
        rule.mainClock.autoAdvance = false
        rule.setContent { VideoLibraryTheme { PlayerNoteHost(state, floating = false, insets = WindowInsets(0.dp)) } }
        rule.runOnUiThread { state.show(NoSixty.HDR.note) }
        rule.mainClock.advanceTimeBy(3_000)
        rule.runOnUiThread { state.show(NoSixty.HDR.note) }
        rule.mainClock.advanceTimeBy(3_000)
        assertEquals(NoSixty.HDR.note, state.text)
        rule.mainClock.advanceTimeBy(1_500)
        assertNull(state.text)
    }

    /** The small floating window shows no note; it still ends after its time. */
    @Test fun theSmallFloatingWindowHasNone() {
        val state = PlayerNoteState()
        rule.mainClock.autoAdvance = false
        rule.setContent { VideoLibraryTheme { PlayerNoteHost(state, floating = true, insets = WindowInsets(0.dp)) } }
        rule.runOnUiThread { state.show(NoSixty.HDR.note) }
        rule.mainClock.advanceTimeBy(500)
        assertEquals(0, rule.onAllNodes(androidx.compose.ui.test.hasTestTag(PLAYER_NOTE_TAG)).fetchSemanticsNodes().size)
        rule.mainClock.advanceTimeBy(4_500)
        assertNull(state.text)
    }
}
