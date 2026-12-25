package com.deepak.videolibrary.player

/**
 * Which finished picture the smoothing's worker makes next. A picture is thrown away when it comes too late, after all
 * the work for it was done, and a worker that has once fallen behind then stays behind for good. So a picture whose
 * time can no longer be reached is not made at all: the worker goes on with the first one that can be, a beat to
 * spare, and is in time again from there.
 *
 * Never left out: the first picture of a run, which Media3 waits for after a jump; anything past the last picture the
 * worker may go on with, or past the film's end; nothing while the player's place stands; and nothing when the worker
 * is more than five seconds behind.
 */
internal class SmoothingPace {
    /** By how much the output of the last decision would have come late, when the place moved; for the log. */
    var lateUs = 0L
        private set

    /**
     * The work the worker has saved itself by leaving outputs out, less the time it has waited for a free texture
     * since: had it left nothing out, it would be behind by so much more, and would have made up for it only while
     * it had time to spare.
     */
    var savedUs = 0L
        private set

    /** By how much the output that is made now would come late had the worker never left one out; 0 where that can't be told. */
    var lateWithoutUs = 0L
        private set

    /**
     * The output that is made now would have come too late had the worker never left one out. The watch judges a
     * second in which pictures were left out by these, so that it takes the level down no later than without.
     */
    val lateWithout: Boolean get() = lateWithoutUs > LATE_US

    /** The worker waited so long for a free texture: time to spare, in which it makes up for what it saved. */
    fun waited(us: Long) { savedUs = maxOf(0L, savedUs - us) }

    /**
     * The output to make: [index], or a later one. [placeUs] is the player's place when it last moved, on the clock of
     * the outputs' times ([timeOf]), and [placeAgeUs] how long ago that was ([PlaceSeen]); [costUs] what a picture
     * takes to make right now; [last] the last output the worker may go on with ([lastHeld], [lastSafe]);
     * [lastOfFilm] the film's last output once its end is known.
     */
    fun next(index: Int, placeUs: Long, placeAgeUs: Long, costUs: Long, last: Int, lastOfFilm: Int?, timeOf: (Int) -> Long): Int {
        lateUs = 0L
        lateWithoutUs = 0L
        if (index == 0 || placeUs == Long.MIN_VALUE || placeAgeUs > STANDS_AFTER_US) return index
        val doneUs = placeUs + placeAgeUs + costUs
        lateUs = doneUs - timeOf(index)
        var to = index
        if (lateUs > LATE_US && lateUs <= FAR_US) {
            val end = minOf(last, lastOfFilm ?: Int.MAX_VALUE)
            while (to < end && timeOf(to) < doneUs + MARGIN_US) to++
            savedUs = minOf(FAR_US, savedUs + (to - index) * costUs)
        }
        lateWithoutUs = doneUs - timeOf(to) + savedUs
        return to
    }

    companion object {
        /**
         * A picture that would come later than this is left out. The app's renderer throws a picture away from 8 to
         * 25 ms of lateness on, as it judges it at that moment.
         */
        const val LATE_US = 8_000L
        /**
         * A picture that would come later than this is made all the same: the film is then far from its place for
         * another reason, and a place that were told on another clock than the pictures' times could do no harm.
         */
        const val FAR_US = 5_000_000L
        /** The worker goes on with a picture that is due at least so long after the moment it will be done: one beat. */
        const val MARGIN_US = 16_667L
        /** The player's place stands when it has not moved for so long: its renderer tells it every hundredth of a second. */
        const val STANDS_AFTER_US = 50_000L
        /** The most that one picture counts into what a picture takes: the engine's call can also wait for a film picture. */
        const val MAX_COST_US = 33_333L
        /** The film pictures one arrival can bring into the engine's store: itself and the beats it fills. */
        const val MAX_PUSH = SmoothingBeat.MAX_FILL + 1

        /**
         * The last output the engine can make with [count] film pictures of a film of [fpsNum]/[fpsDen] a second, when
         * it reads [ahead] outputs ahead: it needs the film picture after the one an output lies at.
         */
        fun lastHeld(count: Int, fpsNum: Long, fpsDen: Long, ahead: Int): Int =
            ((count - 1).toLong() * SmoothingBeat.OUTPUT_RATE * fpsDen / fpsNum).toInt() - ahead

        /**
         * The last output the worker at [index] may go on with so that the engine's store stays in order. The store
         * holds its last [NativeSvpStream.SLOTS] film pictures and refuses one that was overwritten; film pictures
         * are let in while fewer than [credit] lie ahead of the one the worker's output is at, and one arrival brings
         * up to [MAX_PUSH]. The engine may still be reading, on its own threads, the film pictures of the outputs it
         * had begun: so the worker moves on by no more film pictures than leave those in the store.
         */
        fun lastSafe(index: Int, fpsNum: Long, fpsDen: Long, credit: Int): Int {
            val perSecond = SmoothingBeat.OUTPUT_RATE * fpsDen
            val at = index * fpsNum / perSecond
            val room = NativeSvpStream.SLOTS - MAX_PUSH - credit
            return (((at + room + 1) * perSecond - 1) / fpsNum).toInt() - 1
        }

        /**
         * What a picture takes to make at the moment, from what it was [before] and what the newest one [tookUs]: the
         * first one as it is, then each moves it by an eighth, so that one slow picture counts for little.
         */
        fun cost(before: Long, tookUs: Long): Long {
            val took = minOf(tookUs, MAX_COST_US)
            return if (before == 0L) took else before + (took - before) / 8
        }
    }
}

/**
 * The player's place as its renderer told it, and when it last changed by the device's clock. The worker asks how long
 * ago that was: a place that has not changed for a while stands (a pause, a film that loads). The first place told
 * after a start or a jump has not been seen to move yet.
 */
internal class PlaceSeen(val us: Long, private val atNs: Long, private val moved: Boolean) {
    /** This, or what follows when the renderer tells [placeUs] at [nowNs]. */
    fun then(placeUs: Long, nowNs: Long): PlaceSeen = if (placeUs == us) this else PlaceSeen(placeUs, nowNs, moved = us != Long.MIN_VALUE)

    fun ageUs(nowNs: Long): Long = if (!moved) Long.MAX_VALUE else maxOf(0L, (nowNs - atNs) / 1_000)

    companion object {
        val UNKNOWN = PlaceSeen(Long.MIN_VALUE, 0L, moved = false)
    }
}

/** True once: at the first output numbered [from] or later. The outputs' numbers can leave some out. */
internal class OnceFrom(private val from: Int) {
    private var done = false
    fun now(index: Int): Boolean = if (done || index < from) false else { done = true; true }
}
