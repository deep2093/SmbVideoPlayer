package com.deepak.videolibrary.player

import kotlin.math.abs

/** A film's rate as a fraction: [num] pictures in [den] seconds. */
internal data class Rate(val num: Long, val den: Long) {
    val perSecond: Double get() = num.toDouble() / den
    /** How long one picture lasts, in microseconds. */
    val pictureUs: Double get() = 1_000_000.0 * den / num
}

/** What the second picture settled. */
internal enum class Settled {
    /** The film goes through the engine. */
    ENGINE,
    /** The film has 50 pictures a second or more: it moves smoothly by itself, and is better left alone. */
    SMOOTH_ALREADY,
    /** The engine can't take this rate. */
    UNSUPPORTED,
}

/**
 * The beat of a film for the smoothing engine: which rate the film has, on which beat of a steady grid each of its
 * pictures falls, and when each of the engine's sixty outputs a second is shown. No Android and no OpenGL in here, so
 * that the PC's tests can reach every rule. Times in microseconds.
 *
 * The pictures come on Media3's graphics thread ([first], [settle], [pushes]); the smoothing's worker asks for the
 * outputs' times. The rate is settled before the worker starts.
 */
internal class SmoothingBeat {
    /** The film's rate, as the engine is given it. */
    var rate = Rate(24, 1)
        private set
    val fpsNum: Long get() = rate.num
    val fpsDen: Long get() = rate.den

    /**
     * The rate measured while the film plays, once some seconds of even pictures have shown it; null before. It tells
     * apart what one gap can't (24 from 23.976), and is meant for the film's next opening: the engine in use keeps its rate.
     */
    @Volatile var measured: Rate? = null
        private set

    /**
     * Whether two seconds of even pictures have shown 50 a second or more: such a film moves smoothly by itself. One gap
     * in whole milliseconds can't show it (it is 5 to 6 % wide at these rates).
     */
    val alreadySmooth: Boolean get() = averagePerSecond >= SMOOTH_ALREADY

    @Volatile private var averagePerSecond = 0.0 // over the first two seconds of the measuring, 0 before
    private var seenUs = 0L // the picture before
    private var windowFromUs = 0L // the measuring's first picture, and how many came since
    private var windowPictures = 0

    /** The time of the grid's beat 0. */
    @Volatile var firstUs = 0L
        private set

    /** The first picture after an opening or a jump: the grid and the measuring begin with it. */
    fun first(timeUs: Long) {
        firstUs = timeUs
        seenUs = timeUs
        windowFromUs = timeUs
        windowPictures = 0
        averagePerSecond = 0.0
    }

    /** The measured rate, handed once to whoever keeps it for the film's next opening; null when there is no new one. */
    fun takeMeasured(): Rate? = measured.also { measured = null }

    /**
     * The second picture, at [timeUs], settles the rate. In this order: the rate the file names ([fileRate], 0 when it
     * names none); the rate [remembered] from measuring this film before; the gap between the two pictures. A rate of
     * 50 or more that is known for certain (from the file, or measured before) says the film is smooth already; a rate
     * guessed from one gap never does.
     */
    fun settle(fileRate: Double, timeUs: Long, remembered: Rate? = null): Settled {
        val gapUs = timeUs - firstUs
        val named = fileRate in SLOWEST..FASTEST
        rate = when {
            named -> KNOWN.minBy { abs(it.perSecond - fileRate) }.takeIf { abs(it.perSecond - fileRate) < fileRate * 0.01 } ?: Rate(1_000_000, gapUs)
            remembered != null -> remembered
            else -> fromGap(gapUs)
        }
        val known = if (named) fileRate else remembered?.perSecond
        return when {
            known != null && known >= SMOOTH_ALREADY -> Settled.SMOOTH_ALREADY
            (known ?: rate.perSecond) !in SLOWEST..FASTEST -> Settled.UNSUPPORTED
            else -> Settled.ENGINE
        }
    }

    /**
     * The rate from one gap: the known rate whose picture is as long as the gap, to a millisecond. Two rates 0.1 % apart
     * (24 and 23.976) can't be told apart by a gap in whole milliseconds, as an MKV file has them: then the one with 1001
     * below the line is taken, which most films have. A gap that fits no known rate is its own rate.
     */
    private fun fromGap(gapUs: Long): Rate {
        val nearest = KNOWN.filter { abs(it.pictureUs - gapUs) < 1000.0 }.minByOrNull { abs(it.pictureUs - gapUs) } ?: return Rate(1_000_000, gapUs)
        return if (gapUs % 1000 == 0L) SISTERS[nearest] ?: nearest else nearest
    }

    /**
     * Measures on: over [MEASURE_US] of pictures without a hole the average gap is exact enough to tell 24 from 23.976
     * (whole milliseconds are 1 ms off at most over the stretch, the two rates 4 ms).
     */
    private fun measure(timeUs: Long) {
        val gapUs = timeUs - seenUs
        seenUs = timeUs
        if (gapUs <= 0 || gapUs > rate.pictureUs * 1.5) { // a hole would make the average too long
            windowFromUs = timeUs; windowPictures = 0
            return
        }
        windowPictures++
        val spanUs = timeUs - windowFromUs
        if (spanUs >= SMOOTH_US && averagePerSecond == 0.0) averagePerSecond = 1_000_000.0 * windowPictures / spanUs
        if (spanUs < MEASURE_US) return
        val averageUs = spanUs.toDouble() / windowPictures
        KNOWN.minBy { abs(it.pictureUs - averageUs) }.takeIf { abs(it.pictureUs - averageUs) < it.pictureUs * 0.0004 }?.let { measured = it }
        windowFromUs = timeUs; windowPictures = 0
    }

    /**
     * How often the picture at [timeUs] goes into the engine, when [count] pictures went in before it. Phone cameras
     * record at a varying rate: every picture is snapped to the nearest beat of the steady grid. A picture landing on a
     * beat already filled is left out (0); missed beats are filled by pushing this picture more often. A gap of more
     * than [MAX_FILL] beats is a jump that Media3 didn't flush (pictures skipped while fast-forwarding or catching up,
     * or a quick seek): the grid then carries on from this picture.
     */
    fun pushes(timeUs: Long, count: Int): Int {
        measure(timeUs)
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

        /** From this rate on a film moves smoothly by itself, and how long its pictures are counted to see that. */
        const val SMOOTH_ALREADY = 49.5
        const val SMOOTH_US = 2_000_000L

        /** How long the pictures are counted before the measured rate is settled. */
        const val MEASURE_US = 4_000_000L

        private val KNOWN = listOf(
            Rate(24000, 1001), Rate(24, 1), Rate(25, 1), Rate(28, 1), Rate(30000, 1001), Rate(30, 1),
            Rate(48000, 1001), Rate(48, 1), Rate(50, 1), Rate(60000, 1001), Rate(60, 1),
        )

        /** The rates a gap in whole milliseconds can't tell from their sister with 1001 below the line. */
        private val SISTERS = mapOf(
            Rate(24, 1) to Rate(24000, 1001), Rate(30, 1) to Rate(30000, 1001), Rate(48, 1) to Rate(48000, 1001), Rate(60, 1) to Rate(60000, 1001),
        )
    }
}
