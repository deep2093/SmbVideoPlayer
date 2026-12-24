package com.deepak.videolibrary.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Jumps in an MKV film with subtitles in its file, as the app opens it (D-211): key frames every 4 s, a word every second, all of them in its index. */
@OptIn(UnstableApi::class)
class FilmFileTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val server = FakeFilms()
    private val screen = TestScreen()
    private lateinit var player: ExoPlayer
    @Volatile private var error: PlaybackException? = null

    private data class Picture(val filmMs: Long, val shownAtMs: Long)
    private val pictures = CopyOnWriteArrayList<Picture>()

    @After fun end() {
        onMain { if (::player.isInitialized) player.release() }
        screen.close()
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun until(what: String, done: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 20_000
        while (!onMain(done)) {
            check(SystemClock.elapsedRealtime() < end) { "Not in time: $what (${onMain { "${player.playbackState} at ${player.currentPosition}" }}, error $error)" }
            Thread.sleep(20)
        }
    }

    /** The film from the drive, opened at [atMs]. Little is loaded ahead, so that a jump has to ask the file. */
    private fun open(atMs: Long = 0) {
        onMain {
            val renderers = DefaultRenderersFactory(instrumentation.targetContext).setMediaCodecSelector { mime, secure, tunneling ->
                MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).filterNot { "goldfish" in it.name }
            }
            player = ExoPlayer.Builder(instrumentation.targetContext, renderers)
                .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(3_000, 3_000, 500, 500).build()).build()
            player.addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) { error = e }
            })
            player.setVideoFrameMetadataListener { us, atNs, _, _ -> pictures += Picture(us / 1_000, atNs / 1_000_000) }
            player.setVideoSurface(screen.surface)
            val source = driveSourceFactory(StretchLine(server.client, LineMeter())).setContinueLoadingCheckIntervalBytes(16_384)
            player.setMediaSource(source.createMediaSource(MediaItem.fromUri("https://server.test/film.mkv")), atMs)
            player.prepare()
            player.play()
        }
    }

    private fun jump(toMs: Long): Int {
        val before = pictures.size
        onMain { player.seekTo(toMs) }
        return before
    }

    /** The first picture is that of [placeMs], and they go on one after the other. Those after [before] that lie far off are still from before the jump. */
    private fun thePicturesBeginAt(placeMs: Long, before: Int = 0) {
        until("some seconds after $placeMs") { player.isPlaying && player.currentPosition in placeMs + 3_500..placeMs + 6_000 }
        val seen = pictures.drop(before).dropWhile { it.filmMs !in placeMs - 4_000..placeMs + 4_000 }
        val gaps = seen.zipWithNext { a, b -> b.shownAtMs - a.shownAtMs }
        val told = "to $placeMs, first pictures ${seen.take(4)}, longest gap ${gaps.max()} ms, after picture ${gaps.indexOf(gaps.max())}"
        assertNull(error)
        assertTrue(told, seen.first().filmMs in placeMs - 40..placeMs + 80 && gaps.max() < 400)
    }

    private fun jumpsThroughIt() {
        open()
        until("it plays") { player.currentPosition > 1_000 }
        thePicturesBeginAt(14_500, jump(14_500))
        thePicturesBeginAt(5_500, jump(5_500))
        thePicturesBeginAt(25_200, jump(25_200))
    }

    @Test fun aJumpShowsThePictureOfItsPlace() {
        server.withItsOwnSubtitle()
        jumpsThroughIt()
    }

    @Test fun aJumpInAFilmOfShortBlocksShowsThePictureOfItsPlace() {
        server.withItsOwnSubtitleInShortBlocks()
        jumpsThroughIt()
    }

    @Test fun aFilmOfShortBlocksOpensWithThePictureOfItsPlace() {
        server.withItsOwnSubtitleInShortBlocks()
        open(14_500)
        thePicturesBeginAt(14_500)
    }

    /** It plays, and nobody can jump in it, as before. */
    @Test fun aFilmWithoutAnIndexPlays() {
        server.withoutAnIndex()
        open()
        until("it plays") { player.currentPosition > 3_000 }
        assertEquals(false, onMain { player.isCurrentMediaItemSeekable })
        assertNull(error)
    }

    @Test fun aFilmWithItsIndexBeforeItsTracksCanBeJumpedIn() {
        server.withItsIndexBeforeItsTracks()
        playsAndJumps()
    }

    /** Better a jump to a place without a key frame than none at all. */
    @Test fun aFilmWhoseIndexKnowsNoPictureCanBeJumpedIn() {
        server.withAnIndexOfItsSubtitles()
        playsAndJumps()
    }

    /** Its last key frame by the index is that of its beginning. A jump doesn't read all that lies between, as if it were a film of two hours. */
    @Test fun aJumpFarBehindTheLastPictureInTheIndexReadsLittle() {
        server.withAnIndexOfItsSubtitles(pictures = 1)
        open()
        until("it plays, with enough loaded") { player.currentPosition > 1_000 && !player.isLoading }
        val before = server.sent["film.mkv"]!!
        jump(30_500)
        until("it plays there") { player.isPlaying && player.currentPosition in 31_000..34_000 }
        val read = server.sent["film.mkv"]!! - before
        assertTrue("$read bytes of 377,404", read < 150_000)
        assertNull(error)
    }

    private fun playsAndJumps() {
        open()
        until("it plays") { player.currentPosition > 1_000 }
        assertEquals(true, onMain { player.isCurrentMediaItemSeekable })
        for (place in listOf(20_500L, 5_500L)) {
            val before = jump(place)
            until("it plays at $place") { player.isPlaying && player.currentPosition in place + 2_000..place + 5_000 }
            assertTrue("pictures come", pictures.drop(before).any { it.filmMs in place - 4_000..place + 5_000 })
        }
        assertEquals("its picture and its sounds and subtitles", listOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT, C.TRACK_TYPE_TEXT),
            onMain { player.currentTracks.groups.map { it.type } })
        assertNull(error)
    }
}
