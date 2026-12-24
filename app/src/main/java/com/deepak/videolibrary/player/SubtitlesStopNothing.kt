package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator

/**
 * [film], played on through a break of the line as far as it is loaded, with a subtitle on too (D-212). The player's reader of
 * subtitles stops a film for an error of the line when it knows no next one, however much is loaded, so it doesn't hear of it.
 * Picture and sound say when they run out. For a film that Auto may change, [StretchPeriod] does the same.
 */
@OptIn(UnstableApi::class)
internal class SubtitlesStopNothing(film: MediaSource) : WrappingMediaSource(film) {
    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        Period(mediaSource.createPeriod(id, allocator, startPositionUs))

    override fun releasePeriod(mediaPeriod: MediaPeriod) = mediaSource.releasePeriod((mediaPeriod as Period).inner)

    private class Period(val inner: MediaPeriod) : MediaPeriod by inner, MediaPeriod.Callback {
        private lateinit var callback: MediaPeriod.Callback

        override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) {
            this.callback = callback
            inner.prepare(this, positionUs)
        }

        override fun onPrepared(mediaPeriod: MediaPeriod) = callback.onPrepared(this)
        override fun onContinueLoadingRequested(source: MediaPeriod) = callback.onContinueLoadingRequested(this)

        override fun selectTracks(
            selections: Array<ExoTrackSelection?>, mayRetainStreamFlags: BooleanArray, streams: Array<SampleStream?>, streamResetFlags: BooleanArray, positionUs: Long,
        ): Long {
            val own = Array(streams.size) { i -> streams[i].let { if (it is Subtitle) it.stream else it } }
            val atUs = inner.selectTracks(selections, mayRetainStreamFlags, own, streamResetFlags, positionUs)
            own.forEachIndexed { i, stream ->
                val before = streams[i]
                streams[i] = when {
                    stream == null || selections[i]?.trackGroup?.type != C.TRACK_TYPE_TEXT -> stream
                    before is Subtitle && before.stream === stream -> before
                    else -> Subtitle(stream)
                }
            }
            return atUs
        }
    }

    private class Subtitle(val stream: SampleStream) : SampleStream by stream {
        override fun maybeThrowError() = Unit
    }
}
