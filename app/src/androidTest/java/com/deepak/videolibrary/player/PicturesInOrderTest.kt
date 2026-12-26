package com.deepak.videolibrary.player

import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceHolder
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.AssetDataSource
import androidx.media3.effect.GlMatrixTransformation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ClippingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import java.lang.reflect.Proxy
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * No picture on the screen is older than one that was there before it. Pictures' times and counts can't tell that: a
 * picture can come in time and yet show what was shown a moment ago. So the film here tells each picture's number by its
 * brightness, and the test reads every picture back from the surface it was drawn on. A picture from five
 * of the smoothing's outputs back is always seen, one from three back most of the time: as many as the smoothing's rings
 * of textures hold.
 *
 * The film (assets/numbered/film.mp4, 45 s of 24 pictures a second): the left half gets lighter by 5 of 255 with each
 * picture for 44 pictures, then darker for 44, and so on; the right half does the same 22 pictures ahead. So the two
 * together tell the place among 88 pictures, and one half always tells it clearly while the other one turns.
 */
@OptIn(UnstableApi::class)
class PicturesInOrderTest {
    /** Reads the film's pictures one after the other, and keeps those that are older than one that was there before. */
    private class Order {
        var pictures = 0
            private set
        /** How many of the film's pictures it has gone on by: a surface that always reads the same goes nowhere. */
        var gone = 0f
            private set
        val older = ArrayList<String>()
        private var newest = Float.NaN

        /** A picture whose halves are as light as [left] and [right], 0 to 255 as the screen has them. */
        @Synchronized fun next(left: Float, right: Float) {
            pictures++
            val place = place(left, right)
            // How far it is from the newest one, over the turn of the 88 the shorter way.
            val step = if (newest.isNaN()) 0f else (place - newest + 132f) % 88f - 44f
            if (step < TOO_OLD) older += "picture $pictures is %.1f of the film's pictures old".format(-step) else { newest = place; gone += step }
        }

        private fun place(left: Float, right: Float): Float {
            val (a, b) = listOf(left, right).map { (it * 219f / 255f / 5f).coerceIn(0f, 44f) }
            return listOf(a, 88f - a).minBy { abs(44f - abs((it + 22f) % 88f - 44f) - b) } % 88f
        }
    }

    /** The surface the player draws on; every picture is read, none is left out. */
    private class ReadScreen(private val order: Order) {
        private val thread = HandlerThread("read screen").apply { start() }
        private val reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 4).apply {
            setOnImageAvailableListener({ it.acquireNextImage()?.use { image -> order.next(image.light(WIDTH / 4), image.light(3 * WIDTH / 4)) } }, Handler(thread.looper))
        }

        /** The player asks a holder for the surface's size; a surface alone tells it none. */
        val holder = Proxy.newProxyInstance(SurfaceHolder::class.java.classLoader, arrayOf(SurfaceHolder::class.java)) { itself, method, args ->
            when (method.name) {
                "getSurface" -> reader.surface as Surface
                "getSurfaceFrame" -> Rect(0, 0, WIDTH, HEIGHT)
                "isCreating" -> false
                "equals" -> itself === args[0]
                "hashCode" -> System.identityHashCode(itself)
                "toString" -> "read screen"
                else -> null
            }
        } as SurfaceHolder

        /** How light the picture is around [x] in the middle of its height. */
        private fun Image.light(x: Int): Float {
            val plane = planes[0]
            var sum = 0
            for (k in -2..2) sum += plane.buffer.get((HEIGHT / 2 + 8 * k) * plane.rowStride + (x + 8 * k) * plane.pixelStride + 1).toInt() and 0xFF
            return sum / 5f
        }

        fun close() {
            // What is there already is still read, and nothing is being read when the surface goes.
            thread.quitSafely()
            thread.join(5_000)
            reader.close()
        }
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    /** Plays the film's first [seconds] with [effects] and says in which order its pictures were on the screen. */
    private fun played(controller: NativeSvpController, effects: List<Effect>, seconds: Long): Order {
        val order = Order()
        val screen = ReadScreen(order)
        var error: PlaybackException? = null
        val player = onMain {
            // Android's own decoder, as in the other tests with a player.
            val renderers = NativeSvpRenderersFactory(instrumentation.targetContext, controller).setMediaCodecSelector { mime, secure, tunneling ->
                MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).filterNot { "goldfish" in it.name }
            }
            ExoPlayer.Builder(instrumentation.targetContext, renderers).build().apply {
                addListener(object : Player.Listener { override fun onPlayerError(e: PlaybackException) { error = e } })
                setVideoEffects(effects)
                setVideoSurfaceHolder(screen.holder)
                // The film lies in the test's own package, not in the app's.
                setMediaSource(ProgressiveMediaSource.Factory { AssetDataSource(instrumentation.context) }.createMediaSource(MediaItem.fromUri("asset:///numbered/film.mp4"))
                    .let { ClippingMediaSource.Builder(it).setEndPositionMs(seconds * 1000).build() })
                prepare()
                play()
            }
        }
        try {
            val end = SystemClock.elapsedRealtime() + 90_000
            while (error == null && onMain { player.playbackState } != Player.STATE_ENDED && SystemClock.elapsedRealtime() < end) Thread.sleep(100)
            assertNull(error)
            assertEquals("the film came to its end", Player.STATE_ENDED, onMain { player.playbackState })
        } finally {
            onMain { player.release() }
            screen.close()
        }
        return order
    }

    /** The reading itself: pictures of the film and of between two of them in order, then one from two pictures back. */
    @Test fun theReadingKnowsAnOlderPicture() {
        val order = Order()
        fun half(place: Float) = (44f - abs(place % 88f - 44f)) * 5f * 255f / 219f
        fun show(place: Float) = order.next(half(place), half(place + 22f))
        var place = 0f
        while (place < 400f) { show(place); place += 0.4f }
        assertEquals(emptyList<String>(), order.older)
        for (at in listOf(410f, 431.6f, 440f, 455.2f, 462f, 484f)) {
            val before = order.older.size
            show(at); show(at - 2f); show(at + 0.4f)
            assertEquals("five outputs back at $at", before + 1, order.older.size)
            // Three outputs back in the place of the next one, as a ring of three would bring it.
            show(at + 0.8f - 1.2f); show(at + 1.2f)
            assertEquals("three outputs back at $at", before + 2, order.older.size)
        }
    }

    /** Without smooth playback, through Media3's own drawing: the film, the surface and the reading are right. Runs on every device, also on a slow one that leaves pictures out. */
    @Test fun withoutSmoothPlaybackNoPictureIsOlder() {
        val identity = GlUtil.create4x4IdentityMatrix()
        val order = played(NativeSvpController(), listOf(GlMatrixTransformation { identity }), seconds = 15)
        assertEquals("${order.pictures} pictures", emptyList<String>(), order.older)
        assertTrue("it went on by ${order.gone} of 359 pictures", order.gone in 330f..362f)
    }

    /** With smooth playback on the graphics chip: some 2,700 pictures. Only where the engine runs: not on an emulator. */
    @Test fun withSmoothPlaybackNoPictureIsOlder() {
        assumeTrue("the engine is not built for this device", NativeSvpStream.available)
        val before = NativeSvpTuning.adrenoGpu
        try {
            NativeSvpTuning.adrenoGpu = true
            val controller = NativeSvpController()
            val order = played(controller, listOf(NativeSvpScale(intArrayOf(WIDTH, HEIGHT)), NativeSvpEffect(controller, gpuOverride = true)), seconds = 45)
            assertEquals("${order.pictures} pictures", emptyList<String>(), order.older)
            assertTrue("${order.pictures} pictures of about 2,700", order.pictures >= 2_400)
            assertTrue("it went on by ${order.gone} of 1,079 pictures", order.gone in 1_040f..1_082f)
        } finally {
            NativeSvpTuning.adrenoGpu = before
        }
    }

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
        /** From here on a picture is older than the newest one: two of the smoothing's outputs are 0.8 of a film picture, and the reading is off by less than 0.4. */
        const val TOO_OLD = -0.6f
    }
}
