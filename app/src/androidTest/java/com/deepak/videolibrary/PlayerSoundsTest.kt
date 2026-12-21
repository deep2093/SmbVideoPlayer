package com.deepak.videolibrary

import androidx.annotation.OptIn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.server.SoundRow
import com.deepak.videolibrary.ui.PlayerTracks
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** "Audio & subtitles" while a smaller copy plays (Phase 5C, D-160): the film's sounds from the server's list. */
@OptIn(UnstableApi::class)
class PlayerSoundsTest {
    @get:Rule val rule = appComposeRule()

    private lateinit var player: ExoPlayer
    private val sounds = listOf(SoundRow("French · AC-3", 1, selected = false), SoundRow("English · AAC", 2, selected = true))
    private val picked = mutableListOf<Int>()

    @After fun release() = InstrumentationRegistry.getInstrumentation().runOnMainSync { player.release() }

    private fun panel(rows: List<SoundRow>, smallerCopy: Boolean = true) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { player = ExoPlayer.Builder(InstrumentationRegistry.getInstrumentation().targetContext).build() }
        rule.setContent {
            VideoLibraryTheme { PlayerTracks(player, smallerCopy, rows, onSound = { picked += it }, onPlace = {}, onPicked = {}, onClose = {}) }
        }
    }

    @Test fun aCopyListsTheFilmsSounds() {
        panel(sounds)
        rule.onNodeWithText("Another sound starts the copy again from here. For subtitles, pick Original under Quality.").assertIsDisplayed()
        rule.onNodeWithText("English · AAC").assertIsDisplayed()
        rule.onNodeWithText("French · AC-3").performClick()
        rule.runOnIdle { assertEquals(listOf(1), picked) }
    }

    /** An older server sends no list; and with one sound there is nothing to pick. */
    @Test fun withoutAChoiceItSaysSo() {
        panel(sounds.take(1))
        rule.onNodeWithText("A smaller copy has the main sound and no subtitles. For the others, pick Original under Quality.").assertIsDisplayed()
        rule.onNodeWithText("French · AC-3").assertDoesNotExist()
    }

    @Test fun theFullFilmShowsItsOwnTracks() {
        panel(sounds, smallerCopy = false)
        rule.onNodeWithText("French · AC-3").assertDoesNotExist()
        rule.onNodeWithText("Another sound starts the copy again from here. For subtitles, pick Original under Quality.").assertDoesNotExist()
    }
}
