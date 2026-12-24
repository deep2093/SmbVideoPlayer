package com.deepak.videolibrary.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** A film with a subtitle on, as Auto doesn't change it: in full size from the server, or from the drive. The film, 36 s long, comes from a server made up here. */
@OptIn(UnstableApi::class)
class SubtitlesStopNothingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val server = FakeFilms()
    private val screen = TestScreen()
    private val line = StretchLine(server.client, LineMeter())
    private val item = MediaItem.fromUri("https://server.test/film.mkv")
    private lateinit var player: ExoPlayer
    @Volatile private var error: PlaybackException? = null
    private val stopsAtMs = CopyOnWriteArrayList<Long>()

    @After fun end() {
        onMain { if (::player.isInitialized) player.release() }
        screen.close()
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun until(what: String, ms: Long = 20_000, done: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + ms
        while (!onMain(done)) {
            check(SystemClock.elapsedRealtime() < end) { "Not in time: $what (${onMain { "${player.playbackState} at ${player.currentPosition}" }}, error $error, asked ${server.asked})" }
            Thread.sleep(20)
        }
    }

    private fun fromTheServer() = SubtitlesStopNothing(ProgressiveMediaSource.Factory(line).film())
    private fun fromTheDrive() = unlessOnlyAtHome(SubtitlesStopNothing(driveSourceFactory(line).film())) { false }

    /** The player looks after each megabyte whether enough is loaded, and this film is smaller than that. */
    private fun ProgressiveMediaSource.Factory.film() = setContinueLoadingCheckIntervalBytes(16_384).createMediaSource(item)

    private fun play(source: MediaSource, aheadMs: Int) {
        onMain {
            player = ExoPlayer.Builder(instrumentation.targetContext)
                .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(aheadMs, aheadMs, 500, 500).build()).build()
            player.addListener(object : Player.Listener {
                private var plays = false
                override fun onPlayerError(e: PlaybackException) { error = e }
                override fun onPlaybackStateChanged(state: Int) {
                    if (plays && state == Player.STATE_BUFFERING) stopsAtMs += player.currentPosition
                    plays = plays || state == Player.STATE_READY
                }
            })
            player.setVideoSurface(screen.surface)
            player.volume = 0f
            player.setMediaSource(source)
            player.prepare()
            player.play()
        }
        until("it plays") { player.currentPosition > 1_000 }
        assertEquals("the subtitle its file turns on", listOf(true), onMain { player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSelected }.map { true } })
    }

    private fun breakTheLine() {
        server.broken += "film.mkv"
        server.calls["film.mkv"]!!.cancel()
    }

    private fun words() = player.currentCues.cues.singleOrNull()?.text?.toString()

    /** Words at 0 and at 30 s only: in what is loaded when the line breaks there is no further one. */
    private fun playsOnWithoutALine(source: MediaSource) {
        server.withItsOwnSubtitle(every = 30)
        play(source, aheadMs = 25_000)
        until("enough for a while without a line") { player.bufferedPosition > player.currentPosition + 22_000 }
        val loaded = onMain { player.bufferedPosition }
        assertTrue("the next word isn't loaded: $loaded", loaded < 30_000)
        val asked = server.asked.size
        breakTheLine()
        until("the player takes the line for gone") { error != null || server.asked.size >= asked + 5 }
        val place = onMain { player.currentPosition }
        until("three seconds more") { error != null || player.currentPosition > place + 3_000 }
        assertNull("$loaded ms were loaded, and it is at ${onMain { player.currentPosition }}", error)
        server.broken.clear()
        until("more comes in") { player.bufferedPosition > 32_000 }
        onMain { player.setPlaybackSpeed(3f) }
        until("the next word") { words() == "mot 30" }
        until("the end") { player.playbackState == Player.STATE_ENDED }
        assertNull(error)
        assertEquals("it stopped at", emptyList<Long>(), stopsAtMs)
    }

    @Test fun aFilmFromTheServerPlaysOnBetweenTwoWordsWithoutALine() = playsOnWithoutALine(fromTheServer())
    @Test fun aFilmFromTheDrivePlaysOnBetweenTwoWordsWithoutALine() = playsOnWithoutALine(fromTheDrive())

    @Test fun aFilmWithNothingMoreLoadedTellsItsError() {
        server.withItsOwnSubtitle(every = 30)
        play(fromTheServer(), aheadMs = 8_000)
        until("some of it") { player.bufferedPosition > player.currentPosition + 6_000 }
        breakTheLine()
        until("its error", 40_000) { error != null }
        val (place, loaded) = onMain { player.currentPosition to player.bufferedPosition }
        assertNotNull(error)
        assertTrue("it played what was loaded: $place of $loaded", place > loaded - 1_000)
    }

    /** The streams are handed on as they are when others are picked, and after a jump. */
    @Test fun anotherSubtitleAndAnotherSoundCanBePicked() {
        server.withItsOwnSubtitle()
        play(fromTheServer(), aheadMs = 25_000)
        until("its own words") { words()?.startsWith("mot ") == true }
        onMain {
            val texts = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
            val sounds = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .addOverride(TrackSelectionOverride(texts[1].mediaTrackGroup, 0)).addOverride(TrackSelectionOverride(sounds[1].mediaTrackGroup, 0)).build()
        }
        until("the other words") { words()?.startsWith("word ") == true }
        onMain { player.seekTo(20_500) }
        until("the words there") { player.isPlaying && words() == "word ${player.currentPosition / 1_000}" && player.currentPosition > 21_200 }
        assertTrue(onMain { player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }[1].isSelected })
        assertNull(error)
    }
}
