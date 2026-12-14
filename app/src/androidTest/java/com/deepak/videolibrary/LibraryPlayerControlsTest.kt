package com.deepak.videolibrary

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.deepak.videolibrary.ui.LibraryPlayerControls
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LibraryPlayerControlsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun transportHasTapAlternativesAndSeekStaysInsideMedia() {
        var toggles = 0
        var seek = -1L
        var next = 0
        var previous = 0
        var tracks = 0
        var options = 0
        rule.setContent {
            VideoLibraryTheme {
                LibraryPlayerControls(
                    title = "Playback test.mp4", position = 25_000, duration = 30_000,
                    isPlaying = true, canNext = true,
                    onBack = {}, onTogglePlayback = { toggles++ }, onSeek = { seek = it },
                    onPrevious = { previous++ }, onNext = { next++ },
                    onTracks = { tracks++ }, onOptions = { options++ },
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
        rule.onNodeWithContentDescription("Audio and subtitles").performClick()
        rule.onNodeWithContentDescription("Playback options").performClick()
        rule.onNodeWithContentDescription("Playback position").assertExists()
        rule.runOnIdle {
            assertEquals(0, previous)
            assertEquals(1, next)
            assertEquals(1, tracks)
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
                    onSeek = { seeks++ }, onTracks = {}, onOptions = {},
                    onQueue = { queue++ })
            }
        }
        rule.onNodeWithContentDescription("Play").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Forward 10 seconds").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Rewind 10 seconds").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Playback queue").performClick()
        rule.runOnIdle { assertEquals(0, seeks); assertEquals(1, queue) }
    }

    // The owner's design request (2026-12-14): fewer, smaller buttons in the player.
    @Test fun oneVideoShowsACompactPlayer() {
        rule.setContent {
            VideoLibraryTheme {
                LibraryPlayerControls(title = "One video", position = 10_000, duration = 60_000,
                    isPlaying = true, aspectLabel = "Fit", onBack = {}, onTogglePlayback = {},
                    onSeek = {}, onTracks = {}, onOptions = {}, onRotate = {}, onQueue = {}, onLock = {}, onSmooth = {})
            }
        }
        rule.onNodeWithContentDescription("Previous video").assertDoesNotExist()
        rule.onNodeWithContentDescription("Next video").assertDoesNotExist()
        rule.onNodeWithContentDescription("Picture in picture").assertDoesNotExist()
        listOf("Rotate", "Queue", "Lock").forEach { rule.onNodeWithText(it).assertDoesNotExist() }
        listOf("Rotate screen", "Playback queue", "Lock the screen against touches").forEach { rule.onNodeWithContentDescription(it).assertExists() }
        rule.onNodeWithText("Fit").assertExists()
        // The plan keeps a short word on 60 fps, like speed (review finding 3).
        rule.onNodeWithText("60").assertExists()
    }

    @Test fun aQueueShowsPreviousAndNext() {
        rule.setContent {
            VideoLibraryTheme {
                LibraryPlayerControls(title = "Two videos", position = 0, duration = 60_000, isPlaying = true,
                    canNext = true, onBack = {}, onTogglePlayback = {}, onSeek = {}, onTracks = {}, onOptions = {})
            }
        }
        rule.onNodeWithContentDescription("Previous video").assertExists().assertIsNotEnabled()
        rule.onNodeWithContentDescription("Next video").assertIsEnabled()
    }
}

