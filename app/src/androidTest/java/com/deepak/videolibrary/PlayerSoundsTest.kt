package com.deepak.videolibrary

import androidx.annotation.OptIn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.AssetDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.server.SoundPlace
import com.deepak.videolibrary.server.SoundRow
import com.deepak.videolibrary.server.pickedSubtitle
import com.deepak.videolibrary.ui.PlayerTracks
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** "Audio & subtitles" while a smaller copy plays (Phase 5C, D-160): the film's sounds from the server's list. */
@OptIn(UnstableApi::class)
class PlayerSoundsTest {
    @get:Rule val rule = appComposeRule()

    private lateinit var player: ExoPlayer
    private val sounds = listOf(SoundRow("French · AC-3", 1, selected = false), SoundRow("English · AAC", 2, selected = true))
    private val picked = mutableListOf<Int>()
    private val places = mutableListOf<SoundPlace>()

    @After fun release() = InstrumentationRegistry.getInstrumentation().runOnMainSync { player.release() }

    private fun panel(rows: List<SoundRow>, smallerCopy: Boolean = true) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { player = ExoPlayer.Builder(InstrumentationRegistry.getInstrumentation().targetContext).build() }
        rule.setContent {
            VideoLibraryTheme { PlayerTracks(player, smallerCopy, rows, onSound = { picked += it }, onPlace = { places += it }, onPicked = {}, onClose = {}) }
        }
    }

    @Test fun aCopyListsTheFilmsSounds() {
        panel(sounds)
        rule.onNodeWithText("Another sound starts the copy again from here. For subtitles, pick Original under Quality.").assertIsDisplayed()
        rule.onNodeWithText("English · AAC").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithText("French · AC-3").assertIsNotSelected()
        rule.onNodeWithText("French · AC-3").performClick()
        rule.runOnIdle { assertEquals(listOf(1), picked) }
    }

    /** An older server sends no list; and with one sound there is nothing to pick. */
    @Test fun withoutAChoiceItSaysSo() {
        panel(sounds.take(1))
        rule.onNodeWithText("A smaller copy has the main sound and no subtitles. For the others, pick Original under Quality.").assertIsDisplayed()
        rule.onNodeWithText("French · AC-3").assertDoesNotExist()
    }

    /** The clip has French, English and German; the player takes English. */
    private fun openTheClip(clip: String = "Sample-three-sounds.mp4", subtitle: String? = null) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguage("en").setPreferredTextLanguage(subtitle).build()
            player.setMediaSource(ProgressiveMediaSource.Factory({ AssetDataSource(InstrumentationRegistry.getInstrumentation().context) })
                .createMediaSource(MediaItem.fromUri("asset:///sounds/$clip")))
            player.prepare()
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("English · AAC · mono").fetchSemanticsNodes().isNotEmpty() }
    }

    /** A copy's own sound says nothing about the film's: a tap on it must not take the place of an earlier pick. */
    @Test fun aCopysOwnSoundIsNoPick() {
        panel(emptyList())
        openTheClip()
        rule.onNodeWithText("English · AAC · mono").performClick()
        rule.runOnIdle { assertEquals(emptyList<SoundPlace>(), places) }
    }

    private fun isOn(words: String) = rule.waitUntil(5_000) { runCatching { rule.onNodeWithText(words).assertIsSelected() }.isSuccess }

    /** D-209: the subtitle that comes on by itself, French here, is nobody's pick before it is tapped, though it has the tick. "Off" is a pick, too. */
    @Test fun aTapMakesASubtitleAPick() {
        panel(emptyList(), smallerCopy = false)
        openTheClip("Sample-two-subtitles.mkv", subtitle = "fr")
        isOn("French")
        rule.runOnIdle { assertNull(player.pickedSubtitle()) }
        rule.onNodeWithText("French").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(SoundPlace(0, of = 2), player.pickedSubtitle()) }
        rule.onNodeWithText("Off").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(SoundPlace(-1, of = 2), player.pickedSubtitle()) }
        rule.onNodeWithText("English").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(SoundPlace(1, of = 2), player.pickedSubtitle()) }
    }

    /** The clip has a French and an English subtitle, and none is on by itself (the owner, 2026-12-22). */
    @Test fun theSubtitleThatIsOnHasTheTickAndOffWhenNoneIs() {
        panel(emptyList(), smallerCopy = false)
        openTheClip("Sample-two-subtitles.mkv")
        isOn("Off")
        rule.onNodeWithText("French").performScrollTo().assertIsNotSelected().performClick()
        isOn("French")
        rule.onNodeWithText("English").assertIsNotSelected()
        fun left(words: String) = rule.onNodeWithText(words, useUnmergedTree = true).getUnclippedBoundsInRoot().left
        assertEquals("a short word stands under the others", left("French"), left("Off"))
        rule.onNodeWithText("Off").assertIsNotSelected().performScrollTo().performClick()
        isOn("Off")
        rule.onNodeWithText("French").assertIsNotSelected()
    }

    /** A copy has no subtitles, so none is on. */
    @Test fun inACopyOffHasTheTick() {
        panel(sounds)
        rule.onNodeWithText("Off").assertIsSelected()
    }

    @Test fun theFullFilmShowsItsOwnTracks() {
        panel(sounds, smallerCopy = false)
        openTheClip()
        rule.onNodeWithText("English · AAC · mono").assertIsSelected()
        rule.onNodeWithText("French · AAC · mono").assertIsNotSelected()
        // The file has French first.
        fun top(words: String) = rule.onNodeWithText(words).getUnclippedBoundsInRoot().top
        assertTrue(top("English · AAC · mono") < top("French · AAC · mono") && top("French · AAC · mono") < top("German · AAC · mono"))
        rule.onNodeWithText("German · AAC · mono").performClick()
        rule.runOnIdle { assertEquals("its place in the file", listOf(SoundPlace(2, of = 3)), places) }
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithText("German · AAC · mono").assertIsSelected() }.isSuccess }
        rule.onNodeWithText("French · AC-3").assertDoesNotExist()
        rule.onNodeWithText("Another sound starts the copy again from here. For subtitles, pick Original under Quality.").assertDoesNotExist()
    }
}
