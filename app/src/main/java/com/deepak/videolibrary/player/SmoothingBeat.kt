package com.deepak.videolibrary.player

import kotlin.math.abs

/** A film's rate as a fraction: [num] pictures in [den] seconds. */
internal data class Rate(val num: Long, val den: Long) {
    val perSecond: Double get() = num.toDouble() / den
    /** How long one picture lasts, in microseconds. */
    val pictureUs: Double get() = 1_000_000.0 * den / num
}

/** How a film picture goes into the engine: the picture [before] it that many times more, to fill missed beats, and itself [now] times (0 or 1). */
internal data class Push(val before: Int, val now: Int) {
    companion object {
        val ONCE = Push(0, 1)
        val NONE = Push(0, 0)
    }
}

/** What the second picture settled. */
internal enum class Settled {
    /** The film goes through the engine. */
    ENGINE,
    /** The film has about 60 pictures a second: it fits the screen already, and the engine has nothing to add. */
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
     * Whether two seconds of even pictures have shown about 60 a second: such a film fits the screen already. One gap
     * in whole milliseconds can't show it (it is 6 % wide at this rate).
     */
    val alreadySmooth: Boolean get() = averagePerSecond >= SMOOTH_ALREADY

    @Volatile private var averagePerSecond = 0.0 // over the first two seconds of the measuring, 0 before
    private var seenUs = 0L // the picture before
    private var windowFromUs = 0L // the measuring's first picture, and how many came since
    private var windowPictures = 0

    /**
     * The grid: the time of its beat 0. A jump that nobody flushed moves it; the outputs of the pictures before the jump
     * still wait in the engine and keep the grid they were made on, so each grid is kept with the output it begins at.
     */
    private class Grid(val fromOutput: Int, val firstUs: Long)

    @Volatile private var gridList = listOf(Grid(0, 0L))

    /** The time of beat 0 of the grid in use. */
    val firstUs: Long get() = gridList.last().firstUs

    /** How many grids are kept. */
    internal val grids: Int get() = gridList.size

    /** The first picture after an opening or a jump: the grid and the measuring begin with it. */
    fun first(timeUs: Long) {
        gridList = listOf(Grid(0, timeUs))
        seenUs = timeUs
        windowFromUs = timeUs
        windowPictures = 0
        averagePerSecond = 0.0
    }

    /** The measured rate, handed once to whoever keeps it for the film's next opening; null when there is no new one. */
    fun takeMeasured(): Rate? = measured.also { measured = null }

    /**
     * The second picture, at [timeUs], settles the rate. In this order: the rate the file names ([fileRate], 0 when it
     * names none); the rate [remembered] from measuring this film before, where the gap doesn't contradict it (a film can
     * change its rate on the way); the gap between the two pictures. A rate of
     * about 60 that is known for certain (from the file, or measured before) says the film is smooth already; a rate
     * guessed from one gap never does.
     */
    fun settle(fileRate: Double, timeUs: Long, remembered: Rate? = null): Settled {
        val gapUs = timeUs - firstUs
        val named = fileRate in SLOWEST..FASTEST
        val trusted = remembered?.takeIf { abs(it.pictureUs - gapUs) < 1000.0 }
        rate = when {
            named -> {
                val known = KNOWN.minBy { abs(it.perSecond - fileRate) }.takeIf { abs(it.perSecond - fileRate) < fileRate * 0.01 }
                when {
                    known == null -> unevenGrid(fileRate, gapUs)
                    saysTheName(fileRate, known, gapUs) -> Rate(Math.round(fileRate * 1000), 1000)
                    else -> known
                }
            }
            trusted != null -> trusted
            else -> fromGap(gapUs)
        }
        val known = if (named) fileRate else trusted?.perSecond
        return when {
            known != null && known >= SMOOTH_ALREADY -> Settled.SMOOTH_ALREADY
            (known ?: rate.perSecond) !in SLOWEST..FASTEST -> Settled.UNSUPPORTED
            else -> Settled.ENGINE
        }
    }

    /**
     * Whether the first gap says that a film really has the rate its file names, [fileRate], and not the [known] rate
     * a hair beside it (29.7 beside 29.97): the gap is exact, not in whole thousandths of a second, and it fits the
     * name to a tenth of a thousandth and the known rate not. A gap in whole thousandths can't tell the two apart.
     */
    private fun saysTheName(fileRate: Double, known: Rate, gapUs: Long): Boolean =
        gapUs % 1000 != 0L && abs(1_000_000.0 / fileRate - gapUs) < EXACT_US && abs(known.pictureUs - gapUs) >= EXACT_US

    /**
     * The grid of a film whose file names a rate beside every known one: the average of an uneven film (a phone's camera
     * that left pictures out), or a wrong figure for an even one. Of that average and the rate the first gap shows, the
     * faster one is the grid: on a grid slower than the pictures really come, pictures fall on beats already filled and
     * are left out, while a faster grid only has beats to fill. A gap faster than the engine takes doesn't count.
     */
    private fun unevenGrid(fileRate: Double, gapUs: Long): Rate {
        val average = Rate(Math.round(fileRate * 1000), 1000)
        val shown = fromGap(gapUs).takeIf { it.perSecond <= FASTEST } ?: return average
        return if (shown.perSecond > average.perSecond) shown else average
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
     * How the picture at [timeUs] goes into the engine, when [count] pictures went in before it. Phone cameras record
     * at a varying rate: every picture is snapped to the nearest beat of the steady grid. A picture landing on a beat
     * already filled is left out; missed beats are filled with the picture before, which stays on screen until this
     * one's time. A gap of more than [MAX_FILL] beats is a jump that Media3 didn't flush (pictures skipped while
     * fast-forwarding or catching up, or a quick seek), and more than the engine's ring has room for at once: nothing
     * is filled then, and the grid carries on from this picture.
     */
    fun pushes(timeUs: Long, count: Int): Push {
        measure(timeUs)
        val slot = Math.round((timeUs - firstUs) * fpsNum.toDouble() / (fpsDen * 1_000_000.0)).toInt()
        if (slot - count > MAX_FILL) {
            // The new grid begins with the first output behind the picture before the gap: the outputs between the two
            // pictures are blends towards this one, and belong just before it, not right behind the earlier one.
            val fromOutput = (maxOf(count - 1, 0).toLong() * OUTPUT_RATE * fpsDen / fpsNum).toInt() + 1
            gridList = (gridList + Grid(fromOutput, timeUs - Math.round(count * fpsDen * 1_000_000.0 / fpsNum))).takeLast(GRIDS)
            return Push.ONCE
        }
        return when {
            slot < count -> Push.NONE
            slot == count -> Push.ONCE
            else -> Push(before = slot - count, now = 1)
        }
    }

    /** When the engine's output [index] is shown: sixty a second from the beginning of the grid its pictures were put on. */
    fun outputUs(index: Int): Long {
        val all = gridList
        val grid = all.lastOrNull { it.fromOutput <= index } ?: all.first()
        return grid.firstUs + index * 1_000_000L / OUTPUT_RATE
    }

    /** How many of the [count] film pictures that went in lie behind the output [index]. */
    fun consumed(index: Int, count: Int): Int = minOf(count, (index.toLong() * fpsNum / (OUTPUT_RATE * fpsDen)).toInt())

    /** Whether the output [index] lies past the film's last picture, at [lastUs]. */
    fun pastEnd(index: Int, lastUs: Long): Boolean = index > lastOutput(lastUs)

    /** The film's last output: the one at its last picture, at [lastUs], or the first after it. */
    fun lastOutput(lastUs: Long): Int = (((lastUs - firstUs) * OUTPUT_RATE + 999_999) / 1_000_000).toInt()

    companion object {
        /** The engine's outputs a second. */
        const val OUTPUT_RATE = 60

        /** The slowest and the fastest film rate the engine takes. */
        const val SLOWEST = 10.0
        const val FASTEST = 61.0

        /**
         * Longest gap, in film pictures, that is filled by repeating the picture before it. The engine's ring holds 32
         * pictures, up to 12 wait in it, and it may still ask for a few behind those: 16 at once are safe.
         */
        const val MAX_FILL = 15

        /** How many grids are kept at most: only the outputs still waiting in the engine need an older one. */
        const val GRIDS = 8

        /**
         * From this rate on a film fits a screen of 60 already (59.94 and 60), and how long its pictures are counted to
         * see that. A film of 48 or 50 is below it on purpose: without the engine a screen of 60 would double one of
         * its pictures ten times a second.
         */
        const val SMOOTH_ALREADY = 59.0
        const val SMOOTH_US = 2_000_000L

        /** How near an exact gap lies to a rate's picture to fit it. */
        private const val EXACT_US = 100.0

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
