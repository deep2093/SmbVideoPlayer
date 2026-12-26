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
    /** Held by the renderer while Media3 resets its place; the smoothing's worker goes through it into Media3. */
    val gate = JumpGate()

    /**
     * The rate the file names for the film whose pictures come out of the decoder now (0: it names none, as every MKV
     * file). The renderer tells it in step with the pictures, so that each film of a list has its own; it stays over a jump.
     */
    @Volatile var fileRate = 0f

    /** The player's place, and the time of the newest film picture the smoothing took, on the same clock (the renderer's, as the effects see it). */
    @Volatile var placeUs = Long.MIN_VALUE
    /** The same place with the moment it last changed, for the smoothing's worker, which must know whether the film moves. */
    @Volatile var placeSeen = PlaceSeen.UNKNOWN
    /** Where the smoothing's pictures aim within the screen's refresh, for the line a second. */
    val aim = AimWatch()
    @Volatile var newestFilmUs = Long.MIN_VALUE

    /**
     * The rate measured while the film played that goes through the smoothing now: used at the film's next opening (a
     * jump, another quality level, a new player at the same film), and forgotten when another film comes.
     */
    @Volatile var measured: Rate? = null
        private set
    private var filmIndex = -1

    /**
     * The smoothing measured [rate] in the film at [index] of the list. The film before still measures its last
     * pictures when the next one's pictures come already: what isn't for the film that comes now is not kept.
     */
    @Synchronized fun measuredFor(index: Int, rate: Rate) {
        if (index >= 0 && index == filmIndex) measured = rate
    }

    /** Which film of the list the pictures that come out of the decoder now belong to (-1: not known). */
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

    /** The pictures of the film at [index] of the list come now (-1: not known). Another one than before has no measured rate yet. */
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
            // Which film's pictures come out of the decoder. The decoder is fed with the next film of a list well before
            // the last pictures of this one are through: those films wait here until their own pictures come.
            private val readAhead = java.util.ArrayDeque<Int>()
            private var noStreamYet = true
            // For Android's log: what Media3 does with the stream (at most 300 lines for one player).
            private var said = 0
            private fun say(vararg pairs: Pair<String, Any>) {
                if (said++ < 300) android.util.Log.i(SmoothLog.TAG, SmoothLog.line("stream", *pairs))
            }
            private val plainDevice: Boolean by lazy { !hasDolbyVisionDecoder() } // looked up only for a film that needs it
            // Whether this player's pictures go through picture effects (the smoothing): told before the first film.
            private var throughEffects = false

            override fun handleMessage(messageType: Int, message: Any?) {
                if (messageType == Renderer.MSG_SET_VIDEO_EFFECTS) throughEffects = (message as? List<*>)?.isNotEmpty() == true
                super.handleMessage(messageType, message)
            }

            /** [format] as the effects take it: a film that is not HDR with the ordinary curve ([EffectColours]). */
            private fun forEffects(format: Format): Format {
                val colours = format.colorInfo ?: return format
                val transfer = EffectColours.transferFor(colours.colorSpace, colours.colorRange, colours.colorTransfer)
                if (transfer == colours.colorTransfer) return format
                say("what" to "colours", "transfer" to colours.colorTransfer, "as" to transfer, "space" to colours.colorSpace, "range" to colours.colorRange)
                return format.buildUpon().setColorInfo(colours.buildUpon().setColorTransfer(transfer).build()).build()
            }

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
                    val decoded = insteadOf(mediaCodecSelector, format) ?: if (coloured != format && plainDevice) coloured else format
                    // A player with the smoothing hands its pictures to Media3's effects, which take only some colours.
                    formatHolder.format = if (throughEffects) forEffects(decoded) else decoded
                }
                return super.onInputFormatChanged(formatHolder)
            }
            // Told in step with the decoder's pictures, for each stream anew: the rate its file names.
            override fun onOutputFormatChanged(format: Format, mediaFormat: MediaFormat?) {
                controller.fileRate = format.frameRate.takeIf { it > 0f } ?: 0f
                say("what" to "format", "rate" to SmoothLog.decimal(controller.fileRate.toDouble(), 3), "size" to "${format.width}x${format.height}")
                super.onOutputFormatChanged(format, mediaFormat)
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
                say("what" to "pictures", "film" to (readAhead.peek()?.toString() ?: "-"))
                readAhead.poll()?.let { controller.film(it) } // from here on the pictures are the next film's
            }
            // A film of the list begins to be read. The first one since the renderer was switched on is the one whose
            // pictures come; a later one waits until Media3 says that its pictures come (onProcessedStreamChange), which
            // it may say inside this very call.
            override fun onStreamChanged(formats: Array<Format>, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) {
                val index = runCatching { timeline.getPeriodByUid(mediaPeriodId.periodUid, Timeline.Period()).windowIndex }.getOrDefault(-1)
                say("what" to "read", "film" to index, "first" to (if (noStreamYet) 1 else 0))
                if (noStreamYet) { noStreamYet = false; controller.film(index) } else readAhead.add(index)
                super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
            }
            override fun onDisabled() {
                readAhead.clear(); noStreamYet = true
                super.onDisabled()
            }
            override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
                controller.placeUs = positionUs + bufferTimestampAdjustmentUs
                controller.placeSeen = controller.placeSeen.then(controller.placeUs, System.nanoTime())
                controller.aim.place(controller.placeUs, System.nanoTime())
                super.render(positionUs, elapsedRealtimeUs)
            }
            override fun onPositionReset(positionUs: Long, joining: Boolean) {
                controller.reset(); lastCompositionUs = C.TIME_UNSET
                controller.placeSeen = PlaceSeen.UNKNOWN // the place is another now: not seen to move until it changes again
                controller.lateness.reset()
                readAhead.clear() // as Media3 does: what was read ahead is read anew after a jump
                say("what" to "jump", "joining" to (if (joining) 1 else 0))
                if (!joining) controller.stale.jumpComes() // Media3 flushes the picture chain in this reset, unless it only joins
                // For the length of that reset the smoothing's worker stays out of Media3, however the reset ends.
                val held = !joining && NativeSvpTuning.jumpGate
                if (held) controller.gate.hold()
                try {
                    super.onPositionReset(positionUs, joining)
                } finally {
                    if (held) controller.gate.open()?.let { android.util.Log.i(SmoothLog.TAG, it) }
                }
                say("what" to "jumped") // Media3's own reset, with the flush of the picture chain in it, has come back
                // The smoothing's own flush ends the counting. Where none ran (no smoothing in this player), it ends here.
                controller.stale.close(0, System.nanoTime())?.let { android.util.Log.i(SmoothLog.TAG, it) }
            }
            // When the pictures are far too late Media3 skips to a key picture by itself, and flushes the decoder and the
            // picture chain for it: the worker stays out of Media3 for that too.
            override fun maybeDropBuffersToKeyframe(positionUs: Long, treatDroppedBuffersAsSkipped: Boolean): Boolean {
                val held = NativeSvpTuning.jumpGate
                if (held) controller.gate.hold()
                var skipped = false
                try {
                    skipped = super.maybeDropBuffersToKeyframe(positionUs, treatDroppedBuffersAsSkipped)
                } finally {
                    val line = if (held) controller.gate.open() else null
                    if (skipped) { say("what" to "skip"); line?.let { android.util.Log.i(SmoothLog.TAG, it) } }
                }
                return skipped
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
