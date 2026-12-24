package com.deepak.videolibrary.player

/**
 * Which finished picture the smoothing's worker makes next. A picture is thrown away when it comes too late, after all
 * the work for it was done, and a worker that has once fallen behind then stays behind for good. So a picture whose
 * time can no longer be reached is not made at all: the worker goes on with the first one that can be, a beat to
 * spare, and is in time again from there.
 *
 * Never left out: the first picture of a run, which Media3 waits for after a jump; anything past the last picture the
 * engine holds the film pictures for, or past the film's end; nothing while the player's place stands; and nothing
 * when the worker is more than a second behind.
 */
internal class SmoothingPace {
    private var placeBefore = Long.MIN_VALUE

    /** By how much the output of the last decision would have come late, when the place moved; for the log. */
    var lateUs = 0L
        private set

    /**
     * The output to make: [index], or a later one. [placeUs] is the player's place on the clock of the outputs' times
     * ([timeOf]); [costUs] what a picture takes to make right now; [lastHeld] the last output the engine holds the
     * film pictures for; [lastOfFilm] the film's last output once its end is known.
     */
    fun next(index: Int, placeUs: Long, costUs: Long, lastHeld: Int, lastOfFilm: Int?, timeOf: (Int) -> Long): Int {
        val moves = placeBefore != Long.MIN_VALUE && placeUs > placeBefore
        placeBefore = placeUs
        lateUs = 0L
        if (index == 0 || !moves) return index
        val doneUs = placeUs + costUs
        lateUs = doneUs - timeOf(index)
        if (lateUs <= LATE_US || lateUs > FAR_US) return index
        val last = minOf(lastHeld, lastOfFilm ?: Int.MAX_VALUE)
        var to = index
        while (to < last && timeOf(to) < doneUs + MARGIN_US) to++
        return to
    }

    companion object {
        /** A picture that would come later than this is left out. Media3 throws one away from 30 ms on. */
        const val LATE_US = 8_000L
        /**
         * A picture that would come later than this is made all the same: so far behind Media3 skips to a key picture
         * itself, and a place that were told on another clock than the pictures' times could do no harm.
         */
        const val FAR_US = 1_000_000L
        /** The worker goes on with a picture that is due at least so long after the moment it will be done: one beat. */
        const val MARGIN_US = 16_667L

        /**
         * The last output the engine can make with [count] film pictures of a film of [fpsNum]/[fpsDen] a second, when
         * it reads [ahead] outputs ahead: it needs the film picture after the one an output lies at. Going on no
         * further than this also keeps the engine's store of film pictures safe: it holds its last
         * [NativeSvpStream.SLOTS] and refuses one that was overwritten, and the film pictures let in are counted from
         * the output the worker is at.
         */
        fun lastHeld(count: Int, fpsNum: Long, fpsDen: Long, ahead: Int): Int =
            ((count - 1).toLong() * SmoothingBeat.OUTPUT_RATE * fpsDen / fpsNum).toInt() - ahead

        /**
         * What a picture takes to make at the moment, from what it was [before] and what the newest one [tookUs]: the
         * first one as it is, then each moves it by an eighth, so that one slow picture counts for little.
         */
        fun cost(before: Long, tookUs: Long): Long = if (before == 0L) tookUs else before + (tookUs - before) / 8
    }
}
