package com.deepak.videolibrary.player

/**
 * How Android is asked to keep the smoothing's threads fast with its performance hint: "these threads have a piece of
 * work to do every so many milliseconds, and this is how long the last piece took". A device may do nothing with it;
 * what this device says it supports is written down for the log.
 */
internal object SmoothPace {
    /** A picture goes out every 16.7 ms. */
    const val BEAT_NS = 16_666_667L

    /**
     * The worker's part of that beat, which Android is asked to keep: half of it. The work for a picture is the
     * engine's call and the colour pass; the other half is left for Media3's stages and the screen.
     */
    const val TARGET_NS = BEAT_NS / 2

    enum class Hint {
        NONE,
        /** On the processor's way, as it always was: a beat as the time to keep, the engine's call as the work. */
        AS_BEFORE,
        /** On both ways: the worker's part of a beat as the time to keep, its whole work for a picture as the work. */
        WORK,
    }

    /** Which hint a run of the engine gives: [onTheChipToo] is the trial's choice. */
    fun hintFor(useGpu: Boolean, onTheChipToo: Boolean): Hint = when {
        onTheChipToo -> Hint.WORK
        !useGpu -> Hint.AS_BEFORE
        else -> Hint.NONE
    }

    /**
     * Once for each start of a player's smoothing: whether the device has the hint, how often it would like to hear of
     * the work ([hintRateNs]: null or below nought where it has none), and whether the chip's way gives it.
     */
    fun line(hintRateNs: Long?, hintOnTheChip: Boolean): String {
        val rate = hintRateNs?.takeIf { it > 0 }
        return SmoothLog.line("pace", "canHint" to (if (rate != null) 1 else 0), "hintRateMs" to (rate?.let { SmoothLog.msOf(it) } ?: "-"),
            "hint" to (if (hintOnTheChip) 1 else 0))
    }

    /** When a run of the engine asked for its hint: how many threads it named, the time it asked to keep, and whether Android gave a session. */
    fun sessionLine(run: Int, threads: Int, given: Boolean): String =
        SmoothLog.line("hint", "run" to run, "threads" to threads, "targetMs" to SmoothLog.msOf(TARGET_NS), "given" to (if (given) 1 else 0))
}
