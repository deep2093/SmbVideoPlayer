package com.deepak.videolibrary.player

import kotlin.math.abs

/**
 * The watch over the smoothing while a film plays: when its level goes down a step, when it comes up again, and what
 * heat allows. The player's screen asks it once a second and does what it says; nothing of Android is in here.
 *
 * After eight seconds of playing, three seconds in a row under 50 shown pictures take the level down a step; at the
 * lowest level a Snapdragon's graphics chip is left for the processor's engine. After two calm minutes, and at least
 * three minutes after the last step down, the level comes up a step towards the chosen one.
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
    )

    sealed interface Step {
        /** One level down, after seconds at about [fps] pictures. */
        data class Down(val to: Int, val fps: Int) : Step
        /** Too slow at the lowest level: on with the processor's engine. */
        object LeaveTheChip : Step
        data class Up(val to: Int) : Step
    }

    private var playingSince = 0L
    private var slow = 0
    private var calm = 0
    private var lastStepDown = 0L
    private var lastPosition = -1L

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
        if (s.shownFps < 50f) { slow++; calm = 0 } else { slow = 0; if (s.shownFps >= 57f) calm++ }
        if (slow >= 3) {
            slow = 0
            playingSince = 0L
            return when {
                s.level > 0 -> { lastStepDown = s.nowMs; Step.Down(s.level - 1, s.shownFps.toInt()) }
                s.canLeaveTheChip -> Step.LeaveTheChip
                else -> null
            }
        }
        if (calm >= 120 && s.level < s.target && s.nowMs - lastStepDown > 180_000L) {
            calm = 0
            playingSince = 0L
            return Step.Up(s.level + 1)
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
