package com.deepak.videolibrary.player

import android.content.Context
import android.media.MediaFormat
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

/** Bridges decoder EOS to a look-ahead effect; Media3 1.6.1 does not forward per-stream EOS to effects. */
internal class NativeSvpController {
    /** How late Media3 finds the pictures, noted by the renderer for the line a second. */
    val lateness = Lateness()

    /** Counts the worker's calls into Media3 while Media3 is busy with a jump, for the log. */
    val stale = StaleCalls()
    private var listener: ((Long) -> Unit)? = null
    private var endUs = Long.MAX_VALUE
    @Synchronized fun bind(callback: (Long) -> Unit) { listener = callback; if (endUs != Long.MAX_VALUE) callback(endUs) }
    @Synchronized fun unbind(callback: (Long) -> Unit) { if (listener === callback) listener = null }
    @Synchronized fun reset() { endUs = Long.MAX_VALUE }
    @Synchronized fun end(timeUs: Long) { endUs = timeUs; listener?.invoke(timeUs) }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal class NativeSvpRenderersFactory(context: Context, private val controller: NativeSvpController) : DefaultRenderersFactory(context) {
    override fun buildVideoRenderers(context: Context, extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector, enableDecoderFallback: Boolean,
        eventHandler: Handler, eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>) {
        out.add(object : MediaCodecVideoRenderer(Builder(context)
            .setCodecAdapterFactory(codecAdapterFactory)
            .setMediaCodecSelector(mediaCodecSelector)
            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
            .setEnableDecoderFallback(enableDecoderFallback)
            .setEventHandler(eventHandler).setEventListener(eventListener)
            .setMaxDroppedFramesToNotify(50)) {
            private var lastCompositionUs = C.TIME_UNSET
            // For Android's log: what Media3 does with the stream (at most 300 lines for one player).
            private var said = 0
            private fun say(vararg pairs: Pair<String, Any>) {
                if (said++ < 300) android.util.Log.i(SmoothLog.TAG, SmoothLog.line("stream", *pairs))
            }
            // A film of the list begins to be read, and the decoder's format is told: both only written down here.
            override fun onStreamChanged(formats: Array<Format>, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) {
                say("what" to "read", "film" to runCatching { timeline.getPeriodByUid(mediaPeriodId.periodUid, Timeline.Period()).windowIndex }.getOrDefault(-1))
                super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
            }
            override fun onOutputFormatChanged(format: Format, mediaFormat: MediaFormat?) {
                say("what" to "format", "rate" to SmoothLog.decimal(maxOf(format.frameRate, 0f).toDouble(), 3), "size" to "${format.width}x${format.height}")
                super.onOutputFormatChanged(format, mediaFormat)
            }
            private val plainDevice: Boolean by lazy { !hasDolbyVisionDecoder() } // looked up only for a film that needs it

            /** The HEVC picture inside a Dolby Vision [format] that this device can't play as it is; null when it can, or has none. */
            private fun insteadOf(selector: MediaCodecSelector, format: Format): Format? = hevcInside(format)
                ?.takeUnless { RendererCapabilities.getFormatSupport(super.supportsFormat(selector, format)) == C.FORMAT_HANDLED }

            override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int =
                super.supportsFormat(mediaCodecSelector, insteadOf(mediaCodecSelector, format) ?: format)

            override fun getDecoderInfos(mediaCodecSelector: MediaCodecSelector, format: Format, requiresSecureDecoder: Boolean): List<MediaCodecInfo> =
                super.getDecoderInfos(mediaCodecSelector, insteadOf(mediaCodecSelector, format) ?: format, requiresSecureDecoder)

            // The decoder starts with the same format as the two answers above. Without a Dolby Vision decoder it also hears
            // the colours of the ordinary picture inside, when the file itself doesn't name them.
            override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
                formatHolder.format?.let { format ->
                    val coloured = withBaseColours(format)
                    formatHolder.format = insteadOf(mediaCodecSelector, format) ?: if (coloured != format && plainDevice) coloured else format
                }
                return super.onInputFormatChanged(formatHolder)
            }
            override fun onProcessedOutputBuffer(presentationTimeUs: Long) {
                lastCompositionUs = presentationTimeUs + bufferTimestampAdjustmentUs
                super.onProcessedOutputBuffer(presentationTimeUs)
            }
            override fun renderToEndOfStream() {
                say("what" to "end")
                if (lastCompositionUs != C.TIME_UNSET) controller.end(lastCompositionUs)
                super.renderToEndOfStream()
            }
            override fun onProcessedStreamChange() {
                if (lastCompositionUs != C.TIME_UNSET) controller.end(lastCompositionUs)
                super.onProcessedStreamChange()
                controller.reset()
                lastCompositionUs = C.TIME_UNSET
                say("what" to "pictures")
            }
            override fun onPositionReset(positionUs: Long, joining: Boolean) {
                controller.reset(); lastCompositionUs = C.TIME_UNSET
                controller.lateness.reset()
                say("what" to "jump", "joining" to (if (joining) 1 else 0))
                if (!joining) controller.stale.jumpComes() // Media3 flushes the picture chain in this reset, unless it only joins
                super.onPositionReset(positionUs, joining)
                say("what" to "jumped") // Media3's own reset, with the flush of the picture chain in it, has come back
                // The smoothing's own flush ends the counting. Where none ran (no smoothing in this player), it ends here.
                controller.stale.close(0, System.nanoTime())?.let { android.util.Log.i(SmoothLog.TAG, it) }
            }
            // Media3 asks this at every look at the waiting picture, with how early it truly is. That number is noted;
            // the answer stays Media3's own.
            override fun shouldForceRenderOutputBuffer(earlyUs: Long, elapsedSinceLastRenderUs: Long): Boolean {
                val force = super.shouldForceRenderOutputBuffer(earlyUs, elapsedSinceLastRenderUs)
                controller.lateness.look(earlyUs, System.nanoTime())
                if (force) controller.lateness.forced()
                return force
            }
        })
    }
}
