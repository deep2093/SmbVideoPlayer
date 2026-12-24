package com.deepak.videolibrary.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.effect.GlMatrixTransformation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * The app's own renderer hears from Media3 how early each picture is, in a film that really plays: straight to the screen,
 * and through a picture effect, which is the way the smoothing takes. The film plays on as before. It also tells a jump
 * to the count of what the smoothing's worker does while the jump is under way.
 */
@OptIn(UnstableApi::class)
class LatenessInThePlayerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val screen = TestScreen()
    private val controller = NativeSvpController()

    /** Pictures and sound, 25 pictures a second. */
    private val film = instrumentation.context.assets.open("stretches/film.mkv").use { it.readBytes() }

    private val pictures = AtomicInteger()
    @Volatile private var error: PlaybackException? = null
    private lateinit var player: ExoPlayer

    @After fun close() {
        instrumentation.runOnMainSync { if (::player.isInitialized) player.release() }
        screen.close()
        assertNull(error)
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    /** Plays two seconds of the film, from 5 s on. */
    private fun plays(effect: Effect? = null) {
        onMain {
            // Android's own decoder, as in StretchSourceTest.
            val renderers = NativeSvpRenderersFactory(instrumentation.targetContext, controller).setMediaCodecSelector { mime, secure, tunneling ->
                MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).filterNot { "goldfish" in it.name }
            }
            player = ExoPlayer.Builder(instrumentation.targetContext, renderers).build()
            player.addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) { error = e }
            })
            player.setVideoFrameMetadataListener { _, _, _, _ -> pictures.incrementAndGet() }
            if (effect != null) player.setVideoEffects(listOf(effect))
            player.setVideoSurface(screen.surface)
            player.setMediaSource(ProgressiveMediaSource.Factory { ByteArrayDataSource(film) }.createMediaSource(MediaItem.fromUri("https://server.test/film.mkv")), 5_000)
            player.prepare()
            player.play()
        }
        val end = SystemClock.elapsedRealtime() + 20_000
        while (onMain { player.currentPosition } < 7_000) {
            check(SystemClock.elapsedRealtime() < end) { "The film doesn't play (state ${onMain { player.playbackState }}, $pictures pictures, error $error)" }
            Thread.sleep(20)
        }
        onMain { player.pause() }
    }

    private fun judged() {
        val shown = pictures.get()
        assertTrue("only $shown pictures in two seconds of a film of 25", shown >= 30)
        val second = controller.lateness.take()
        assertTrue("Media3 asked ${second.looks} times for $shown pictures", second.looks >= shown / 2)
        assertTrue("${second.pics} pictures were judged of $shown", second.pics >= shown / 2)
        val smallest = checkNotNull(second.lookMinUs)
        assertTrue("an answer of $smallest µs is no time between a picture and the clock", smallest in -5_000_000L..5_000_000L)
    }

    @Test fun aFilmStraightToTheScreenIsJudged() {
        plays()
        judged()
    }

    @Test fun aFilmThroughAPictureEffectIsJudged() {
        val identity = GlUtil.create4x4IdentityMatrix()
        plays(GlMatrixTransformation { identity })
        judged()
    }

    /** The count of what the smoothing's worker does during a jump begins with the jump itself: the renderer tells it. */
    @Test fun aJumpIsToldOnce() {
        val identity = GlUtil.create4x4IdentityMatrix()
        plays(GlMatrixTransformation { identity })
        val before = controller.stale.jumps
        assertTrue("the film's start is told as well: $before", before >= 1)

        onMain { player.seekTo(1_000); player.play() }
        val end = SystemClock.elapsedRealtime() + 20_000
        while (onMain { player.currentPosition } !in 2_000..4_000) {
            check(SystemClock.elapsedRealtime() < end) { "The film doesn't play on after the jump (state ${onMain { player.playbackState }}, error $error)" }
            Thread.sleep(20)
        }
        onMain { player.pause() }
        assertEquals("one jump, told once", before + 1, controller.stale.jumps)
    }
}
