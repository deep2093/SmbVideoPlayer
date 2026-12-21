package com.deepak.videolibrary.player

import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.Allocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A film whose stream is chosen when the player opens it (D-152): [choose] asks the server and measures the link then,
 * not when the list is built. The player opens the film on screen first, and the next one once the film before it is
 * loaded to its end, so "Next", a tap in the queue and a film ahead work alike, and films never opened ask nothing.
 * Leaving the player cancels [choose]; after an error the player prepares the film again, and it is asked again.
 *
 * [choose] must not throw: that would end the app. It runs off the playback thread, which ends with the player: a
 * cancelled choice could no longer clean up there, and the kit's speed test would stay taken.
 */
@OptIn(UnstableApi::class)
class ChosenSource(private val item: MediaItem, private val choose: suspend () -> MediaSource) : CompositeMediaSource<Unit>() {
    private var choosing: CoroutineScope? = null
    private var chosen: MediaSource? = null

    override fun getMediaItem(): MediaItem = item

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
        super.prepareSourceInternal(mediaTransferListener)
        val scope = CoroutineScope(Handler(checkNotNull(Looper.myLooper())).asCoroutineDispatcher())
        choosing = scope
        scope.launch {
            val source = withContext(Dispatchers.Default) { choose() }
            chosen = source
            prepareChildSource(Unit, source)
        }
    }

    override fun onChildSourceInfoRefreshed(childSourceId: Unit, mediaSource: MediaSource, newTimeline: Timeline) = refreshSourceInfo(newTimeline)

    // The player asks for a period only once the chosen source has said how long the film is.
    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        checkNotNull(chosen).createPeriod(id, allocator, startPositionUs)

    override fun releasePeriod(mediaPeriod: MediaPeriod) = checkNotNull(chosen).releasePeriod(mediaPeriod)

    override fun releaseSourceInternal() {
        choosing?.cancel()
        choosing = null
        super.releaseSourceInternal()
        chosen = null
    }
}
