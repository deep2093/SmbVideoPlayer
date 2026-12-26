package com.deepak.videolibrary.player

import kotlin.math.abs

/**
 * The watch over the smoothing while a film plays: when its level goes down a step, when it comes up again, and what
 * heat allows. The player's screen asks it once a second and does what it says; nothing of Android is in here.
 *
 * It counts the pictures that are missing from 60 a second; where the worker left pictures out because their time had
 * passed, those that would have come too late without that. More than ten missing in each of two seconds in a row,
 * or more than two a second on average over ten seconds, take the level down a step; a single bad second is a hiccup
 * and leads to nothing. At the smallest size a Snapdragon's graphics chip is left for the processor's engine. Where
 * no other engine is left either, a film that falls deep twice by the engine's own doing, in its own size, plays
 * without smoothing. After
 * two calm minutes, and at least three minutes after the last step down, the level comes up a step towards the chosen
 * one. Nothing is judged in the first three seconds after a start, a jump, a pause or a new run of the engine.
 *
 * A step is judged by the size that comes out of it for this film: levels that give the same size are passed over.
 * The size a step down left is the size that failed, but only when the engine itself was the cause in the seconds
 * that led to it ([enginesOwn]); the screen keeps it for the device. A film starts below such a size ([startLevel]),
 * and the watch goes up into it again only after ten calm minutes, once for each opened film; when it then holds for
 * five calm minutes, in use all the while and for a film of the same kind, it is forgotten. When that try fails as well the size is settled: no film goes up into it again
 * until the screen forgets it, which it does with a new app version.
 */
internal class SmoothingWatch {
    /** What one second of a film looked like. */
    data class Second(
        val nowMs: Long,
        /** The film plays and the engine has a stream. */
        val playing: Boolean,
        val speed: Float,
        /** The engine got film pictures in this second. */
        val fed: Boolean,
        val positionMs: Long,
        /** Pictures shown in this second, as a rate. */
        val shownFps: Float,
        /** The level in use, and the highest one the settings allow right now. */
        val level: Int,
        val target: Int,
        /** The engine runs on a Snapdragon's graphics chip, which can be left for the processor's engine. */
        val canLeaveTheChip: Boolean,
        /** The film's own size; 0 while it isn't known, and then a step is simply the next level. */
        val filmWidth: Int = 0,
        val filmHeight: Int = 0,
        /** The points of the size that failed on this device for this kind of film; 0 when none is kept. */
        val failedPixels: Long = 0,
        /** The film plays in its own size, not as a smaller copy: only then a calm second counts. */
        val fullSize: Boolean = true,
        /** The size that failed has failed again when it was tried from below: it is not tried any more. */
        val failedSettled: Boolean = false,
        /** Which run of the engine this is: a new one starts the wait anew. */
        val run: Int = 0,
        /** Film pictures the engine took in this second, and the film's own rate (0: not known). */
        val inputs: Int = 60,
        val filmFps: Float = 0f,
        /** How long the worker waited for a texture to come back in this second: time to spare. Its waits for the chip are not in it ([WorkerWaits]). */
        val workerWaitMs: Float = 0f,
        /** A panel of the player lies over the picture. */
        val panelOpen: Boolean = false,
        /** The film is an HDR film: a size that failed is kept for those and for the others apart. */
        val hdr: Boolean = false,
        /** At the look the engine had asked for a film picture and none had come yet: it waits for the film. */
        val asking: Boolean = false,
        /** The size the engine really works in; 0 while none is open. */
        val engineWidth: Int = 0,
        val engineHeight: Int = 0,
        /** Pictures the worker left out in this second because their time had passed ([SmoothingPace]). */
        val leftOut: Int = 0,
        /** Pictures that would have come too late had the worker never left one out, those left out among them; as a rate, like [shownFps]. */
        val lateWithout: Float = 0f,
    )

    sealed interface Step {
        /**
         * One step down, after seconds at about [fps] pictures; [failedPixels]: the points of the size that was left
         * and failed by the engine's own doing (0: not known, or not the engine's doing); [settled]: that size had
         * failed before and was being tried again.
         */
        data class Down(val to: Int, val fps: Int, val failedPixels: Long = 0, val settled: Boolean = false) : Step
        /** Too slow at the smallest size: on with the processor's engine. */
        object LeaveTheChip : Step
        data class Up(val to: Int) : Step
        /** The size that had failed holds now: it need not be kept any longer. */
        object Forget : Step
        /** The last step: too slow by the engine's own doing, nothing smaller is left and no other engine. This film plays without smoothing. */
        object Off : Step
    }

    /** One judged second: the missing pictures that count (a single second counts ten at most), whether the engine was their cause, and what was shown. */
    private class Judged(val missing: Float, val own: Boolean, val fps: Float)

    private var playingSince = 0L
    private var calm = 0
    private var lastStepDown = 0L
    private var lastPosition = -1L
    private var lastRun = 0
    private val window = ArrayDeque<Judged>()
    private var hardBefore: Judged? = null // the second before this one, if more than ten pictures were missing in it
    private var triedAgain = false // a size that failed was gone up into, once for this film
    private var trying = false // and is the size in use now
    private var tryingPixels = 0L
    private var tryingHdr = false
    private var deepFalls = 0 // by the engine's own doing where nothing smaller and no other engine is left
    private var deepFallAtMs = 0L

    fun second(s: Second): Step? {
        if (!s.playing) { rest(); return null }
        // Another speed than the film's own feeds the engine several times more pictures than it is built for, so it
        // always falls behind then. That says nothing about the level.
        if (s.speed != 1f) { rest(); return null }
        // The engine got no pictures at all: a lower level would not help.
        if (!s.fed) { rest(); return null }
        // A jump starts the engine anew, which is slow for a moment.
        val jumped = lastPosition >= 0 && abs(s.positionMs - lastPosition - 1000L) > 2500L
        lastPosition = s.positionMs
        if (jumped) { rest(); return null }
        // So does everything else that opens the engine anew: another level, a turned screen, the way back from the background.
        if (s.run != lastRun) { lastRun = s.run; deepFalls = 0; rest() }
        if (playingSince == 0L) playingSince = s.nowMs
        if (s.nowMs - playingSince < WAIT_MS) return null

        // Where the worker left pictures out, the second is judged as it had been without that: every picture that
        // would have come too late then is missing. So where it has to leave out second after second, the level
        // goes down as soon as without leaving out, though more pictures are shown on the way. A second in which
        // nothing was left out is judged by what was shown alone: a size that is short by a hair, where one is left
        // out now and then, goes down later, by the rule for ten seconds, or not at all.
        val without = if (s.leftOut > 0) minOf(s.lateWithout, 60f) else 0f
        val missing = maxOf(60f - s.shownFps, without).coerceAtLeast(0f)
        val hard = missing > HARD
        if (hard) calm = 0 else if (s.shownFps >= CALM_FPS && s.fullSize) calm++
        val judged = Judged(minOf(missing, HARD), enginesOwn(s), s.shownFps)
        window.addLast(judged)
        if (window.size > WINDOW) window.removeFirst()
        val before = hardBefore
        hardBefore = if (hard) judged else null

        // A size that is tried again counts as tried only while it is the size in use, for a film of the same kind.
        val inUse = if (s.engineWidth > 0 && s.engineHeight > 0) s.engineWidth.toLong() * s.engineHeight
            else pixelsAt(s.level, s.filmWidth, s.filmHeight)
        if (trying && (s.hdr != tryingHdr || inUse < tryingPixels)) trying = false

        // Two seconds in a row with more than ten pictures missing, or more than two a second over ten seconds.
        val fall = hard && before != null
        val drift = window.size == WINDOW && window.sumOf { it.missing.toDouble() } > DRIFT
        if (fall || drift) {
            val engines = (fall && before!!.own && judged.own) ||
                (drift && window.filter { it.own }.sumOf { it.missing.toDouble() } > DRIFT)
            val fps = if (fall) (before!!.fps + judged.fps) / 2 else window.sumOf { it.fps.toDouble() }.toFloat() / window.size
            window.clear()
            hardBefore = null
            playingSince = 0L
            val triedAndFailed = trying
            trying = false
            val smaller = below(s.level, s.filmWidth, s.filmHeight)
            return when {
                smaller != null -> {
                    deepFalls = 0
                    lastStepDown = s.nowMs
                    // The size that failed is the one the engine really worked in.
                    Step.Down(smaller, fps.toInt(), if (engines) inUse else 0, settled = triedAndFailed && engines)
                }
                s.canLeaveTheChip -> { deepFalls = 0; Step.LeaveTheChip }
                // The last step takes smoothing from the whole film: only after two deep falls by the engine's own
                // doing, in the film's own size. A film that misses a few pictures keeps its smoothing.
                // The two belong together: in one run of the engine, within a minute.
                fall && engines && s.fullSize && fps < OFF_FPS -> {
                    deepFalls = if (deepFalls > 0 && s.nowMs - deepFallAtMs <= DEEP_FALLS_WITHIN_MS) deepFalls + 1 else 1
                    deepFallAtMs = s.nowMs
                    if (deepFalls >= 2) Step.Off else null
                }
                else -> null
            }
        }
        if (trying && calm >= FORGET_AFTER) { trying = false; calm = 0; return Step.Forget }
        val larger = above(s.level, s.target, s.filmWidth, s.filmHeight)
        if (larger != null && s.nowMs - lastStepDown > 180_000L) {
            val failedBefore = s.failedPixels > 0 && pixelsAt(larger, s.filmWidth, s.filmHeight) >= s.failedPixels
            if (!failedBefore && calm >= 120) { calm = 0; playingSince = 0L; return Step.Up(larger) }
            if (failedBefore && !triedAgain && !s.failedSettled && calm >= TRY_AGAIN_AFTER) {
                calm = 0; playingSince = 0L; triedAgain = true; trying = true
                tryingPixels = pixelsAt(larger, s.filmWidth, s.filmHeight); tryingHdr = s.hdr
                return Step.Up(larger)
            }
        }
        return null
    }

    /** The chip's driver stalled and the screen changed the engine: the wait runs anew. */
    fun stalled() { playingSince = 0L }

    private fun rest() { playingSince = 0L; calm = 0; window.clear(); hardBefore = null }

    /**
     * Heat's cap on the level: lowered at once when the device gets warmer. Raised a step after ninety calm seconds,
     * and then only at a quiet moment, when a film starts, jumps or stands still: in the middle of a film the change
     * of size would be seen.
     */
    class Heat {
        private var calmSince = 0L

        /**
         * The cap as smoothing begins, when a player opens or smoothing is switched on: what heat allows now, more
         * or less than before, because nothing smoothed has been shown yet. A step up waits its calm time from here.
         */
        fun begin(allowed: Int): Int {
            calmSince = 0L
            return allowed
        }

        /** The cap from now on, given what heat allows now, what the cap is, and whether now is a [quiet] moment. */
        fun cap(nowMs: Long, allowed: Int, cap: Int, quiet: Boolean): Int {
            if (allowed < cap) { calmSince = 0L; return allowed }
            if (allowed == cap) { calmSince = 0L; return cap }
            if (calmSince == 0L) { calmSince = nowMs; return cap }
            if (nowMs - calmSince <= 90_000L || !quiet) return cap
            calmSince = 0L
            return minOf(allowed, cap + 1)
        }
    }

    companion object {
        /** Nothing is judged for so long after a start, a jump, a pause or a new run of the engine. */
        const val WAIT_MS = 3000L
        /** More missing pictures than this make a hard second; and a single second counts no more than this over ten. */
        const val HARD = 10f
        /** Seconds looked back over, and the missing pictures in them that are too many. */
        const val WINDOW = 10
        const val DRIFT = 20.0
        /** From here on a second is calm. */
        const val CALM_FPS = 58f
        /** A fall is deep when fewer pictures than this were shown; two of them within so long take smoothing from the film. */
        const val OFF_FPS = 45f
        const val DEEP_FALLS_WITHIN_MS = 60_000L
        /** Calm seconds before a size that failed is gone up into again, and calm seconds it then has to hold to be forgotten. */
        const val TRY_AGAIN_AFTER = 600
        const val FORGET_AFTER = 300

        /**
         * Whether the engine itself was the cause of what is missing in this second: it did not wait for the film,
         * its worker had no time to spare, and no panel lay over the picture. It did not wait for the film when the
         * film's pictures came at the film's own rate (20 a second where the rate isn't known), or when fewer came
         * and it had not asked for one: an engine that is too slow takes them only as fast as it gets through them.
         * A film that arrives slowly, or a worker that waits for the screen to give its pictures back, says nothing
         * about the size.
         */
        fun enginesOwn(s: Second): Boolean {
            val atItsRate = if (s.filmFps > 0f) s.inputs >= 0.9f * s.filmFps else s.inputs >= 20
            return (atItsRate || !s.asking) && s.workerWaitMs <= 200f && !s.panelOpen
        }

        /**
         * The highest level the device check's [stored] answer allows, for every film alike; 1080p until the check has
         * run. An earlier version stored "720p" also for a check that could not run: where nothing in the stored text
         * shows that a level was measured, that is no answer.
         */
        fun allowedByCheck(stored: String?): Int {
            val level = stored?.substringBefore('|')?.toIntOrNull() ?: return 2
            if (level == 0 && listOf("FAIL", "HANG", "lab process killed").none { it in stored }) return 2
            return level.coerceIn(0, 3)
        }

        /**
         * A graphics chip that is allowed less than this share of its top clock is held back: the device is warm.
         * The share counts against the chip's own top clock ([DeviceHeat.share]), not against what a power-saving
         * profile leaves of it. Where such a profile holds the chip at 902 of 1,300 MHz (Samsung's "Light": 0.69),
         * the share is under this limit all the time, so smooth playback is worked in 900p at most there, cool or warm.
         */
        const val WARM_BEGINS = 0.7f
        /** From this share on it is held back no longer. Between the two nothing changes: warm stays warm, cool stays cool. */
        const val WARM_ENDS = 0.85f

        /**
         * The highest level heat leaves in the power mode [powerMode]: 0 = Battery (at most 900p, lowered soonest),
         * 1 = Balanced, 2 = Quality (lowered further only when the device is getting seriously hot). A warm device
         * plays 900p at most in every mode, so that the size is smaller before the engine falls behind. Where the
         * device tells an app how much of its top clock the graphics chip is allowed ([chipShare]), warm begins
         * under [WARM_BEGINS] and ends at [WARM_ENDS]; in between it is what it was, which the [cap] in force
         * tells (900p or lower: warm). Where the device doesn't tell (null), warm is Android's heat [status] from 1 on.
         */
        fun allowedByHeat(powerMode: Int, status: Int, chipShare: Float?, cap: Int): Int {
            val byStatus = when (powerMode) {
                2 -> when { status >= 4 -> 0; status >= 3 -> 1; else -> 3 }
                1 -> when { status >= 3 -> 0; status >= 2 -> 1; else -> 3 }
                else -> when { status >= 2 -> 0; else -> 1 }
            }
            return if (heldBack(status, chipShare, before = cap <= 1)) minOf(byStatus, 1) else byStatus
        }

        private fun heldBack(status: Int, chipShare: Float?, before: Boolean): Boolean =
            if (chipShare == null) status >= 1 else chipShare < WARM_BEGINS || (chipShare < WARM_ENDS && before)

        /**
         * Whether the device is warm: its graphics chip is held back, by the same two limits as in [allowedByHeat], or
         * Android's heat [status] is 2 or more. Between the limits it is what it was [before].
         */
        fun warm(status: Int, chipShare: Float?, before: Boolean): Boolean = status >= 2 || heldBack(status, chipShare, before)

        /**
         * The size a picture of [width] x [height] is worked in within [box]: fitted in keeping its shape, never
         * enlarged, in fours. An upright picture gets the box turned the same way, and no size is larger than the
         * engine takes with its margin: an upright film at the top level is worked in 2144 high, not 2560.
         */
        fun fit(box: IntArray, width: Int, height: Int): IntArray {
            val turned = if (height > width) intArrayOf(box[1], box[0]) else box
            // What the engine takes, less the margin its picture has around the film.
            val max = intArrayOf(
                minOf(turned[0], NativeSvpStream.MAX_WIDTH - 2 * EngineMargin.POINTS), minOf(turned[1], NativeSvpStream.MAX_HEIGHT - 2 * EngineMargin.POINTS),
            )
            val scale = minOf(1.0, max[0].toDouble() / width, max[1].toDouble() / height)
            return intArrayOf(maxOf(4, (width * scale).toInt() and -4), maxOf(4, (height * scale).toInt() and -4))
        }

        /** The points of the size that [level] gives for a film of [width] x [height]; 0 while the film's size isn't known. */
        fun pixelsAt(level: Int, width: Int, height: Int): Long {
            if (width <= 0 || height <= 0) return 0
            val size = fit(NativeSvpTuning.levelSize(level), width, height)
            return size[0].toLong() * size[1]
        }

        /** The next level under [level] that gives a smaller size for this film; none when there is no smaller one. */
        fun below(level: Int, width: Int, height: Int): Int? {
            if (width <= 0 || height <= 0) return (level - 1).takeIf { it >= 0 }
            val now = pixelsAt(level, width, height)
            return (level - 1 downTo 0).firstOrNull { pixelsAt(it, width, height) < now }
        }

        /** The next level over [level], up to [target], that gives a larger size for this film. */
        fun above(level: Int, target: Int, width: Int, height: Int): Int? {
            if (width <= 0 || height <= 0) return (level + 1).takeIf { it <= target }
            val now = pixelsAt(level, width, height)
            return (level + 1..target).firstOrNull { pixelsAt(it, width, height) > now }
        }

        /** The level a film starts at: [target], or the highest one under it whose size is smaller than the one that failed. */
        fun startLevel(target: Int, width: Int, height: Int, failedPixels: Long): Int {
            if (failedPixels <= 0 || width <= 0 || height <= 0) return target
            return (target downTo 0).firstOrNull { pixelsAt(it, width, height) < failedPixels } ?: 0
        }
    }
}
