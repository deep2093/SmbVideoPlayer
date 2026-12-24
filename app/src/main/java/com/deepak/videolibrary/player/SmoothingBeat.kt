package com.deepak.videolibrary.player

import kotlin.math.abs

/**
 * The beat of a film for the smoothing engine: which rate the film has, on which beat of a steady grid each of its
 * pictures falls, and when each of the engine's sixty outputs a second is shown. No Android and no OpenGL in here, so
 * that the PC's tests can reach every rule. Times in microseconds.
 *
 * The pictures come on Media3's graphics thread ([first], [settle], [pushes]); the smoothing's worker asks for the
 * outputs' times. The rate is settled before the worker starts.
 */
internal class SmoothingBeat {
    /** The film's rate as a fraction, as the engine is given it. */
    var fpsNum = 24L
        private set
    var fpsDen = 1L
        private set

    /** The time of the grid's beat 0. */
    @Volatile var firstUs = 0L
        private set

    /** The first picture of a stream: the grid begins with it. */
    fun first(timeUs: Long) { firstUs = timeUs }

    /**
     * The second picture, at [timeUs], settles the rate: the rate the file names ([fileRate], 0 when it names none), or
     * else the gap between the two pictures. Throws when the engine can't take the rate.
     */
    fun settle(fileRate: Double, timeUs: Long) {
        val measured = if (fileRate in SLOWEST..FASTEST) fileRate else 1_000_000.0 / (timeUs - firstUs)
        val nearest = KNOWN.minBy { abs(it.first.toDouble() / it.second - measured) }
        if (abs(nearest.first.toDouble() / nearest.second - measured) < measured * 0.01) {
            fpsNum = nearest.first; fpsDen = nearest.second
        } else { fpsNum = 1_000_000; fpsDen = timeUs - firstUs }
        check(measured in SLOWEST..FASTEST) { "Unsupported source frame rate" }
    }

    /**
     * How often the picture at [timeUs] goes into the engine, when [count] pictures went in before it. Phone cameras
     * record at a varying rate: every picture is snapped to the nearest beat of the steady grid. A picture landing on a
     * beat already filled is left out (0); missed beats are filled by pushing this picture more often. A gap of more
     * than [MAX_FILL] beats is a jump that Media3 didn't flush (pictures skipped while fast-forwarding or catching up,
     * or a quick seek): the grid then carries on from this picture.
     */
    fun pushes(timeUs: Long, count: Int): Int {
        var slot = Math.round((timeUs - firstUs) * fpsNum.toDouble() / (fpsDen * 1_000_000.0)).toInt()
        if (slot - count > MAX_FILL) {
            firstUs = timeUs - Math.round(count * fpsDen * 1_000_000.0 / fpsNum)
            slot = count
        }
        return if (slot < count) 0 else slot - count + 1
    }

    /** When the engine's output [index] is shown: sixty a second from the grid's beginning. */
    fun outputUs(index: Int): Long = firstUs + index * 1_000_000L / OUTPUT_RATE

    /** How many of the [count] film pictures that went in lie behind the output [index]. */
    fun consumed(index: Int, count: Int): Int = minOf(count, (index.toLong() * fpsNum / (OUTPUT_RATE * fpsDen)).toInt())

    /** Whether the output [index] lies past the film's last picture, at [lastUs]. */
    fun pastEnd(index: Int, lastUs: Long): Boolean = index > ((lastUs - firstUs) * OUTPUT_RATE + 999_999) / 1_000_000

    companion object {
        /** The engine's outputs a second. */
        const val OUTPUT_RATE = 60

        /** The slowest and the fastest film rate the engine takes. */
        const val SLOWEST = 10.0
        const val FASTEST = 61.0

        /** Longest gap (in film pictures, about a second) that is filled by repeating a picture. */
        const val MAX_FILL = 30

        private val KNOWN = listOf(24000L to 1001L, 24L to 1L, 25L to 1L, 28L to 1L, 30000L to 1001L, 30L to 1L, 50L to 1L, 60000L to 1001L, 60L to 1L)
    }
}
