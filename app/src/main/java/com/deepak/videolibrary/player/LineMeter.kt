package com.deepak.videolibrary.player

// Starting values, none of them a measurement (D-168).

/** A new connection starts slowly: its first bytes say little about the line. */
private const val FIRST_BYTES = 1L shl 20

/**
 * After a pause of the reader this much may lie ready: the network part takes it in by itself (OkHttp's window). A big film fills
 * the player's memory, and then the reader pauses again and again, for as long as it takes to play what it loads at once.
 */
private const val TAKEN_IN_BYTES = 16L shl 20
private const val PAUSE_NS = 50_000_000L

/** What lies ready is read in less time than this. A reader that has waited for longer since its pause waits for the line. */
private const val READY_NS = 200_000_000L

/** One reading: a second of waiting for data, or as many bytes as the kit's own speed test loads. */
private const val READING_NS = 1_000_000_000L
private const val READING_BYTES = 4L shl 20
private const val READINGS = 5
private const val LEAST_READINGS = 3

/** So long a reading says something about the line: as long as the kit keeps a speed. */
private const val OLD_NS = 600_000_000_000L

/** The growth is that of the last ten seconds, and known after five: of a big film little more than ten are loaded. */
private const val GROWTH_MS = 10_000L
private const val LEAST_GROWTH_MS = 5_000L
private const val STILL_LOOKS = 3

/**
 * How fast the line is, by the film's own transfers: only the time spent waiting for data counts, and the middle one of
 * the last readings, so one that is far off changes nothing. Written on the loading threads, read on the main thread.
 */
class LineMeter(private val nowNs: () -> Long = System::nanoTime) {
    private val readings = ArrayDeque<Long>()
    private var readAtNs = 0L
    private var bytes = 0L
    private var waitedNs = 0L

    /** Bit/s; null before three readings, and when the newest is old. */
    val bps: Long?
        @Synchronized get() {
            if (readings.size < LEAST_READINGS || nowNs() - readAtNs > OLD_NS) return null
            val sorted = readings.sorted()
            return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
        }

    /** How often it has forgotten: whatever else was seen of the line before the last time is old, too. */
    @Volatile var forgotten = 0
        private set

    /** What was known is old: nothing came in for a while, or it is another network. */
    @Synchronized fun forget() {
        forgotten++
        readings.clear()
        bytes = 0
        waitedNs = 0
    }

    @Synchronized private fun add(count: Int, beganNs: Long, endedNs: Long) {
        bytes += count
        waitedNs += endedNs - beganNs
        if (waitedNs < READING_NS && bytes < READING_BYTES) return
        if (endedNs - readAtNs > OLD_NS) readings.clear()
        readAtNs = endedNs
        readings += (bytes * 8 * 1_000_000_000.0 / maxOf(waitedNs, 1)).toLong()
        if (readings.size > READINGS) readings.removeFirst()
        bytes = 0
        waitedNs = 0
    }

    /** One request: its reads, one after the other. */
    inner class Transfer {
        private var first = FIRST_BYTES

        /** What may lie ready, and how long the reader has waited since its pause. */
        private var ready = 0L
        private var waitedNs = 0L
        private var lastNs: Long? = null

        fun read(count: Int, beganNs: Long, endedNs: Long) {
            if (lastNs?.let { beganNs - it > PAUSE_NS } == true) {
                ready = TAKEN_IN_BYTES
                waitedNs = 0
            }
            lastNs = endedNs
            waitedNs += endedNs - beganNs
            if (waitedNs >= READY_NS) ready = 0
            when {
                ready > 0 -> ready -= count
                first > 0 -> first -= count
                else -> add(count, beganNs, endedNs)
            }
        }
    }
}

/** How fast the loaded part of the film grows, against how fast it is played. Main thread, once a second. */
class Growth {
    private val looks = ArrayDeque<Pair<Long, Long>>()
    private var still = 0
    private var speed = 1f

    /** When something came in last, it was less than what was played. A slow line may hang, too: then it is still the same slow line. */
    private var slow = false

    /** Nothing came in for three looks in a row on a line that wasn't slow before: it is gone, and what was known about it is old. */
    val stoodStill: Boolean get() = still >= STILL_LOOKS && !slow

    /** Film loaded per film played over the last ten seconds; null without five seconds of loading in a row, at one speed. */
    fun look(atMs: Long, loadedToMs: Long, loading: Boolean, speed: Float): Float? {
        val last = looks.lastOrNull()?.second
        if (!loading || speed != this.speed || (last != null && loadedToMs < last)) forget()
        this.speed = speed
        if (!loading) return null
        still = if (loadedToMs == last) still + 1 else 0
        if (stoodStill) looks.clear()
        looks += atMs to loadedToMs
        while (looks.size > 2 && atMs - looks[1].first >= GROWTH_MS) looks.removeFirst()
        val (since, from) = looks.first()
        val gain = if (atMs - since < LEAST_GROWTH_MS) null else (loadedToMs - from) / ((atMs - since) * speed)
        if (still == 0) slow = gain != null && gain < 1f
        return gain
    }

    fun forget() {
        looks.clear()
        still = 0
        slow = false
    }
}
