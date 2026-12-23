package com.deepak.videolibrary.server

import com.skywing.client.skywing.PlaybackOption

// Starting values, none of them a measurement (D-168): they come from a small calculation on made-up lines.

/** Down when less than this is left: a copy starts at 6-second marks only, its first piece can take 7 s, and on a slow line some seconds more pass until enough of it has come in. */
private const val DOWN_BELOW_MS = 18_000L

/** Up when a larger size has fitted for this long without a break. */
private const val UP_AFTER_MS = 60_000L

/** No second change sooner than this; doubled when an "up" is undone within [UNDONE_WITHIN_MS], up to [LONGEST_REST_MS]. */
private const val REST_MS = 120_000L
private const val UNDONE_WITHIN_MS = 180_000L
private const val LONGEST_REST_MS = 960_000L

/** After a size that was refused; doubled with each further one, up to [LONGEST_REST_MS]. */
private const val AFTER_A_NO_MS = 30_000L

/** A film that is about to stop asks again after this at the latest: a busy server may have a place again. */
private const val AFTER_A_NO_DOWN_MS = 60_000L

/** With less than this still to be loaded a change would come too late to matter. */
private const val NEARLY_LOADED_MS = 30_000L

/** What Auto sees of the film on the screen, once a second. */
data class AutoLook(
    val atMs: Long,
    /** Loaded and not played yet, in the time it lasts at this [speed]. */
    val leftMs: Long,
    /** Film loaded per film played over the last ten seconds; null without five seconds of loading in a row. */
    val gain: Float?,
    /** How fast the line is; null when that isn't known (yet, or after nothing came in). */
    val lineBps: Long?,
    /** Film still to be loaded. */
    val restMs: Long,
    val speed: Float,
    val playing: Boolean,
    /** Somebody tapped the one that is on. A subtitle that the film's file turns on by itself doesn't count (D-209). */
    val subtitles: Boolean,
)

/**
 * When a film on Auto goes on in another size, away from home (D-168): down before a slow line makes it stop, up again
 * when the line has been good for a while, and calmly. [sizes] are the ones this device can show, largest first, the
 * film's own file among them when it can; [fits] is the size for a line's speed, the same choice as when a film opens.
 */
class AutoRules(val sizes: List<PlaybackOption>, inUse: PlaybackOption, private val fits: (lineBps: Long) -> PlaybackOption) {
    var inUse: PlaybackOption = inUse
        private set

    private var goodSince: Long? = null
    private var restMs = REST_MS
    private var changedAt: Long? = null
    private var wentUpAt: Long? = null
    private var refusedAt: Long? = null
    private var noMs = 0L

    /** The size to go on in; null: stay. */
    fun look(look: AutoLook): PlaybackOption? {
        val line = look.lineBps
        if (!look.playing || line == null) {
            goodSince = null
            return null
        }
        val here = sizes.indexOf(inUse)
        val wish = sizes.indexOf(fits((line / look.speed).toLong()))
        val good = wish in 0 until here
        goodSince = if (good) goodSince ?: look.atMs else null
        if (look.restMs < NEARLY_LOADED_MS) return null
        if (look.leftMs < DOWN_BELOW_MS) {
            if (isRefused(look.atMs, AFTER_A_NO_DOWN_MS)) return null
            val keepsUp = look.gain == null || look.gain >= 1f
            val fullFilmStays = look.subtitles && inUse.quality == ORIGINAL
            return if (keepsUp || fullFilmStays || here == sizes.lastIndex) null else sizes[maxOf(wish, here + 1)]
        }
        if (isRefused(look.atMs, LONGEST_REST_MS)) return null
        val longGood = goodSince?.let { look.atMs - it >= UP_AFTER_MS } == true
        val rested = changedAt?.let { look.atMs - it >= restMs } != false
        return if (longGood && rested) sizes[wish] else null
    }

    /** The film goes on in [to], or was started again in it. */
    fun changed(to: PlaybackOption, atMs: Long) {
        val up = sizes.indexOf(to) < sizes.indexOf(inUse)
        if (up) {
            wentUpAt = atMs
        } else {
            val undone = wentUpAt?.let { atMs - it < UNDONE_WITHIN_MS } == true
            restMs = if (undone) minOf(restMs * 2, LONGEST_REST_MS) else REST_MS
        }
        inUse = to
        changedAt = atMs
        goodSince = null
        refusedAt = null
        noMs = 0
    }

    /** The size asked for can't be had now: the film stays as it is. */
    fun refused(atMs: Long) {
        refusedAt = atMs
        noMs = (noMs * 2).coerceIn(AFTER_A_NO_MS, LONGEST_REST_MS)
    }

    private fun isRefused(atMs: Long, atMostMs: Long) = refusedAt?.let { atMs - it < minOf(noMs, atMostMs) } == true
}

/** The kit's name for the film's own file. */
const val ORIGINAL = "original"
