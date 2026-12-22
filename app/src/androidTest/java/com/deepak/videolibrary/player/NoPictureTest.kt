package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.AssetDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the player says when a film has a picture this device can't show (Phase 5C, D-163). Made-up clips. */
@OptIn(UnstableApi::class)
class NoPictureTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** The clip's tracks in the app's own player, once they are known. */
    private fun tracksOf(clip: String): Tracks {
        var player: ExoPlayer? = null
        fun <T> onMain(block: () -> T): T {
            var result: Result<T>? = null
            instrumentation.runOnMainSync { result = runCatching(block) }
            return result!!.getOrThrow()
        }
        try {
            onMain {
                player = ExoPlayer.Builder(instrumentation.targetContext, NativeSvpRenderersFactory(instrumentation.targetContext, NativeSvpController()))
                    .setMediaSourceFactory(ProgressiveMediaSource.Factory({ AssetDataSource(instrumentation.context) })).build().apply {
                        setMediaItem(MediaItem.fromUri("asset:///$clip"))
                        prepare()
                    }
            }
            val end = System.currentTimeMillis() + 15_000
            while (onMain { player!!.currentTracks }.isEmpty) {
                check(System.currentTimeMillis() < end) { "No tracks" }
                Thread.sleep(50)
            }
            return onMain { player!!.currentTracks }
        } finally {
            onMain { player?.release() }
        }
    }

    private fun group(mime: String, support: Int, selected: Boolean) =
        Tracks.Group(TrackGroup(Format.Builder().setSampleMimeType(mime).build()), false, intArrayOf(support), booleanArrayOf(selected))

    private val sound = group(MimeTypes.AUDIO_AAC, C.FORMAT_HANDLED, selected = true)

    @Test fun aDolbyOnlyFilmSaysSo() = assertEquals(DOLBY_ONLY_TEXT, noPictureText(tracksOf("dolby/Sample-dv5.mp4")))

    @Test fun aFilmThatShowsSaysNothing() {
        for (clip in listOf("dolby/Sample-dv7.mp4", "dolby/Sample-dv84.mp4", "Sample-black-16px.mp4")) assertNull(clip, noPictureText(tracksOf(clip)))
    }

    /** The player tries a film that is a little too much for the decoder: that is no reason to say it can't. */
    @Test fun aFilmTheDeviceTriesSaysNothing() =
        assertNull(noPictureText(Tracks(listOf(sound, group(MimeTypes.VIDEO_H265, C.FORMAT_EXCEEDS_CAPABILITIES, selected = true)))))

    @Test fun soundAloneSaysNothing() {
        assertNull(noPictureText(Tracks(listOf(sound))))
        assertNull("not known yet", noPictureText(Tracks.EMPTY))
    }

    @Test fun anUnknownFormatSaysSo() =
        assertEquals(NO_PICTURE_TEXT, noPictureText(Tracks(listOf(sound, group("video/x-unknown", C.FORMAT_UNSUPPORTED_TYPE, selected = false)))))
}
