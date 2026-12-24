package com.deepak.videolibrary.player

import kotlin.math.abs

/**
 * The watch over the smoothing while a film plays: when its level goes down a step, when it comes up again, and what
 * heat allows. The player's screen asks it once a second and does what it says; nothing of Android is in here.
 *
 * After eight seconds of playing, three seconds in a row under 50 shown pictures take the level down a step; at the
 * lowest level a Snapdragon's graphics chip is left for the processor's engine. After two calm minutes, and at least
 * three minutes after the last step down, the level comes up a step towards the chosen one.
 *
 * A step is judged by the size that comes out of it for this film: levels that give the same size are passed over.
 * The size a step down left is the size that failed; the screen keeps it for the device. A film starts below such a
 * size ([startLevel]), and the watch goes up into it again only after ten calm minutes, once for each opened film;
 * when it then holds for five calm minutes it is forgotten. When that try fails as well the size is settled: no film
 * goes up into it again until the screen forgets it, which it does with a new app version.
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
    )

    sealed interface Step {
        /**
         * One step down, after seconds at about [fps] pictures; [failedPixels]: the points of the size that was left
         * (0: not known); [settled]: that size had failed before and was being tried again.
         */
        data class Down(val to: Int, val fps: Int, val failedPixels: Long = 0, val settled: Boolean = false) : Step
        /** Too slow at the lowest level: on with the processor's engine. */
        object LeaveTheChip : Step
        data class Up(val to: Int) : Step
        /** The size that had failed holds now: it need not be kept any longer. */
        object Forget : Step
    }

    private var playingSince = 0L
    private var slow = 0
    private var calm = 0
    private var lastStepDown = 0L
    private var lastPosition = -1L
    private var triedAgain = false // a size that failed was gone up into, once for this film
    private var trying = false // and is the size in use now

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
        if (playingSince == 0L) playingSince = s.nowMs
        if (s.nowMs - playingSince < 8000L) return null
        if (s.shownFps < 50f) { slow++; calm = 0 } else { slow = 0; if (s.shownFps >= 57f && s.fullSize) calm++ }
        if (slow >= 3) {
            slow = 0
            playingSince = 0L
            val triedAndFailed = trying
            trying = false
            val smaller = below(s.level, s.filmWidth, s.filmHeight)
            return when {
                smaller != null -> {
                    lastStepDown = s.nowMs
                    Step.Down(smaller, s.shownFps.toInt(), pixelsAt(s.level, s.filmWidth, s.filmHeight), settled = triedAndFailed)
                }
                s.canLeaveTheChip -> Step.LeaveTheChip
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
                return Step.Up(larger)
            }
        }
        return null
    }

    /** The chip's driver stalled and the screen changed the engine: the eight seconds run anew. */
    fun stalled() { playingSince = 0L }

    private fun rest() { playingSince = 0L; slow = 0; calm = 0 }

    /** Heat's cap on the level: lowered at once when the device gets warmer, raised a step after ninety calm seconds. */
    class Heat {
        private var calmSince = 0L

        /** The cap from now on, given what heat allows now and what the cap is. */
        fun cap(nowMs: Long, allowed: Int, cap: Int): Int {
            if (allowed < cap) { calmSince = 0L; return allowed }
            if (allowed == cap) { calmSince = 0L; return cap }
            if (calmSince == 0L) { calmSince = nowMs; return cap }
            if (nowMs - calmSince <= 90_000L) return cap
            calmSince = 0L
            return minOf(allowed, cap + 1)
        }
    }

    companion object {
        /** Calm seconds before a size that failed is gone up into again, and calm seconds it then has to hold to be forgotten. */
        const val TRY_AGAIN_AFTER = 600
        const val FORGET_AFTER = 300

        /**
         * The size a picture of [width] x [height] is worked in within [box]: fitted in keeping its shape, never
         * enlarged, in fours. An upright picture gets the box turned the same way.
         */
        fun fit(box: IntArray, width: Int, height: Int): IntArray {
            val max = if (height > width) intArrayOf(box[1], box[0]) else box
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

        /**
         * The highest level Android's heat [status] leaves in the power mode [powerMode]: 0 = Battery (at most 900p,
         * lowered soonest), 1 = Balanced, 2 = Quality (lowered only when the device is getting seriously hot).
         */
        fun allowedByHeat(powerMode: Int, status: Int): Int = when (powerMode) {
            2 -> when { status >= 4 -> 0; status >= 3 -> 1; else -> 3 }
            1 -> when { status >= 3 -> 0; status >= 2 -> 1; else -> 3 }
            else -> when { status >= 2 -> 0; else -> 1 }
        }
    }
}
