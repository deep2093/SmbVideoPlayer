package com.deepak.videolibrary.player

/** What [Lateness] gathered in one stretch. Times in microseconds, positive = early, negative = late; null = nothing to say. */
internal data class LateSecond(
    /** How often Media3 asked. */
    val looks: Int = 0,
    /** The smallest answer of all. */
    val lookMinUs: Long? = null,
    /** Pictures whose judging ended in the stretch. */
    val pics: Int = 0,
    /** Of each such picture's last answer: the smallest, and the middle one. */
    val picMinUs: Long? = null,
    val picMedUs: Long? = null,
    /** Pictures whose last answer was more than 8 ms / more than 25 ms late. */
    val late8: Int = 0,
    val late25: Int = 0,
    /** Pictures Media3 showed all the same: over 30 ms late, after 100 ms without one. */
    val forced: Int = 0,
)

/**
 * How late the pictures are, as Media3 judges them: it asks how early the waiting picture is, again at every look
 * (about every 10 ms), and names no picture. It doesn't ask at a pause, for a stream's first picture, or without a surface.
 *
 * A picture's number falls as the clock runs. The next picture stands a beat further from the clock, so a number that
 * lies clearly above what the clock alone would give belongs to the next one, and the one before has had its last
 * answer. (Told this way only up to about twice the normal speed: beyond it a beat is shorter than [NEXT_US].)
 *
 * Asked on Media3's playback thread, read on the main thread; nothing here waits for anything.
 */
internal class Lateness {
    private var looks = 0
    private var lookMinUs = Long.MAX_VALUE
    private var pics = 0
    private var late8 = 0
    private var late25 = 0
    private var forced = 0
    private val lastAnswers = LongArray(KEEP) // of the newest pictures, as a ring
    private var open = false
    private var openUs = 0L
    private var openAtNs = 0L

    /** How many last answers are kept for the middle one. */
    internal val kept: Int @Synchronized get() = minOf(pics, KEEP)

    /** Media3 looked at the waiting picture: it is [earlyUs] early (negative: late) at [nowNs]. */
    @Synchronized
    fun look(earlyUs: Long, nowNs: Long) {
        if (open && earlyUs - (openUs - (nowNs - openAtNs) / 1000) > NEXT_US) close()
        open = true
        openUs = earlyUs
        openAtNs = nowNs
        if (looks < Int.MAX_VALUE) looks++ // nobody may be reading for a long time
        if (earlyUs < lookMinUs) lookMinUs = earlyUs
    }

    /** Media3 showed a late picture all the same. */
    @Synchronized fun forced() { forced++ }

    /** A jump: the picture that was being judged is gone, and counts for nothing. */
    @Synchronized fun reset() { open = false }

    /** What was gathered since the last call. The picture still being judged goes on into the next stretch. */
    @Synchronized
    fun take(): LateSecond {
        val answers = lastAnswers.copyOf(minOf(pics, KEEP)).apply { sort() }
        val second = LateSecond(
            looks = looks,
            lookMinUs = lookMinUs.takeIf { looks > 0 },
            pics = pics,
            picMinUs = answers.firstOrNull(),
            picMedUs = answers.getOrNull(answers.size / 2),
            late8 = late8, late25 = late25, forced = forced,
        )
        looks = 0; lookMinUs = Long.MAX_VALUE; pics = 0; late8 = 0; late25 = 0; forced = 0
        return second
    }

    private fun close() {
        lastAnswers[pics % KEEP] = openUs
        if (pics < Int.MAX_VALUE) pics++
        if (openUs < -8_000) late8++
        if (openUs < -25_000) late25++
    }

    companion object {
        /** So far above the clock's own fall, and it is the next picture: half a beat of 60 a second. */
        const val NEXT_US = 8_000L
        /** Last answers kept for one stretch; a second has about 60. */
        const val KEEP = 256
    }
}
