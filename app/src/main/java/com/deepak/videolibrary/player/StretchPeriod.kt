package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.ClippingMediaPeriod
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.trackselection.ExoTrackSelection

/**
 * One stretch of a film while it is loaded and played (D-167): the stream's own period ([inner]) with its times counted
 * from the stretch's start, as Media3's own TimeOffsetMediaPeriod does (closed to apps). It can be opened before the
 * player asks for it, it can be cut, and then it ends its download ([line]) as soon as it has everything up to the cut.
 * Playback thread.
 */
@OptIn(UnstableApi::class)
internal class StretchPeriod(val inner: MediaPeriod, val line: StretchLine, fromUs: Long) : MediaPeriod, MediaPeriod.Callback {
    /** Where in the film it starts. Set again when it was opened ahead: only then is its first key frame known. */
    var fromUs = fromUs
        private set

    /** What the player gets: this period, up to its cut. */
    val forPlayer = ClippingMediaPeriod(this, /* enableInitialDiscontinuity = */ false, 0, C.TIME_END_OF_SOURCE)

    /** How far the film has been shown and read, in the film's time. */
    var shownUs = 0L
        private set
    var readUs = 0L
        private set

    private var callback: MediaPeriod.Callback? = null
    private var openedAhead: (() -> Unit)? = null
    private var aheadUs = 0L
    private var cutUs: Long? = null

    /** Before that nobody can say how much of it is loaded. */
    var isPrepared = false
        private set

    /** Opens the stream at [atUs] of the film before the player asks for this period. */
    fun openAhead(atUs: Long, opened: () -> Unit) {
        openedAhead = opened
        aheadUs = atUs
        inner.prepare(this, atUs)
    }

    /** Opened ahead, and now part of the film from [cutUs] on. */
    fun startAt(cutUs: Long) {
        fromUs = cutUs
        openedAhead = null
    }

    /** The next stretch begins at [cutUs] of the film. This one is loaded up to there, and its download ends. */
    fun cutAt(cutUs: Long) {
        this.cutUs = cutUs
        // After a jump in the same moment it isn't: then it loads up to the cut first.
        val loadedUs = inner.bufferedPositionUs
        if (loadedUs == C.TIME_END_OF_SOURCE || loadedUs >= cutUs) line.hold()
        forPlayer.updateClipping(0, cutUs - fromUs)
    }

    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) {
        this.callback = callback
        if (isPrepared) callback.onPrepared(this) else inner.prepare(this, positionUs + fromUs)
    }

    override fun onPrepared(mediaPeriod: MediaPeriod) {
        isPrepared = true
        val player = callback
        if (player != null) player.onPrepared(this) else openedAhead?.invoke()
    }

    override fun onContinueLoadingRequested(source: MediaPeriod) {
        val player = callback
        if (player == null) {
            if (openedAhead != null) inner.continueLoading(LoadingInfo.Builder().setPlaybackPositionUs(aheadUs).build())
            return
        }
        // Loaded again up to its cut, after a jump back.
        cutUs?.let { if (inner.nextLoadPositionUs == C.TIME_END_OF_SOURCE || inner.nextLoadPositionUs >= it) line.hold() }
        player.onContinueLoadingRequested(this)
    }

    override fun continueLoading(loadingInfo: LoadingInfo): Boolean {
        // Asked for after the cut: a jump back, and something before the cut isn't loaded any more.
        if (cutUs != null) line.letGo()
        return inner.continueLoading(loadingInfo.buildUpon().setPlaybackPositionUs(loadingInfo.playbackPositionUs + fromUs).build())
    }

    override fun maybeThrowPrepareError() = inner.maybeThrowPrepareError()
    override fun getTrackGroups() = inner.trackGroups

    override fun selectTracks(
        selections: Array<ExoTrackSelection?>, mayRetainStreamFlags: BooleanArray, streams: Array<SampleStream?>, streamResetFlags: BooleanArray, positionUs: Long,
    ): Long {
        val own = Array(streams.size) { (streams[it] as Shifted?)?.stream }
        val atUs = inner.selectTracks(selections, mayRetainStreamFlags, own, streamResetFlags, positionUs + fromUs)
        own.forEachIndexed { i, stream ->
            val isSubtitle = selections[i]?.trackGroup?.type == C.TRACK_TYPE_TEXT
            if (stream == null) streams[i] = null else if ((streams[i] as Shifted?)?.stream !== stream) streams[i] = Shifted(stream, isSubtitle)
        }
        return atUs - fromUs
    }

    override fun discardBuffer(positionUs: Long, toKeyframe: Boolean) {
        shownUs = positionUs + fromUs
        inner.discardBuffer(shownUs, toKeyframe)
    }

    override fun seekToUs(positionUs: Long): Long {
        shownUs = positionUs + fromUs
        readUs = shownUs
        // Held for a change that isn't made yet: what the jump needs must come in.
        if (cutUs == null) line.letGo()
        return inner.seekToUs(shownUs) - fromUs
    }

    override fun readDiscontinuity() = inner.readDiscontinuity().let { if (it == C.TIME_UNSET) it else it - fromUs }
    override fun getAdjustedSeekPositionUs(positionUs: Long, seekParameters: SeekParameters) =
        inner.getAdjustedSeekPositionUs(positionUs + fromUs, seekParameters) - fromUs
    override fun getBufferedPositionUs() = inner.bufferedPositionUs.let { if (it == C.TIME_END_OF_SOURCE) it else it - fromUs }
    override fun getNextLoadPositionUs() = inner.nextLoadPositionUs.let { if (it == C.TIME_END_OF_SOURCE) it else it - fromUs }
    override fun isLoading() = inner.isLoading
    override fun reevaluateBuffer(positionUs: Long) = inner.reevaluateBuffer(positionUs + fromUs)

    /**
     * By itself the player reads all the subtitles that are loaded, far ahead of the picture, and for a cut before something it has read it
     * loads the film once more from its place on. So each one waits until picture and sound have been read as far, as long as a cut may
     * still come: not any more when it is made, or when the rest of the film is here.
     */
    private fun waits(subtitleUs: Long) = subtitleUs > readUs && cutUs == null && inner.bufferedPositionUs != C.TIME_END_OF_SOURCE

    private inner class Shifted(val stream: SampleStream, val isSubtitle: Boolean) : SampleStream {
        override fun isReady() = stream.isReady

        /** The player's reader of subtitles stops the film for an error of the line when it knows no next one. Picture and sound say when they run out. */
        override fun maybeThrowError() {
            if (!isSubtitle) stream.maybeThrowError()
        }

        override fun skipData(positionUs: Long) = stream.skipData(positionUs + fromUs)
        override fun readData(formatHolder: FormatHolder, buffer: DecoderInputBuffer, readFlags: Int): Int {
            if (isSubtitle) {
                val next = stream.readData(formatHolder, buffer, readFlags or SampleStream.FLAG_PEEK or SampleStream.FLAG_OMIT_SAMPLE_DATA)
                if (next != C.RESULT_BUFFER_READ) return next
                val hasToWait = !buffer.isEndOfStream && waits(buffer.timeUs)
                buffer.clear()
                if (hasToWait) return C.RESULT_NOTHING_READ
            }
            val result = stream.readData(formatHolder, buffer, readFlags)
            if (result == C.RESULT_BUFFER_READ && !buffer.isEndOfStream) {
                readUs = maxOf(readUs, buffer.timeUs)
                buffer.timeUs -= fromUs
            }
            return result
        }
    }
}
