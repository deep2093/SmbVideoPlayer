package com.deepak.videolibrary.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlMatrixTransformation
import androidx.media3.effect.GlShaderProgram
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * The end of a film as the player's screen hears of it (D-178): the one the player reports, and the one it never does. With a
 * picture effect on, Media3 1.6 that has fallen behind leaves out the pictures a film still had, and then waits for one more.
 */
@OptIn(UnstableApi::class)
class FilmEndTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val main = Handler(Looper.getMainLooper())
    private val screen = TestScreen()

    /** Pictures and sound, 25 pictures a second. */
    private val film = instrumentation.context.assets.open("stretches/film.mkv").use { it.readBytes() }
    private val lengthMs = 36_021L

    private val pictures = AtomicInteger()
    private val listOver = AtomicInteger()

    /** Which film of the list plays, and where it is. */
    @Volatile private var place = 0 to 0L
    @Volatile private var error: PlaybackException? = null
    private lateinit var player: ExoPlayer
    private lateinit var end: FilmEnd

    private val watch = object : Runnable {
        override fun run() {
            place = player.currentMediaItemIndex to player.currentPosition
            main.postDelayed(this, 20)
        }
    }

    /** As often as the player's screen does. */
    private val look = object : Runnable {
        override fun run() {
            end.look()
            main.postDelayed(this, 500)
        }
    }

    @After fun close() {
        onMain {
            main.removeCallbacks(watch)
            main.removeCallbacks(look)
            if (::player.isInitialized) player.release()
        }
        screen.close()
        assertNull(error)
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun until(what: String, ms: Long = 15_000, done: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + ms
        while (!onMain(done)) {
            check(SystemClock.elapsedRealtime() < end) {
                "Not in time: $what (state ${onMain { player.playbackState }}, film and place $place, $pictures pictures, said $listOver times, error $error)"
            }
            Thread.sleep(20)
        }
    }

    /** Its first piece comes [lateMs] after it was asked for. */
    private fun source(film: ByteArray, lateMs: Long = 0): MediaSource {
        val wait = AtomicLong(lateMs)
        return ProgressiveMediaSource.Factory {
            val all = ByteArrayDataSource(film)
            object : DataSource by all {
                override fun open(dataSpec: DataSpec): Long {
                    Thread.sleep(wait.getAndSet(0))
                    return all.open(dataSpec)
                }
            }
        }.createMediaSource(MediaItem.fromUri("https://server.test/film.mkv"))
    }

    /** Plays [films] from 3 s before the end of the first one. */
    private fun plays(vararg films: MediaSource, effect: Effect? = null, sound: Boolean = true) {
        onMain {
            // Android's own decoder, as in StretchSourceTest.
            val renderers = NativeSvpRenderersFactory(instrumentation.targetContext, NativeSvpController()).setMediaCodecSelector { mime, secure, tunneling ->
                MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).filterNot { "goldfish" in it.name }
            }
            player = ExoPlayer.Builder(instrumentation.targetContext, renderers).build()
            end = FilmEnd(player, pictures::get) { listOver.incrementAndGet() }
            player.addListener(end)
            player.addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) { error = e }
            })
            player.setVideoFrameMetadataListener { _, _, _, _ -> pictures.incrementAndGet() }
            if (effect != null) player.setVideoEffects(listOf(effect))
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !sound).build()
            player.setVideoSurface(screen.surface)
            player.setMediaSources(films.toList(), 0, 33_000)
            player.prepare()
            player.play()
            main.post(watch)
            main.post(look)
        }
        until("it plays") { place.second > 33_200 }
    }

    /** An engine that can't keep up: it holds one picture back, two seconds before the end, until the film's sound is over. */
    private fun holdsAPictureBack(): Effect {
        val came = AtomicInteger()
        return GlEffect { context, useHdr ->
            val inner = GlMatrixTransformation { GlUtil.create4x4IdentityMatrix() }.toGlShaderProgram(context, useHdr)
            object : GlShaderProgram by inner {
                override fun queueInputFrame(glObjectsProvider: GlObjectsProvider, inputTexture: GlTextureInfo, presentationTimeUs: Long) {
                    if (came.incrementAndGet() == 25) {
                        val until = SystemClock.elapsedRealtime() + 10_000
                        while (place.first == 0 && place.second < lengthMs + 100 && SystemClock.elapsedRealtime() < until) Thread.sleep(10)
                    }
                    inner.queueInputFrame(glObjectsProvider, inputTexture, presentationTimeUs)
                }
            }
        }
    }

    private fun isSaidOnce() {
        until("the list is over") { listOver.get() > 0 }
        Thread.sleep(1_500)
        assertEquals("said once", 1, listOver.get())
    }

    @Test fun anEndThePlayerReports() {
        plays(source(film))
        isSaidOnce()
        assertEquals(Player.STATE_ENDED, onMain { player.playbackState })
    }

    @Test fun anEndThePlayerNeverReports() {
        plays(source(film), effect = holdsAPictureBack())
        until("the list is over") { listOver.get() > 0 }
        assertTrue("about a second after its end: $place", place.second in lengthMs + 900..lengthMs + 3_000)
        assertEquals("the player itself still waits", Player.STATE_READY, onMain { player.playbackState })
        isSaidOnce()
    }

    @Test fun inAListTheNextFilmStartsAfterSuchAnEnd() {
        plays(source(film), source(film), effect = holdsAPictureBack())
        until("the second film") { place.first == 1 && place.second in 300..30_000 }
        assertEquals("the list goes on", 0, listOver.get())
    }

    /** Away from home the next film can take seconds to come. */
    @Test fun inAListANextFilmThatComesLateIsWaitedFor() {
        plays(source(film), source(film, lateMs = 7_000))
        until("the second film") { place.first == 1 && place.second in 300..30_000 }
        assertEquals("the list goes on", 0, listOver.get())
    }

    @Test fun aFilmPausedAtItsEndIsOverOnceItPlaysAgain() = pausedAtItsEnd(sound = true)

    @Test fun aSilentFilmPausedAtItsEndIsOverOnceItPlaysAgain() = pausedAtItsEnd(sound = false)

    /** To look at its last picture, say. The player puts a jump to the end just before it, so a paused film has not ended. */
    private fun pausedAtItsEnd(sound: Boolean) {
        plays(source(film), sound = sound)
        onMain {
            player.pause()
            player.seekTo(lengthMs)
        }
        until("it stands at its end") { place.second >= lengthMs - 1 }
        Thread.sleep(2_000)
        assertEquals("it is paused", 0, listOver.get())
        onMain { player.play() }
        isSaidOnce()
    }

    /** Its file names 34 s, and it has 36. */
    @Test fun aFilmLongerThanItsFileSaysPlaysToItsEnd() {
        val named = film.copyOf()
        val at = (0 until 1_000).first { named[it] == 0x44.toByte() && named[it + 1] == 0x89.toByte() && named[it + 2] == 0x88.toByte() } + 3
        assertEquals("the length its file names", lengthMs.toDouble(), ByteBuffer.wrap(named).getDouble(at), 0.0)
        ByteBuffer.wrap(named).putDouble(at, 34_000.0)
        plays(source(named))
        until("past the length it names") { place.second > 35_500 }
        assertEquals("it still plays", 0, listOver.get())
        until("the list is over") { listOver.get() > 0 }
        assertTrue("to its end: $place", place.second > 35_900)
    }
}
