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
import android.content.Context
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlMatrixTransformation
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.PassthroughShaderProgram
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * The app's own renderer hears from Media3 how early each picture is, in a film that really plays: straight to the screen,
 * and through a picture effect, which is the way the smoothing takes. The film plays on as before. It also tells a jump
 * to the count of what the smoothing's worker does while the jump is under way, and holds the gate that keeps the
 * worker out of Media3 for as long as Media3 flushes the picture chain.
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

        jumpsBack()
        assertEquals("one jump, told once", before + 1, controller.stale.jumps)
    }

    /** Jumps back to the film's first second and lets it play on from there. */
    private fun jumpsBack() {
        onMain { player.seekTo(1_000); player.play() }
        val end = SystemClock.elapsedRealtime() + 20_000
        while (onMain { player.currentPosition } !in 2_000..4_000) {
            check(SystemClock.elapsedRealtime() < end) { "The film doesn't play on after the jump (state ${onMain { player.playbackState }}, error $error)" }
            Thread.sleep(20)
        }
        onMain { player.pause() }
    }

    /** A picture effect that changes nothing and looks, each time Media3 flushes it, whether the gate is held. */
    private class Probe(private val gate: JumpGate) : GlEffect {
        val flushes = AtomicInteger()
        val insideAHold = AtomicInteger()
        override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = object : PassthroughShaderProgram() {
            override fun flush() {
                flushes.incrementAndGet()
                if (gate.held) insideAHold.incrementAndGet()
                super.flush()
            }
        }
    }

    @Test fun media3FlushesThePictureChainInsideTheHold() {
        val probe = Probe(controller.gate)
        plays(probe)
        val flushesBefore = probe.flushes.get()
        val insideBefore = probe.insideAHold.get()

        jumpsBack()

        val flushes = probe.flushes.get() - flushesBefore
        assertTrue("the jump didn't flush the picture effect", flushes >= 1)
        assertEquals("flushes of the jump that came inside the hold", flushes, probe.insideAHold.get() - insideBefore)
        assertFalse("the gate is still held after the jump", controller.gate.held)
        judgedAfterTheJump()
    }

    /** The trial's switch: with it off the renderer holds nothing, and the film plays on as before. */
    @Test fun withTheGateSwitchedOffNothingIsHeld() {
        NativeSvpTuning.jumpGate = false
        try {
            val probe = Probe(controller.gate)
            plays(probe)
            jumpsBack()
            assertTrue("the jump didn't flush the picture effect", probe.flushes.get() >= 1)
            assertEquals(0, probe.insideAHold.get())
        } finally {
            NativeSvpTuning.jumpGate = true
        }
    }

    /** After the jump the pictures come again: the hold has let go. */
    private fun judgedAfterTheJump() {
        val second = controller.lateness.take()
        assertTrue("${second.pics} pictures were judged after the jump", second.pics >= 10)
    }
}
