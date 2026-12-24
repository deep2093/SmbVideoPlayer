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

/**
 * So long the server has to refuse a copy: a film that starts again for one that isn't to be had loses what is loaded for nothing.
 * A no comes at once, and with the copy's list the line has shown that it is free; without one the piece is being made.
 */
private const val ANSWER_MS = 3_000L

/** One stream a film can go on as. [suits] sees its tracks before the film goes on in it (playback thread); false, and it doesn't. */
@OptIn(UnstableApi::class)
class FilmStream(val plan: StreamPlan, val line: StretchLine, val suits: (TrackGroupArray) -> Boolean = { true }, val open: () -> MediaSource)

/** The film from [fromUs] on, as [plan]. */
data class Stretch(val fromUs: Long, val plan: StreamPlan)

/** The stretch on the screen; null for a film without stretches. */
@OptIn(UnstableApi::class)
fun Player.stretchOnScreen(): Stretch? =
    currentTimeline.takeIf { !it.isEmpty }?.getPeriod(currentPeriodIndex, Timeline.Period(), /* setIds = */ true)?.id as? Stretch

/** In one of its later stretches. Opened again the film is in one piece, and the place would be lost. */
private fun Player.isPastACut() = (stretchOnScreen()?.fromUs ?: 0) > 0

/** After an error the player opens its film again, at the place where it was. False when only a new player can. */
fun Player.openAgain(): Boolean {
    if (isPastACut()) return false
    val at = currentPosition.coerceAtLeast(0)
    prepare()
    seekTo(at)
    return true
}

/**
 * The player as the media session has it. Its "play" (a headset, the car) prepares a player that has stopped, by an error or by
 * the car's "stop", and the place in a film that has changed would be lost: instead it does what Retry on the screen does.
 */
@OptIn(UnstableApi::class)
fun Player.forSession(retry: () -> Unit): Player = object : ForwardingPlayer(this) {
    override fun prepare() = if (playerError != null || (playbackState == Player.STATE_IDLE && isPastACut())) retry() else super.prepare()
}

/**
 * How a change ended: made, or not and the film plays on as it was, because the stream can't be had or a cut would come too late.
 * Too late is told when the server has the copy's first piece ready for a new start, and at the latest when the film can't get on.
 * No answer: not even the copy's list has come. The line is gone, and a film that starts again would find nothing either.
 */
enum class Change { MADE, TOO_LATE, REFUSED, NO_ANSWER }

/** A film that can go on as another stream while it plays. */
interface ChangingFilm {
    /** What the film is going to be, from when a change is asked for until it is on the screen. */
    val goingTo: StreamPlan?

    /**
     * Prepares [stream] and goes on in it, without a stop. [done] is called once, on the main thread: when the cut is made, or
     * won't be; not any more when the player lets go of the film. It says whether the film starts again now: then no more of
     * this one is loaded.
     */
    fun goOnIn(stream: FilmStream, done: (Change) -> Boolean)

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
class StretchSource(
    private val item: MediaItem, first: FilmStream, private val patienceMs: Long = 45_000,
    /** So long the server may say nothing at all: one try for a new connection. */
    private val silenceMs: Long = 10_000,
) : CompositeMediaSource<Int>(), ChangingFilm {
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

    private class Coming(val open: Open, val done: (Change) -> Unit) {
        val beganAtMs = SystemClock.elapsedRealtime()

        /** When the server was asked for the copy's first piece. */
        var askedAtMs = 0L
        var atUs = 0L
        var period: StretchPeriod? = null

        /** Its first data has come in. */
        var isHere = false

        /** Too late for a cut: the film is to start again in it, as soon as it is here and the picture has come to where it begins. */
        var startsAnew = false

        /** Where the picture was at the last look. */
        var shownUs = C.TIME_UNSET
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

    override fun goOnIn(stream: FilmStream, done: (Change) -> Boolean) {
        val told: (Change) -> Unit = { change ->
            main.post {
                val loadsOn = !done(change) && change == Change.TOO_LATE
                // Unless the line is wanted for another copy by now.
                if (loadsOn) playback?.post { if (coming?.open?.isCopy != true) loadOn() }
            }
        }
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
        // The film may have been closed in this moment, or be opened anew after a jump.
        val old = parts.lastOrNull()
        if (coming != null || old?.period?.isPrepared != true || isAllHere(old)) return done(Change.REFUSED)
        val open = open(stream)
        // The line is wanted for the copy, and what it needs would have to wait behind all that still comes in of the old size.
        if (open.isCopy) old.open.stream.line.hold()
        val change = Coming(open, done)
        coming = change
        noteGoingTo()
        prepareChildSource(open.id, open.source)
        watch(change)
    }

    /** The new stream is open: its period is prepared where the film is loaded to. */
    private fun prepare(change: Coming) {
        if (change.period != null) return
        change.askedAtMs = SystemClock.elapsedRealtime()
        var atUs = startOfThePiece(change, loadedUs(parts.last()))
        if (change.open.isCopy) {
            val against = hindrance(atUs)
            if (against == Change.REFUSED) return callOff(change, against)
            if (against == Change.TOO_LATE) {
                // The piece for the new start is asked for all the same: the server may refuse it, and until it comes the film plays what is loaded.
                change.startsAnew = true
                if (atUs - shownUs() !in 0..AHEAD_US) atUs = startOfThePiece(change, shownUs())
            }
        }
        open(change, atUs)
    }

    /** Where the piece of a copy with [us] in it begins; the film's own file has no pieces. */
    private fun startOfThePiece(change: Coming, us: Long): Long {
        val pieces = (change.open.timeline?.getWindow(0, Timeline.Window())?.manifest as? HlsManifest)?.mediaPlaylist?.segments
        return pieces?.lastOrNull { it.relativeStartTimeUs <= us }?.relativeStartTimeUs ?: us
    }

    private fun open(change: Coming, atUs: Long) {
        change.period?.let(::release)
        change.atUs = atUs
        val period = StretchPeriod(openPeriod(change.open, atUs), change.open.stream.line, 0)
        change.period = period
        period.openAhead(atUs) {
            change.isHere = true
            if (change.startsAnew) startAnew(change) else cut(change, period)
        }
    }

    /** With what is loaded the film plays up to where the copy's piece begins. Before that it would need another one, which isn't made yet. */
    private fun startAnew(change: Coming) {
        change.startsAnew = true
        if (shownUs() >= change.atUs) callOff(change, Change.TOO_LATE)
    }

    private fun cut(change: Coming, next: StretchPeriod) {
        val old = parts.last()
        // The film's own file starts at a key frame (filmFileFactory sees to it), a copy at each of its pieces.
        val cutUs = if (change.open.isCopy) change.atUs else next.getAdjustedSeekPositionUs(loadedUs(old) - UNEVEN_US, SeekParameters.PREVIOUS_SYNC)
        hindrance(cutUs)?.let { return if (it == Change.TOO_LATE && change.open.isCopy) startAnew(change) else callOff(change, it) }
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

    /** Not from one copy to another: the device has its place on the server already, and keeps it. */
    private fun mayBeRefused() = !parts.last().open.isCopy

    /** What is against a cut at [cutUs]; null when nothing is. */
    private fun hindrance(cutUs: Long): Change? {
        val old = parts.last()
        val period = checkNotNull(old.period)
        return when {
            isAllHere(old) -> Change.REFUSED
            // Too near to the picture, read past already, or past what is loaded (a jump meanwhile): the film would stop.
            cutUs <= old.fromUs || cutUs < shownUs() + AHEAD_US || cutUs <= period.readUs || cutUs > loadedUs(old) -> Change.TOO_LATE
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

    /** The place on the screen. The last stretch may still lie ahead of it. */
    private fun shownUs() = parts.maxOf { it.period?.shownUs ?: 0 }

    /** The film won't get on with what is loaded: that has been shown, nearly, or the picture stands, and it takes more to get it going again. */
    private fun isStuck(change: Coming): Boolean {
        val shownUs = shownUs()
        val stands = shownUs == change.shownUs
        change.shownUs = shownUs
        val old = parts.last()
        val getsThere = !stands && shownUs < change.atUs && change.atUs <= loadedUs(old)
        return !isAllHere(old) && !getsThere && loadedUs(old) - shownUs < if (stands) AFTER_A_STALL_MS * 1_000L else AHEAD_US
    }

    private fun watch(change: Coming) {
        if (coming !== change) return
        try {
            val period = change.period
            if (period != null) period.maybeThrowPrepareError() else change.open.source.maybeThrowSourceInfoRefreshError()
        } catch (e: IOException) {
            return callOff(change, if (e.isNoConnection()) Change.NO_ANSWER else Change.REFUSED)
        }
        val now = SystemClock.elapsedRealtime()
        val isStuck = change.open.isCopy && isStuck(change)
        // Its list has come: the server is there, and a film that starts again finds it.
        val hasList = change.period != null
        val isAnswered = !mayBeRefused() || (hasList && (change.isHere || now - change.askedAtMs >= ANSWER_MS))
        when {
            change.isHere && shownUs() >= change.atUs -> return callOff(change, Change.TOO_LATE)
            // The film would stand still from here on, for as long as the server needs: nothing more is loaded of the old size.
            isStuck && isAnswered -> return callOff(change, Change.TOO_LATE)
            change.open.isCopy && !hasList && now - change.beganAtMs >= silenceMs -> return callOff(change, Change.NO_ANSWER)
            now - change.beganAtMs >= patienceMs -> return callOff(change, Change.REFUSED)
            // It never comes to where that piece begins, and the new start needs the one before.
            isStuck && change.period != null && shownUs() < change.atUs -> {
                change.startsAnew = true
                open(change, startOfThePiece(change, shownUs()))
            }
        }
        playback?.postDelayed({ watch(change) }, WATCH_MS)
    }

    /** The film plays on as it was. When it was too late, it may start again instead, and that is for [goOnIn]'s caller to say. */
    private fun callOff(change: Coming, why: Change) {
        coming = null
        change.period?.let(::release)
        close(change.open)
        if (why != Change.TOO_LATE) loadOn()
        noteGoingTo()
        change.done(why)
    }

    private fun loadOn() = parts.lastOrNull()?.open?.stream?.line?.letGo()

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
