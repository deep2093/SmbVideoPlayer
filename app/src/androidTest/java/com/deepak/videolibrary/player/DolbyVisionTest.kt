package com.deepak.videolibrary.player

import android.graphics.SurfaceTexture
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.AssetDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.MetadataRetriever
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Dolby Vision films on a device without a Dolby Vision decoder (the emulator). Made-up clips of a colour card, 48 frames. */
@OptIn(UnstableApi::class)
class DolbyVisionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun item(name: String) = MediaItem.fromUri("asset:///dolby/Sample-$name.mp4")

    /** The clips are in the tests' own package, which has no application context for Media3's usual source. */
    private val fromAssets = ProgressiveMediaSource.Factory({ AssetDataSource(instrumentation.context) })

    /** The clip's video track, as Media3 reads it. */
    private fun format(name: String): Format {
        val groups = MetadataRetriever.retrieveMetadata(fromAssets, item(name)).get(15, TimeUnit.SECONDS)
        return (0 until groups.length).map { groups[it].getFormat(0) }.first { MimeTypes.isVideo(it.sampleMimeType) }
    }

    private fun Format.withoutColours() = buildUpon().setColorInfo(null).build()

    @Test fun profilesAreRead() {
        assertEquals(
            mapOf("dv7" to 7, "dv5" to 5, "dv84" to 8, "dv81-untagged" to 8),
            listOf("dv7", "dv5", "dv84", "dv81-untagged").associateWith { dolbyVisionProfile(format(it)) },
        )
        assertNull(dolbyVisionProfile(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).setCodecs("hvc1.2.4.L153").build()))
        assertNull(dolbyVisionProfile(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).build()))
    }

    @Test fun onlyProfile7HasAnHevcPictureInside() {
        val film = format("dv7")
        val inside = hevcInside(film)!!
        assertEquals(MimeTypes.VIDEO_H265, inside.sampleMimeType)
        assertNull("the codecs text is Dolby Vision's", inside.codecs)
        assertEquals(C.COLOR_TRANSFER_ST2084, inside.colorInfo?.colorTransfer)
        assertEquals(film.initializationData, inside.initializationData)
        for (other in listOf("dv5", "dv84", "dv81-untagged")) assertNull(other, hevcInside(format(other)))
    }

    @Test fun theContainersTagsWin() {
        val named = ColorInfo.Builder().setColorSpace(C.COLOR_SPACE_BT709).setColorRange(C.COLOR_RANGE_LIMITED).setColorTransfer(C.COLOR_TRANSFER_SDR).build()
        val film = format("dv84").buildUpon().setColorInfo(named).build()
        assertEquals(named, withBaseColours(film).colorInfo)
    }

    /** Profile 8.4 is an HLG picture: marked as HDR10 it came out wrong. */
    @Test fun theStreamsTagsComeNext() {
        val colours = withBaseColours(format("dv84").withoutColours()).colorInfo!!
        assertEquals(C.COLOR_TRANSFER_HLG, colours.colorTransfer)
        assertEquals(C.COLOR_SPACE_BT2020, colours.colorSpace)
    }

    @Test fun withoutAnyTagsProfile8IsPq() {
        for (film in listOf(format("dv81-untagged"), format("dv81-untagged").withoutColours())) {
            val colours = withBaseColours(film).colorInfo!!
            assertEquals(C.COLOR_TRANSFER_ST2084, colours.colorTransfer)
            assertEquals(C.COLOR_SPACE_BT2020, colours.colorSpace)
        }
    }

    /** Profile 10 is an AV1 picture: whatever looks like an HEVC header in it is none. */
    @Test fun profile10IsNotReadAsHevc() {
        val film = format("dv84").withoutColours().buildUpon().setCodecs("dav1.10.06").build()
        assertEquals(C.COLOR_TRANSFER_ST2084, withBaseColours(film).colorInfo!!.colorTransfer)
    }

    @Test fun profile4IsLeftAlone() {
        for (codecs in listOf("dvhe.04.06", "dvhe.05.06")) {
            val film = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs(codecs).build()
            assertNull(codecs, withBaseColours(film).colorInfo)
        }
    }

    @Test fun aProfile7FilmShowsItsPicture() {
        val shown = framesShown("dv7")
        assertTrue("$shown of 48", shown >= 40)
    }

    /** How many of the clip's frames reach the screen in the app's own player. */
    private fun framesShown(name: String): Int {
        // Kept until the end: once it is collected, the decoder loses its surface in the middle of the film.
        val texture = SurfaceTexture(0).apply { setDefaultBufferSize(640, 360) }
        val surface = Surface(texture)
        var player: ExoPlayer? = null
        var error: PlaybackException? = null
        fun <T> onMain(block: () -> T): T {
            var result: Result<T>? = null
            instrumentation.runOnMainSync { result = runCatching(block) }
            return result!!.getOrThrow()
        }
        try {
            onMain {
                player = ExoPlayer.Builder(instrumentation.targetContext, NativeSvpRenderersFactory(instrumentation.targetContext, NativeSvpController()))
                    .setMediaSourceFactory(fromAssets).build().apply {
                        addListener(object : Player.Listener { override fun onPlayerError(e: PlaybackException) { error = e } })
                        setVideoSurface(surface)
                        setMediaItem(item(name))
                        prepare()
                        play()
                    }
            }
            val end = System.currentTimeMillis() + 20_000
            while (onMain { player!!.playbackState } != Player.STATE_ENDED) {
                check(error == null) { "The player stopped: $error" }
                check(System.currentTimeMillis() < end) { "The clip did not end" }
                Thread.sleep(50)
            }
            return onMain { player!!.videoDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount } ?: 0 }
        } finally {
            onMain { player?.release() }
            surface.release()
            texture.release()
        }
    }
}
