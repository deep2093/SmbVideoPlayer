package com.deepak.videolibrary.server

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.AssetDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import com.skywing.api.PlaybackSound
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The full film's sounds and the server's list of them (Phase 5C, D-160). The clip: French (the file's default), English, German. */
@OptIn(UnstableApi::class)
class SoundOnScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var player: ExoPlayer? = null

    @After fun release() = instrumentation.runOnMainSync { player?.release() }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    /** As the player screen: English first, and [pick] taken up as soon as the film's sounds are known. */
    private fun open(pick: () -> SoundPlace?): ExoPlayer = onMain {
        ExoPlayer.Builder(instrumentation.targetContext).setMediaSourceFactory(ProgressiveMediaSource.Factory({ AssetDataSource(instrumentation.context) })).build().also {
            player = it
            it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setPreferredAudioLanguage("en").build()
            it.addListener(object : Player.Listener { override fun onTracksChanged(tracks: Tracks) = it.keepSound(pick()) })
            it.setMediaItem(MediaItem.fromUri("asset:///sounds/Sample-three-sounds.mp4"))
            it.prepare()
        }
    }

    private fun Player.until(place: Int) {
        val end = System.currentTimeMillis() + 10_000
        while (onMain { playbackState != Player.STATE_READY || soundOnScreen(currentTracks)?.place != place }) {
            check(System.currentTimeMillis() < end) { "The sound is ${onMain { soundOnScreen(currentTracks) }}, not $place" }
            Thread.sleep(30)
        }
    }

    @Test fun soundsAreMatchedByPlace() {
        val player = open { null }
        player.until(1)
        val onScreen = onMain { soundOnScreen(player.currentTracks) }
        assertEquals(SoundPlace(1, of = 3), onScreen)
        assertEquals(2, listOf(PlaybackSound(1), PlaybackSound(2), PlaybackSound(3)).numberAt(onScreen))
    }

    @Test fun differentNumbersMatchNothing() {
        val player = open { SoundPlace(0, of = 2) }
        player.until(1)
        assertNull("nothing plays yet", soundOnScreen(Tracks.EMPTY))
    }

    /** 720p in French, then Original: French goes on (the owner, 2026-12-22: the sound went back to the first one). */
    @Test fun theOriginalKeepsThePickedSound() = open { SoundPlace(0, of = 3) }.until(0)

    /** Then another sound picked in the player's own list: it must not jump back. */
    @Test fun aLaterPickHolds() {
        var pick = SoundPlace(0, of = 3)
        val player = open { pick }
        player.until(0)
        onMain {
            pick = SoundPlace(2, of = 3)
            val third = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }[2]
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(third.mediaTrackGroup, 0)).build()
        }
        player.until(2)
        Thread.sleep(300)
        assertEquals(SoundPlace(2, of = 3), onMain { soundOnScreen(player.currentTracks) })
    }
}
