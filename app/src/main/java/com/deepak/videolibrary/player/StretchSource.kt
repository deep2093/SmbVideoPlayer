package com.deepak.videolibrary.player

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AdPlaybackState
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.source.ClippingMediaPeriod
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.upstream.Allocator
import com.deepak.videolibrary.server.StreamPlan
import java.io.IOException

/** So far ahead of the picture a cut must lie. */
private const val AHEAD_US = 1_000_000L

/** Sound and picture don't come in evenly, up to half a second apart, and a copy counts as loaded up to the one that is ahead. */
private const val UNEVEN_US = 1_000_000L

/** How often a stream that is being prepared is asked for its error. */
private const val WATCH_MS = 500L

/** So long the server has at least to refuse a copy: a film that starts again for one that isn't to be had loses what is loaded for nothing. */
private const val ANSWER_MS = 2_000L

/** One stream a film can go on as. [suits] sees its tracks before the film goes on in it (playback thread); false, and it doesn't. */
@OptIn(UnstableApi::class)
class FilmStream(val plan: StreamPlan, val line: StretchLine, val suits: (TrackGroupArray) -> Boolean = { true }, val open: () -> MediaSource)

/** The film from [fromUs] on, as [plan]. */
data class Stretch(val fromUs: Long, val plan: StreamPlan)

/** The stretch on the screen; null for a film without stretches. */
@OptIn(UnstableApi::class)
fun Player.stretchOnScreen(): Stretch? =
    currentTimeline.takeIf { !it.isEmpty }?.getPeriod(currentPeriodIndex, Timeline.Period(), /* setIds = */ true)?.id as? Stretch

/**
 * After an error the player opens its film again, at the place where it was. False when only a new player can: opened again
 * the film is in one piece, and a place in one of its later stretches would be lost.
 */
fun Player.openAgain(): Boolean {
    if ((stretchOnScreen()?.fromUs ?: 0) > 0) return false
    val at = currentPosition.coerceAtLeast(0)
    prepare()
    seekTo(at)
    return true
}

/**
 * The player as the media session has it. Its "play" (a headset, the car) prepares a player that has stopped with an error,
 * and a place in one of the later stretches would be lost: instead it does what Retry on the screen does.
 */
@OptIn(UnstableApi::class)
fun Player.forSession(retry: () -> Unit): Player = object : ForwardingPlayer(this) {
    override fun prepare() = if (playerError != null) retry() else super.prepare()
}

/**
 * How a change ended: made, or not and the film plays on as it was, because the stream can't be had or a cut would come too late.
 * Too late is told when the server has the copy's first piece ready for a new start, and at the latest when all that was loaded is played.
 */
enum class Change { MADE, TOO_LATE, REFUSED }

/** A film that can go on as another stream while it plays. */
interface ChangingFilm {
    /** What the film is going to be, from when a change is asked for until it is on the screen. */
    val goingTo: StreamPlan?

    /**
     * Prepares [stream] and goes on in it, without a stop. [done] is called once, on the main thread: when the cut is made, or
     * won't be; not any more when the player lets go of the film.
     */
    fun goOnIn(stream: FilmStream, done: (Change) -> Unit)

    /** Calls a change off, as long as its cut isn't made. */
    fun stay()
}

/**
 * One film as one entry of the player's list, in stretches that play one after the other, each as another stream (D-167).
 * The next stretch is prepared while the film plays. Then the film is cut: the player goes from one stretch to the next as
 * it goes from one film to the next, and the download of the old one ends. The film's length and its place never change.
 *
 * For Media3 a stretch is a period of the entry. [goOnIn] and [stay] are called on the main thread; the rest runs on the
 * playback thread.
 */
@OptIn(UnstableApi::class)
class StretchSource(private val item: MediaItem, first: FilmStream, private val patienceMs: Long = 45_000) : CompositeMediaSource<Int>(), ChangingFilm {
    /** An open stream, and how many of its periods are in use. */
    private class Open(val id: Int, val stream: FilmStream, val source: MediaSource) {
        var timeline: Timeline? = null
        var periods = 0
        val isCopy get() = stream.plan is StreamPlan.Converted
    }

    private class Part(val uid: StretchUid, val open: Open) {
        val fromUs get() = uid.fromUs
        var period: StretchPeriod? = null

        /** Prepared before the cut; the player hasn't asked for it yet. */
        var ahead: StretchPeriod? = null
    }

    private class Coming(val open: Open, val untilMs: Long, val done: (Change) -> Unit) {
        var atUs = 0L
        var period: StretchPeriod? = null

        /** Too late for a cut: the film is to start again in it. */
        var startsAnew = false

        /** When the old stream's download was ended for it: what is loaded is all there is until the new one comes. */
        var oldEndedAtMs: Long? = null
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var playback: Handler? = null
    @Volatile override var goingTo: StreamPlan? = null
        private set

    private var newest = first
    private val opens = ArrayList<Open>()
    private var opened = 0
    private var parts = emptyList<Part>()

    /** Not played any more, after a jump back. A jump that was worked out before that may still lead there. */
    private var gone = emptyList<StretchUid>()
    private var coming: Coming? = null
    private var lengthUs = C.TIME_UNSET

    // As the player gave them with the last period it asked for.
    private lateinit var allocator: Allocator
    private var windowSequenceNumber = 0L

    override fun goOnIn(stream: FilmStream, done: (Change) -> Unit) {
        val told: (Change) -> Unit = { change -> main.post { done(change) } }
        playback?.post { begin(stream, told) } ?: told(Change.REFUSED)
    }

    override fun stay() {
        playback?.post { coming?.let { callOff(it, Change.REFUSED) } }
    }

    override fun getMediaItem() = item

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
        super.prepareSourceInternal(mediaTransferListener)
        playback = Handler(checkNotNull(Looper.myLooper()))
        val open = open(newest)
        parts = listOf(Part(StretchUid(0, 0), open))
        prepareChildSource(open.id, open.source)
    }

    override fun releaseSourceInternal() {
        playback?.removeCallbacksAndMessages(null)
        playback = null
        coming?.period?.let(::release)
        coming = null
        parts.forEach { part -> part.ahead?.let(::release) }
        parts = emptyList()
        gone = emptyList()
        opens.clear()
        opened = 0
        noteGoingTo()
        super.releaseSourceInternal()
    }

    /** Only the stream in use may report an error; one that is being prepared never stops the film. The super class asks them all. */
    @SuppressLint("MissingSuperCall")
    override fun maybeThrowSourceInfoRefreshError() = parts.last().open.source.maybeThrowSourceInfoRefreshError()

    override fun getMediaPeriodIdForChildMediaPeriodId(childSourceId: Int, mediaPeriodId: MediaPeriodId): MediaPeriodId? =
        parts.lastOrNull { it.open.id == childSourceId }?.let { mediaPeriodId.copyWithPeriodUid(it.uid) }

    override fun onChildSourceInfoRefreshed(childSourceId: Int, mediaSource: MediaSource, newTimeline: Timeline) {
        val open = opens.firstOrNull { it.id == childSourceId } ?: return
        open.timeline = newTimeline
        val change = coming
        if (change?.open === open) prepare(change) else if (parts.last().open === open) publish()
    }

    private fun publish() {
        val timeline = parts.last().open.timeline ?: return
        val window = timeline.getWindow(0, Timeline.Window())
        // The entry's length is that of the stream it began as, whatever the others say.
        if (parts.size == 1 && opened == 1 && !window.isPlaceholder) lengthUs = window.durationUs
        val inUse = parts.last().open.stream.plan
        refreshSourceInfo(StretchTimeline(item, timeline, lengthUs, parts.map { it.uid to it.open.stream.plan }, gone.map { it to inUse }))
    }

    override fun createPeriod(id: MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod {
        this.allocator = allocator
        windowSequenceNumber = id.windowSequenceNumber
        val uid = id.periodUid as StretchUid
        if (uid != parts.last().uid) onInTheSizeInUse(uid)
        val part = parts.last()
        val period = part.ahead ?: StretchPeriod(openPeriod(part.open, part.fromUs + startPositionUs), part.open.stream.line, part.fromUs)
        part.ahead = null
        part.period = period
        return period.forPlayer
    }

    /** A jump back before the last cut: from there on the film plays in the size it has now, and the stretches after it go. */
    private fun onInTheSizeInUse(from: StretchUid) {
        val last = parts.last()
        last.ahead?.let(::release)
        val all = parts.map { it.uid } + gone
        parts = parts.filter { it.fromUs < from.fromUs } + Part(from, last.open)
        gone = all - parts.map { it.uid }.toSet()
        playback?.post(::publish)
    }

    private fun openPeriod(open: Open, atUs: Long): MediaPeriod {
        open.periods++
        val id = MediaPeriodId(checkNotNull(open.timeline).getUidOfPeriod(0), windowSequenceNumber)
        return open.source.createPeriod(id, allocator, atUs)
    }

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        val period = (mediaPeriod as ClippingMediaPeriod).mediaPeriod as StretchPeriod
        parts.forEach { if (it.period === period) it.period = null }
        release(period)
        val last = parts.last()
        // A change goes on from the last stretch, and the player has left that one.
        if (last.period == null) coming?.let { callOff(it, Change.REFUSED) }
        if (parts.none { it.period != null }) {
            // The film was left: nothing is prepared for it any more.
            last.ahead?.let(::release)
            last.ahead = null
        }
        val inUse = last.open
        opens.filter { it !== inUse && it !== coming?.open && it.periods == 0 }.forEach(::close)
        noteGoingTo()
    }

    private fun release(period: StretchPeriod) {
        val open = opens.first { it.stream.line === period.line }
        open.source.releasePeriod(period.inner)
        open.periods--
    }

    private fun open(stream: FilmStream) = Open(opened++, stream, stream.open()).also { opens += it }

    private fun close(open: Open) {
        opens -= open
        releaseChildSource(open.id)
    }

    private fun begin(stream: FilmStream, done: (Change) -> Unit) {
        // The film may have been closed in this moment.
        val old = parts.lastOrNull()
        if (coming != null || old?.period == null || isAllHere(old)) return done(Change.REFUSED)
        val open = open(stream)
        val change = Coming(open, SystemClock.elapsedRealtime() + patienceMs, done)
        // From one copy to the other the old one ends at once: the line is wanted for the new one.
        if (old.open.isCopy && open.isCopy) end(old, change)
        coming = change
        noteGoingTo()
        prepareChildSource(open.id, open.source)
        watch(change)
    }

    /** The new stream is open: its period is prepared where the film is loaded to. */
    private fun prepare(change: Coming) {
        if (change.period != null) return
        val old = parts.last()
        val pieces = (change.open.timeline?.getWindow(0, Timeline.Window())?.manifest as? HlsManifest)?.mediaPlaylist?.segments
        fun startOfThePiece(us: Long) = pieces?.lastOrNull { it.relativeStartTimeUs <= us }?.relativeStartTimeUs ?: us
        change.atUs = startOfThePiece(loadedUs(old))
        if (change.open.isCopy) {
            val against = hindrance(change.atUs)
            if (against == Change.REFUSED) return callOff(change, against)
            if (against == Change.TOO_LATE) {
                // The piece for the new start is asked for all the same: the server may refuse it, and until it comes the film plays what is loaded.
                change.startsAnew = true
                change.atUs = startOfThePiece(checkNotNull(old.period).shownUs)
            }
            // Up to the cut it is all here. More of it would fill the line, and the piece would have to wait behind that.
            end(old, change)
        }
        val period = StretchPeriod(openPeriod(change.open, change.atUs), change.open.stream.line, 0)
        change.period = period
        period.openAhead(change.atUs) { if (change.startsAnew) callOff(change, Change.TOO_LATE) else cut(change, period) }
    }

    private fun end(old: Part, change: Coming) {
        old.open.stream.line.hold()
        change.oldEndedAtMs = SystemClock.elapsedRealtime()
    }

    private fun cut(change: Coming, next: StretchPeriod) {
        val old = parts.last()
        // The film's own file starts at a key frame, a copy at each of its pieces.
        val cutUs = if (change.open.isCopy) change.atUs else next.getAdjustedSeekPositionUs(loadedUs(old) - UNEVEN_US, SeekParameters.PREVIOUS_SYNC)
        hindrance(cutUs)?.let { return callOff(change, it) }
        if (!change.open.stream.suits(next.trackGroups)) return callOff(change, Change.REFUSED)
        next.startAt(cutUs)
        coming = null
        newest = change.open.stream
        parts = parts + Part(StretchUid(change.open.id, cutUs), change.open).also { it.ahead = next }
        noteGoingTo()
        publish()
        // Not before the player knows the new stretch: it would take the whole film for loaded and open the next one of the list.
        playback?.post {
            old.period?.cutAt(cutUs)
            change.done(Change.MADE)
        }
    }

    /** What is against a cut at [cutUs]; null when nothing is. */
    private fun hindrance(cutUs: Long): Change? {
        val old = parts.last()
        val period = checkNotNull(old.period)
        return when {
            isAllHere(old) -> Change.REFUSED
            // Too near to the picture, read past already, or past what is loaded (a jump meanwhile): the film would stop.
            cutUs <= old.fromUs || cutUs < period.shownUs + AHEAD_US || cutUs <= period.readUs || cutUs > loadedUs(old) -> Change.TOO_LATE
            else -> null
        }
    }

    /**
     * The rest of the film is here, and another size gains nothing. The player would start anew from its place for it, too: a
     * copy has a track without anything in it, which has been read to its end then.
     */
    private fun isAllHere(part: Part) = part.period?.bufferedPositionUs == C.TIME_END_OF_SOURCE

    private fun loadedUs(part: Part): Long {
        val inPart = checkNotNull(part.period).bufferedPositionUs
        return if (inPart == C.TIME_END_OF_SOURCE) lengthUs else part.fromUs + inPart
    }

    /** All that was loaded has been shown, nearly. */
    private fun isPlayedOut(part: Part) = !isAllHere(part) && loadedUs(part) < checkNotNull(part.period).shownUs + AHEAD_US

    private fun watch(change: Coming) {
        if (coming !== change) return
        try {
            val period = change.period
            if (period != null) period.maybeThrowPrepareError() else change.open.source.maybeThrowSourceInfoRefreshError()
        } catch (_: IOException) {
            return callOff(change, Change.REFUSED)
        }
        val now = SystemClock.elapsedRealtime()
        val hadTimeToRefuse = change.oldEndedAtMs?.let { now - it >= ANSWER_MS } == true
        when {
            // The film would stand still from here on, for as long as the server needs.
            hadTimeToRefuse && isPlayedOut(parts.last()) -> callOff(change, Change.TOO_LATE)
            now >= change.untilMs -> callOff(change, Change.REFUSED)
            else -> playback?.postDelayed({ watch(change) }, WATCH_MS)
        }
    }

    /** The film plays on as it was. */
    private fun callOff(change: Coming, why: Change) {
        coming = null
        change.period?.let(::release)
        close(change.open)
        parts.last().open.stream.line.letGo()
        noteGoingTo()
        change.done(why)
    }

    private fun noteGoingTo() {
        val lastCutIsAhead = parts.dropLast(1).any { it.period != null }
        goingTo = coming?.open?.stream?.plan ?: parts.lastOrNull()?.takeIf { lastCutIsAhead }?.open?.stream?.plan
    }
}

/** What the player knows a stretch by: it never changes, and it says where the stretch starts. */
private data class StretchUid(val number: Int, val fromUs: Long)

/**
 * One entry of the list, [lengthUs] long, with a period for each of its [stretches]; the rest is as its newest stream says
 * ([stream]). Those that are [gone] stand behind the entry's last period: nothing leads to them, but a place in them holds.
 */
@OptIn(UnstableApi::class)
private class StretchTimeline(
    private val item: MediaItem, private val stream: Timeline, private val lengthUs: Long,
    private val stretches: List<Pair<StretchUid, StreamPlan>>, private val gone: List<Pair<StretchUid, StreamPlan>>,
) : Timeline() {
    private val all = stretches + gone

    override fun getWindowCount() = 1
    override fun getPeriodCount() = all.size
    override fun getIndexOfPeriod(uid: Any) = all.indexOfFirst { it.first == uid }
    override fun getUidOfPeriod(periodIndex: Int) = all[periodIndex].first

    override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window =
        stream.getWindow(0, window, defaultPositionProjectionUs).also {
            it.mediaItem = item
            it.manifest = null
            it.firstPeriodIndex = 0
            it.lastPeriodIndex = stretches.lastIndex
            it.positionInFirstPeriodUs = 0
            it.durationUs = lengthUs
        }

    override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period {
        val (uid, plan) = all[periodIndex]
        val endUs = if (periodIndex < stretches.lastIndex) stretches[periodIndex + 1].first.fromUs else lengthUs
        return period.set(
            if (setIds) Stretch(uid.fromUs, plan) else null, if (setIds) uid else null, /* windowIndex = */ 0,
            if (endUs == C.TIME_UNSET) C.TIME_UNSET else endUs - uid.fromUs, /* positionInWindowUs = */ uid.fromUs,
            AdPlaybackState.NONE, stream.getWindow(0, Window()).isPlaceholder,
        )
    }
}
