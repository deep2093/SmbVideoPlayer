package com.deepak.videolibrary.server

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.AssetDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.test.platform.app.InstrumentationRegistry
import com.skywing.api.PlaybackSound
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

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

    private val film = "Films/one.mkv"
    private val copy = PlannedStream(StreamPlan.Converted("https://server.test/720p".toHttpUrl(), "720p"), null, null, null)

    /** The clip with a French and an English subtitle, of which French comes on by itself, as one that the file marks as its default does. */
    private fun openWithSubtitles(picks: SoundPicks): ExoPlayer = onMain {
        player?.release()
        ExoPlayer.Builder(instrumentation.targetContext).setMediaSourceFactory(ProgressiveMediaSource.Factory({ AssetDataSource(instrumentation.context) })).build().also {
            player = it
            it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setPreferredTextLanguage("fr").build()
            it.addListener(object : Player.Listener { override fun onTracksChanged(tracks: Tracks) = picks.takeUp(film, it) })
            it.setMediaItem(MediaItem.fromUri("asset:///sounds/Sample-two-subtitles.mkv"))
            it.prepare()
        }
    }

    private fun Player.untilSubtitle(place: Int) {
        val end = System.currentTimeMillis() + 10_000
        while (onMain { subtitleOnScreen(currentTracks)?.place != place }) {
            check(System.currentTimeMillis() < end) { "The subtitle is ${onMain { subtitleOnScreen(currentTracks) }}, not $place" }
            Thread.sleep(30)
        }
        Thread.sleep(200)
        assertEquals(SoundPlace(place, of = 2), onMain { subtitleOnScreen(currentTracks) })
    }

    private fun Player.tap(place: Int) = onMain { keepSubtitle(SoundPlace(place, of = 2)) }

    /** Picked in the second before a smaller size came on the screen, for one: the film starts again for it, and must have it. */
    @Test fun aNewPlayerKeepsTheSubtitle() {
        val picks = SoundPicks()
        openWithSubtitles(picks).untilSubtitle(0)
        player!!.tap(1)
        player!!.untilSubtitle(1)
        onMain { picks.handOver(film, null, player!!.currentTracks) }
        openWithSubtitles(picks).untilSubtitle(1)
        player!!.tap(-1)
        player!!.untilSubtitle(-1)
        player!!.tap(0)
        player!!.untilSubtitle(0)
    }

    @Test fun offStaysOffInANewPlayer() {
        val picks = SoundPicks()
        openWithSubtitles(picks).untilSubtitle(0)
        player!!.tap(-1)
        player!!.untilSubtitle(-1)
        onMain { picks.handOver(film, null, player!!.currentTracks) }
        openWithSubtitles(picks).untilSubtitle(-1)
    }

    /** A copy has none, which says nothing about the film. */
    @Test fun overACopyTheSubtitleIsKept() {
        val picks = SoundPicks()
        openWithSubtitles(picks).untilSubtitle(0)
        player!!.tap(1)
        player!!.untilSubtitle(1)
        onMain { picks.handOver(film, null, player!!.currentTracks) }
        picks.handOver(film, copy, Tracks.EMPTY)
        assertEquals(SoundPlace(1, of = 2), picks.subtitleOf(film))
        openWithSubtitles(picks).untilSubtitle(1)
        assertNull("told once", picks.subtitleOf(film))
    }

    private fun track(type: String, id: Int) = TrackGroup(Format.Builder().setId(id).setSampleMimeType(type).setWidth(1280).setHeight(720).setChannelCount(2).setSampleRate(48_000).build())
    private val picture = track(MimeTypes.VIDEO_H264, 0)
    private val sound = track(MimeTypes.AUDIO_AAC, 1)
    private val second = track(MimeTypes.AUDIO_AAC, 2)
    private val unheardOf = track("audio/unheard-of", 3)

    /** On the player's own thread, as the film's source asks. */
    private fun ExoPlayer.goesOnWith(sound: SoundPlace?, subtitle: SoundPlace?, vararg tracks: TrackGroup): Boolean {
        val asked = onMain { goesOnInItsFile(sound, subtitle) }
        val answer = CompletableFuture<Boolean>()
        Handler(playbackLooper).post { answer.complete(asked(TrackGroupArray(*tracks))) }
        return answer.get(5, TimeUnit.SECONDS)
    }

    /** What is asked before a film goes on in its own file. */
    @Test fun aFilmGoesOnInItsFileOnlyAsItWas() {
        val player = openWithSubtitles(SoundPicks())
        fun goesOn(place: SoundPlace?, vararg tracks: TrackGroup) = player.goesOnWith(place, null, *tracks)
        assertTrue(goesOn(SoundPlace(1, of = 2), picture, sound, second))
        assertFalse("other sounds than the server says", goesOn(SoundPlace(1, of = 3), picture, sound, second))
        assertFalse("one this device can't play", goesOn(SoundPlace(1, of = 2), picture, sound, unheardOf))
        assertFalse("a picture it can't show", goesOn(SoundPlace(0, of = 1), track("video/unheard-of", 0), sound))
        assertTrue("an older server names none, and there is one", goesOn(null, picture, sound))
        assertTrue("or there is none", goesOn(null, picture))
        assertFalse("or there are two, and nobody knows which was on", goesOn(null, picture, sound, second))
        assertFalse("or it can't be played", goesOn(null, picture, unheardOf))
    }

    /** Up from a copy: the file's own default doesn't come on in the middle of the film; the one the person had does. */
    @Test fun noSubtitleComesOnByItself() {
        val player = openWithSubtitles(SoundPicks())
        player.untilSubtitle(0)
        val tracks = onMain { player.currentTracks.groups.map { it.mediaTrackGroup } }.toTypedArray()
        assertTrue(player.goesOnWith(null, null, *tracks))
        player.untilSubtitle(-1)
        assertTrue(player.goesOnWith(null, SoundPlace(1, of = 2), *tracks))
        player.untilSubtitle(1)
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
