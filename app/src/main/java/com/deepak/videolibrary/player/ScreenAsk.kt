package com.deepak.videolibrary.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

/**
 * Which rate the player asks the screen for. While smooth playback (60) runs: the screen's mode nearest 60. For a
 * film that plays without it, is larger than the screen and whose rate goes into 120: the mode nearest 120, on a
 * screen that has one and also a mode of its own under 60. A screen with a mode of 48 can be put to that for a
 * film of 24, where a refresh the device misses costs 21 ms; at 120 each of the film's pictures stays for a whole
 * number of refreshes and a missed one costs 8 ms. A screen whose modes are 60 and 120 alone has no slow mode to be
 * kept from: it is left as it is, with the player library's own wish for the film's rate, and is not held at 120
 * for a whole film with nothing to gain. Every other film leaves the screen as it is.
 *
 * It also keeps the film that plays now, for the player's screen, which looks at the screen's mode anew when that
 * film's size or rate changes.
 */
internal object ScreenAsk {
    /** A mode whose rate lies within this of 60 or of 120 is the screen's 60 or its 120. */
    private const val NEAR = 2f

    /** The rate among the screen's [rates] that lies nearest [hz], when one lies within [NEAR] of it. */
    private fun near(rates: List<Float>, hz: Float): Float? = rates.minByOrNull { abs(it - hz) }?.takeIf { abs(it - hz) < NEAR }

    /**
     * The rate of the mode to ask for among the screen's [rates] at its size now; null: nothing is asked. With
     * smooth playback running ([sixty]) the one nearest 60; else, for a film that asks by itself ([film]), the one
     * nearest 120 and never 60, which would show its pictures unevenly.
     */
    fun wanted(sixty: Boolean, film: Boolean, rates: List<Float>): Float? = if (sixty) near(rates, 60f) else if (film) near(rates, 120f) else null

    /**
     * Whether a film that plays without smooth playback asks for the screen's mode nearest 120: a film of [width]
     * by [height] that is larger than the screen ([screenWidth] by [screenHeight], told either way up), whose
     * [rate] goes into 120 to within a hundredth (23.976, 24, 29.97, 30, 60), on a screen that has such a mode among
     * its [rates], and not while Android's battery saver is on. A film of more than 60 pictures a second is not
     * asked for here: the player gives those the screen's fastest mode, as it always did.
     *
     * And only on a screen that also has a mode of its own under 60 (48 or 30, say; a mode a little under 60 is its
     * 60). That is the kind of screen the system can put to a slow mode for a film, where each missed refresh costs
     * most, and the ask for 120 is what keeps it from that. A screen of 60 and 120 alone has no such mode: it is
     * not asked, no mode is set, and the player library's own wish for the film's rate stays in force.
     */
    fun filmAsks(width: Int, height: Int, rate: Float, screenWidth: Int, screenHeight: Int, rates: List<Float>, batterySaver: Boolean): Boolean {
        if (batterySaver || rate <= 0f || rate > FASTEST || near(rates, 120f) == null || rates.none { it <= 60f - NEAR }) return false
        val larger = maxOf(width, height) > maxOf(screenWidth, screenHeight) || minOf(width, height) > minOf(screenWidth, screenHeight)
        val times = 120f / rate
        return larger && Math.round(times) >= 1 && abs(times - Math.round(times)) < 0.01f
    }

    /** Up to this rate a film is one of the usual kind; above it the player has its own way with the screen. */
    private const val FASTEST = 61f

    /**
     * Whether a run that looked at the screen's mode puts the old mode back when it ends. A run for smooth playback
     * ([sixty]) does, as it always did; any other run only when it set a mode itself ([changed]), so that it never
     * writes over a mode another part of the player has set meanwhile.
     */
    fun putsBack(sixty: Boolean, changed: Boolean): Boolean = sixty || changed

    @Volatile private var filmWidth = 0
    @Volatile private var filmHeight = 0
    @Volatile private var filmRate = 0f
    /** The film's own ask is in play: smooth playback does not run. */
    @Volatile private var counts = false
    private val shown = PictureRate()

    /** The film's own ask was made and the screen was given a mode for it: the player library's own wish is left out meanwhile. */
    @Volatile var asked = false

    /**
     * The player's screen tells the film that plays now: its picture's size, the rate its file names (0: none, as
     * many files; then the rate measured from its pictures counts, once it is known), and whether smooth playback
     * runs ([sixty]). What comes back changes when the size or the rate does, so that the screen's mode is looked at
     * anew. While smooth playback runs it is always the same: the film is no reason to look anew.
     */
    fun film(width: Int, height: Int, rate: Float, sixty: Boolean): Int {
        counts = !sixty
        filmWidth = width
        filmHeight = height
        filmRate = if (rate > 0f) rate else shown.rate
        return if (counts) 31 * (31 * width + height) + filmRate.toBits() else 0
    }

    /** Another film begins, or this one in another size: what was measured belongs to the one before. */
    fun newFilm() = shown.forget()

    /**
     * A picture of the film's time [timeUs] is shown: the film's rate is measured from these. Not while smooth
     * playback runs: those are the smoothed pictures.
     */
    fun picture(timeUs: Long) { if (counts) shown.picture(timeUs) }

    /** [filmAsks] for the film that was told last. */
    fun asksNow(screenWidth: Int, screenHeight: Int, rates: List<Float>, batterySaver: Boolean): Boolean =
        counts && filmAsks(filmWidth, filmHeight, filmRate, screenWidth, screenHeight, rates, batterySaver)
}

/**
 * The rate of a film's pictures, measured from the times of those that are shown, for a film whose file names none.
 * Over [PICTURES] pictures in a row; a jump begins the measure anew, and a stretch in which one step is much longer
 * than another has a picture left out and tells no rate. What was measured stays until a measure differs from it by
 * more than half a percent: a few thousandths more or less are the same film.
 */
internal class PictureRate {
    /**
     * The measured rate in pictures a second; 0 until it is known. Kept so that a screen that reads it is drawn anew
     * when it becomes known: the pictures tell it from another thread.
     */
    var rate by mutableFloatStateOf(0f)
        private set
    private var firstUs = NONE
    private var lastUs = NONE
    private var shortestUs = Long.MAX_VALUE
    private var longestUs = 0L
    private var count = 0

    /** A picture of the film's time [timeUs] is shown. */
    @Synchronized fun picture(timeUs: Long) {
        if (lastUs != NONE && (timeUs <= lastUs || timeUs - lastUs > JUMP_US)) count = 0
        if (count == 0) {
            firstUs = timeUs
            shortestUs = Long.MAX_VALUE
            longestUs = 0L
        } else {
            shortestUs = minOf(shortestUs, timeUs - lastUs)
            longestUs = maxOf(longestUs, timeUs - lastUs)
        }
        lastUs = timeUs
        if (++count < PICTURES) return
        count = 0
        // One step half as long again as another: a picture was left out in this stretch.
        if (longestUs * 2 > shortestUs * 3) return
        val measured = (PICTURES - 1) * 1_000_000f / (lastUs - firstUs)
        if (rate == 0f || abs(measured - rate) > rate * 0.005f) rate = measured
    }

    /** Another film comes: what was measured is the last one's. */
    @Synchronized fun forget() {
        if (rate != 0f) rate = 0f
        count = 0
        lastUs = NONE
    }

    private companion object {
        const val PICTURES = 48
        const val JUMP_US = 500_000L
        const val NONE = Long.MIN_VALUE
    }
}
