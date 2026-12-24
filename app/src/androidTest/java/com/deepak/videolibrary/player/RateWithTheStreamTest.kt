package com.deepak.videolibrary.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What the smoothing knows about a film's rate belongs to that film: it stays over a jump inside the film and over a new
 * player at the same film, and is gone when another film of the list comes. With a real player and the app's own renderer.
 */
@OptIn(UnstableApi::class)
class RateWithTheStreamTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val screen = TestScreen()
    private val controller = NativeSvpController()

    /** Pictures and sound, 25 pictures a second, 36 s long; an MKV file, which names no rate. */
    private val film = instrumentation.context.assets.open("stretches/film.mkv").use { it.readBytes() }

    /** Its first 12 s in an MP4 file, which names the rate. */
    private val withRate = instrumentation.context.assets.open("stretches/with-rate.mp4").use { it.readBytes() }

    @Volatile private var error: PlaybackException? = null
    private var player: ExoPlayer? = null

    @After fun close() {
        instrumentation.runOnMainSync { player?.release() }
        screen.close()
        assertNull(error)
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun source(bytes: ByteArray = film): MediaSource =
        ProgressiveMediaSource.Factory { ByteArrayDataSource(bytes) }.createMediaSource(MediaItem.fromUri("https://server.test/film"))

    /** A new player for a list of two films, at [index] of it. */
    private fun opens(index: Int, films: List<MediaSource> = listOf(source(), source()), fromMs: Long = 5_000) = onMain {
        player?.release()
        // Android's own decoder, as in StretchSourceTest.
        val renderers = NativeSvpRenderersFactory(instrumentation.targetContext, controller).setMediaCodecSelector { mime, secure, tunneling ->
            MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).filterNot { "goldfish" in it.name }
        }
        player = ExoPlayer.Builder(instrumentation.targetContext, renderers).build().apply {
            addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) { error = e }
            })
            setVideoSurface(screen.surface)
            setMediaSources(films, index, fromMs)
            prepare()
            play()
        }
    }

    /** Waits until the film at [index] plays past [ms]. */
    private fun playsTo(index: Int, ms: Long) {
        val end = SystemClock.elapsedRealtime() + 20_000
        while (!onMain { player!!.let { it.currentMediaItemIndex == index && it.currentPosition >= ms && it.isPlaying } }) {
            check(SystemClock.elapsedRealtime() < end) {
                "Film $index doesn't play to $ms (film ${onMain { player!!.currentMediaItemIndex }}, place ${onMain { player!!.currentPosition }}, error $error)"
            }
            Thread.sleep(20)
        }
    }

    @Test fun aJumpInsideTheFilmKeepsWhatWasMeasured() {
        opens(0); playsTo(0, 5_500)
        controller.measuredFor(0, Rate(25, 1))
        onMain { player!!.seekTo(20_000) }
        playsTo(0, 20_500)
        assertEquals(Rate(25, 1), controller.measured)
    }

    @Test fun aNewPlayerAtTheSameFilmKeepsWhatWasMeasured() {
        opens(0); playsTo(0, 5_500)
        controller.measuredFor(0, Rate(25, 1))
        opens(0); playsTo(0, 5_500)
        assertEquals(Rate(25, 1), controller.measured)
    }

    @Test fun aJumpToTheNextFilmForgetsIt() {
        opens(0); playsTo(0, 5_500)
        controller.measuredFor(0, Rate(25, 1))
        onMain { player!!.seekTo(1, 5_000) }
        playsTo(1, 5_500)
        assertNull(controller.measured)
    }

    @Test fun theNextFilmComingByItselfForgetsIt() {
        opens(0)
        onMain { player!!.seekTo(0, 30_000) }
        playsTo(0, 30_200)
        controller.measuredFor(0, Rate(25, 1))
        assertEquals(Rate(25, 1), controller.measured)
        playsTo(1, 500)
        assertNull(controller.measured)
    }

    // ---- which film's pictures come now ----

    /** Every [sample] is the film the controller was told and where the player stood at that moment. */
    private class Seen(val told: Int, val film: Int, val ms: Long)

    /** Watches until film 1 plays past [ms]. */
    private fun watchesInto(ms: Long): List<Seen> {
        val seen = ArrayList<Seen>()
        val end = SystemClock.elapsedRealtime() + 20_000
        while (true) {
            val now = onMain { Seen(controller.filmNow, player!!.currentMediaItemIndex, player!!.currentPosition) }
            seen += now
            if (now.film == 1 && now.ms >= ms) return seen
            check(SystemClock.elapsedRealtime() < end) { "Film 1 doesn't play to $ms (film ${now.film}, place ${now.ms}, error $error)" }
            Thread.sleep(5)
        }
    }

    @Test fun theFirstFilmIsToldAtOnce() {
        opens(0); playsTo(0, 5_500)
        assertEquals(0, controller.filmNow)
    }

    @Test fun aJumpToTheOtherFilmIsTold() {
        opens(0); playsTo(0, 5_500)
        onMain { player!!.seekTo(1, 5_000) }
        playsTo(1, 5_500)
        assertEquals(1, controller.filmNow)
        onMain { player!!.seekTo(0, 5_000) }
        playsTo(0, 5_500)
        assertEquals(0, controller.filmNow)
    }

    /**
     * The decoder is fed with the next film well before the last pictures of this one are through. What is told is the
     * film whose pictures come out, so the last second of a film still counts as that film.
     */
    @Test fun theNextFilmIsToldWhenItsPicturesComeNotWhenItIsRead() {
        opens(0)
        onMain { player!!.seekTo(0, 33_000) }
        playsTo(0, 33_200)
        val seen = watchesInto(500)
        val early = seen.filter { it.told == 1 && it.film == 0 && it.ms < 35_500 }
        assertEquals("told film 1 while film 0 still had half a second to play, at ${early.map { it.ms }.take(5)}", 0, early.size)
        assertEquals(1, seen.last().told)
    }

    /** A jump into a film's last half second, with the next film read already: its last pictures are still its own. */
    @Test fun aJumpIntoAFilmsLastPicturesIsStillThatFilm() {
        opens(0); playsTo(0, 5_500)
        onMain { player!!.seekTo(0, 35_400) }
        val seen = watchesInto(500)
        val afterTheJump = seen.dropWhile { !(it.film == 0 && it.ms >= 35_400) }
        val early = afterTheJump.filter { it.told == 1 && it.film == 0 && it.ms < 35_800 }
        assertEquals("told film 1 right after the jump, at ${early.map { it.ms }.take(5)}", 0, early.size)
        assertEquals(1, seen.last().told)
    }

    // ---- the rate the file names ----

    /** The renderer hears each film's own rate when its pictures come: no film is started with the rate of the one before. */
    @Test fun aFilmThatNamesItsRateTellsItAndTheMkvAfterItTellsNone() {
        opens(0, listOf(source(withRate), source()), fromMs = 0); playsTo(0, 1_000)
        assertEquals(25f, controller.fileRate, 0.01f)
        onMain { player!!.seekTo(1, 5_000) }
        playsTo(1, 5_500)
        assertEquals(0f, controller.fileRate, 0f)
    }

    @Test fun anMkvTellsNoneAndTheFilmThatComesByItselfAfterItTellsItsOwn() {
        opens(0, listOf(source(), source(withRate)), fromMs = 34_000); playsTo(0, 34_200)
        assertEquals(0f, controller.fileRate, 0f)
        playsTo(1, 500)
        assertEquals(25f, controller.fileRate, 0.01f)
    }

    @Test fun aJumpInsideTheFilmKeepsItsRate() {
        opens(0, listOf(source(withRate), source()), fromMs = 0); playsTo(0, 1_000)
        onMain { player!!.seekTo(8_000) }
        playsTo(0, 8_500)
        assertEquals(25f, controller.fileRate, 0.01f)
    }

    @Test fun aNewPlayerAtTheOtherFilmForgetsIt() {
        opens(0); playsTo(0, 5_500)
        controller.measuredFor(0, Rate(25, 1))
        opens(1); playsTo(1, 5_500)
        assertNull(controller.measured)
    }
}
