package com.deepak.videolibrary

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.deepak.videolibrary.ui.VlcTracks
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The sounds and subtitles of .wmv films have the main player's tick at the one that is on (the owner, 2026-12-22). */
class VlcTracksTest {
    @get:Rule val rule = appComposeRule()

    @Test fun theOneThatIsOnHasTheTick() {
        val picked = mutableListOf<Int>()
        val tracks = listOf(1 to "Track 1 - [French]", 2 to "Track 2 - [English]", -1 to "Disable")
        rule.setContent { VideoLibraryTheme { Column { VlcTracks("Subtitle", tracks, on = -1) { picked += it } } } }
        rule.onNodeWithText("Subtitle: Disable").assertIsSelected()
        rule.onNodeWithText("Subtitle: Track 2 - [English]").assertIsNotSelected().performClick()
        rule.onNodeWithText("Subtitle: Track 1 - [French]").assertIsNotSelected()
        rule.runOnIdle { assertEquals(listOf(2), picked) }
    }
}
