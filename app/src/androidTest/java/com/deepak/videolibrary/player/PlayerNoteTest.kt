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
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.appComposeRule
import com.deepak.videolibrary.ui.LibraryPlayerControls
import com.deepak.videolibrary.ui.PLAYER_NOTE_TAG
import com.deepak.videolibrary.ui.PlayerControlPlaces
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
 * with the largest letters, beside a camera hole. It lies between the player's controls: under the top bar, else just
 * above the timeline. It goes by itself after about four seconds, TalkBack reads it out, and the small floating window
 * has none.
 */
class PlayerNoteTest {
    @get:Rule val rule = appComposeRule()

    private companion object {
        /** A made-up film's name, long enough to fill its line. */
        const val FILM = "A made-up film with a name long enough to fill its line"
    }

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
                    // No controls have been laid out here: the note takes their usual places.
                    PlayerNoteLayer(text, WindowInsets(left = case.left, top = case.top, right = case.right), PlayerControlPlaces())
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

    /** One thing of the player's controls: what a screen reader calls it, or its words, and where it lies. */
    private class Thing(val name: String, val at: androidx.compose.ui.geometry.Rect)

    private val middleButtons = setOf("Previous video", "Rewind 10 seconds", "Pause", "Forward 10 seconds", "Next video")
    private val topBar = setOf("Back to library", "Lock the screen against touches", "Playback queue", "Playback options", FILM, "2 / 5")

    /**
     * With the player's controls on the screen the note covers none of them: no button, not the title, not the
     * timeline. It lies under the top bar, or just above the timeline. Only where neither place is high enough for it
     * does it lie under the top bar over what is below, and those cases are told in Android's log with what they
     * cover. The top bar and the title are covered only by a note that is too high to lie under them in full.
     */
    @Test fun theNoteCoversNoButtonNotTheTitleAndNotTheTimeline() {
        var case by mutableStateOf(cases.first())
        var text by mutableStateOf(texts.first())
        val places = PlayerControlPlaces()
        rule.setContent {
            VideoLibraryTheme {
                OnScreen(case.size, case.letters) {
                    Box(Modifier.fillMaxSize().testTag("controls")) {
                        LibraryPlayerControls(
                            title = FILM, position = 62_000, duration = 5_400_000, isPlaying = true,
                            canPrevious = true, canNext = true, queueLabel = "2 / 5", aspectLabel = "Fit",
                            onBack = {}, onTogglePlayback = {}, onSeek = {}, onOptions = {}, onAspect = {}, onRotate = {}, onQueue = {},
                            smoothOn = true, onSmooth = {}, speedLabel = "1x", onSpeed = {}, onLock = {}, places = places,
                            // The made-up screen's own camera hole, for the controls as for the note: not the emulator's bars.
                            insets = WindowInsets(left = case.left, top = case.top, right = case.right),
                        )
                    }
                    PlayerNoteLayer(text, WindowInsets(left = case.left, top = case.top, right = case.right), places)
                }
            }
        }
        // Every case is looked at, and what is wrong in any of them is told together at the end.
        val wrong = mutableListOf<String>()
        fun check(message: String, right: Boolean) { if (!right) wrong += message }
        val overTheMiddle = linkedSetOf<String>()
        val overTheTimeline = linkedSetOf<String>()
        val overTheTop = linkedSetOf<String>()
        val aboveTheTimeline = linkedSetOf<String>()
        for (c in cases) for (t in texts) {
            rule.runOnIdle { case = c; text = t }
            rule.waitForIdle()
            val what = "${c.name}: \"$t\""
            val noteNode = rule.onNodeWithTag(PLAYER_NOTE_TAG).fetchSemanticsNode()
            val note = noteNode.boundsInRoot
            // The made-up screen has its own measure of a point: the room is counted in that.
            val room = with(noteNode.layoutInfo.density) { 8.dp.toPx() }
            // The top bar's lower edge lies 8 dp under its buttons' faces, which is what the test can see of it.
            val slack = with(noteNode.layoutInfo.density) { 10.dp.toPx() }
            val edge = with(noteNode.layoutInfo.density) { 12.dp.toPx() }
            val screen = rule.onNodeWithTag("screen").fetchSemanticsNode().boundsInRoot
            val things = rule.onAllNodes(hasAnyAncestor(hasTestTag("controls"))).fetchSemanticsNodes().mapNotNull { node ->
                val name = node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
                    ?: node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
                name?.let { Thing(it, node.boundsInRoot) }
            }
            // Every button, the title and the timeline are there to be told apart.
            for (name in middleButtons + topBar + "Playback position") check("$what: \"$name\" is on the screen", things.any { it.name == name })
            if ((middleButtons + topBar).any { name -> things.none { it.name == name } }) continue
            val topEnd = things.filter { it.name in topBar }.maxOf { it.at.bottom }
            val middleFrom = things.filter { it.name in middleButtons }.minOf { it.at.top }
            val middleTo = things.filter { it.name in middleButtons }.maxOf { it.at.bottom }
            val bottomFrom = things.filter { it.name !in topBar && it.name !in middleButtons }.minOf { it.at.top }
            val covered = things.filter { it.at.overlaps(note) }
            val high = note.height + 2 * room
            if (covered.isEmpty()) {
                // A free place: under the top bar, or between the middle buttons and the timeline.
                val under = note.top >= topEnd && note.bottom <= middleFrom
                val above = note.top >= middleTo && note.bottom <= bottomFrom
                check("$what: the note at ${note.top} to ${note.bottom} lies in neither place", under || above)
                if (above) aboveTheTimeline += c.name
                // Under the top bar comes first where it clearly fits.
                if (high + slack <= middleFrom - topEnd) check("$what: it fits under the top bar and is not there", under)
            } else {
                // No free place: neither place could hold it.
                check("$what: it would have fitted under the top bar ($high into ${middleFrom - topEnd})", high > middleFrom - topEnd - slack)
                check("$what: it would have fitted above the timeline ($high into ${bottomFrom - middleTo})", high > bottomFrom - middleTo - slack)
                overTheMiddle += c.name
                if (covered.any { it.name !in middleButtons && it.name !in topBar }) overTheTimeline += c.name
                if (covered.none { it.name in topBar }) {
                    // It begins right under the top bar and covers what is below.
                    check("$what: it begins at ${note.top}, the top bar ends at $topEnd", note.top >= topEnd && note.top <= topEnd + room + slack)
                } else {
                    // Only a note that is too high to lie under the top bar in full reaches over it: it ends at the screen's lower edge.
                    check("$what: the note covers ${covered.map { it.name }} and ends at ${note.bottom} of ${screen.bottom}", note.bottom >= screen.bottom - edge - slack)
                    overTheTop += c.name
                }
            }
        }
        android.util.Log.i("PlayerNoteTest", "above the timeline (${aboveTheTimeline.size} of ${cases.size} cases): $aboveTheTimeline")
        android.util.Log.i("PlayerNoteTest", "no free place, under the top bar over the middle buttons (${overTheMiddle.size} of ${cases.size} cases): $overTheMiddle")
        android.util.Log.i("PlayerNoteTest", "of those, over the timeline too (${overTheTimeline.size}): $overTheTimeline")
        android.util.Log.i("PlayerNoteTest", "of those, too high to lie under the top bar, over it (${overTheTop.size}): $overTheTop")
        // On the screens the player is mostly watched on, with letters of the usual size, there is always a free place.
        for (name in listOf("phone upright", "phone sideways", "tablet", "tablet upright")) {
            check("$name, letters x1.0 has no free place", overTheMiddle.none { it == "$name, letters x1.0" })
        }
        // And with the usual letters nothing ever lies over the top bar.
        check("over the top bar with the usual letters: $overTheTop", overTheTop.none { "letters x1.0" in it })
        assertTrue("${wrong.size} wrong, the first of them: ${wrong.take(8).joinToString(" || ")}", wrong.isEmpty())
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
