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

    /**
     * The rate the file names for the film whose pictures come out of the decoder now (0: it names none, as every MKV
     * file). The renderer tells it in step with the pictures, so that each film of a list has its own; it stays over a jump.
     */
    @Volatile var fileRate = 0f

    /**
     * The rate measured while the film played that goes through the smoothing now: used at the film's next opening (a
     * jump, another quality level, a new player at the same film), and forgotten when another film comes.
     */
    @Volatile var measured: Rate? = null
    private var filmIndex = -1

    /** Which film of the list the decoder is being fed with now (-1: not known). */
    val filmNow: Int @Synchronized get() = filmIndex

    /**
     * Set by the player's screen: smoothing wants to step aside for the film at [index] of the list, because of [why]
     * ("fast": it has about 60 pictures a second already; "rate": the engine can't take its rate). Called on Media3's threads.
     */
    @Volatile var onAside: ((index: Int, why: String) -> Unit)? = null

    /** How many films the screen's list has: only those can step aside. */
    @Volatile var films = 0

    /** Asks the screen to play the film at [index] without smoothing. False when nobody listens or the film isn't known: then smoothing goes on as it can. */
    fun aside(index: Int, why: String): Boolean {
        val listener = onAside ?: return false
        if (index !in 0 until films) return false
        listener(index, why)
        return true
    }

    /** The film at [index] of the list is coming (-1: not known). Another one than before has no measured rate yet. */
    @Synchronized fun film(index: Int) {
        if (index != filmIndex || index < 0) measured = null
        filmIndex = index
    }

    /** Another list: the same place in it is another film. */
    @Synchronized fun forgetFilm() { filmIndex = -1; measured = null }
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
            // Told in step with the decoder's pictures, for each stream anew: the rate its file names.
            override fun onOutputFormatChanged(format: Format, mediaFormat: MediaFormat?) {
                controller.fileRate = format.frameRate.takeIf { it > 0f } ?: 0f
                super.onOutputFormatChanged(format, mediaFormat)
            }
            override fun onProcessedOutputBuffer(presentationTimeUs: Long) {
                lastCompositionUs = presentationTimeUs + bufferTimestampAdjustmentUs
                super.onProcessedOutputBuffer(presentationTimeUs)
            }
            override fun renderToEndOfStream() {
                if (lastCompositionUs != C.TIME_UNSET) controller.end(lastCompositionUs)
                super.renderToEndOfStream()
            }
            override fun onProcessedStreamChange() {
                if (lastCompositionUs != C.TIME_UNSET) controller.end(lastCompositionUs)
                super.onProcessedStreamChange()
                controller.reset()
                lastCompositionUs = C.TIME_UNSET
            }
            // Which film of the list is coming: what was measured in another one doesn't count for it.
            override fun onStreamChanged(formats: Array<Format>, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) {
                controller.film(runCatching { timeline.getPeriodByUid(mediaPeriodId.periodUid, Timeline.Period()).windowIndex }.getOrDefault(-1))
                super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
            }
            override fun onPositionReset(positionUs: Long, joining: Boolean) {
                controller.reset(); lastCompositionUs = C.TIME_UNSET
                controller.lateness.reset()
                super.onPositionReset(positionUs, joining)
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
