package com.deepak.videolibrary.player

import kotlin.math.abs

/**
 * Where a picture aims within the screen's refresh. The player's library moves each picture's wanted time onto the
 * refresh nearest to it, and the screen shows a picture at the refresh it aims at. Two pictures that aim at one
 * refresh leave the earlier one unseen, and a refresh that no picture aims at shows the one before once more.
 */
internal object RefreshAim {
    /**
     * The refresh nearest to [wantedNs], where a refresh was seen at [refreshNs] and one follows another every
     * [periodNs]. The library's own rule, step for step: exactly midway the earlier one is taken.
     */
    fun refresh(wantedNs: Long, refreshNs: Long, periodNs: Long): Long {
        val snapped = refreshNs + periodNs * ((wantedNs - refreshNs) / periodNs)
        val before = if (wantedNs <= snapped) snapped - periodNs else snapped
        val after = before + periodNs
        return if (after - wantedNs < wantedNs - before) after else before
    }

    /**
     * When the player wants the picture of the film's time [pictureUs] on the screen, by the device's clock: the
     * player stood at [placeUs] when that clock said [placeAtNs], and plays at the film's own speed.
     */
    fun wantedNs(placeUs: Long, placeAtNs: Long, pictureUs: Long): Long = placeAtNs + (pictureUs - placeUs) * 1000L
}

/**
 * The pictures of a second by the refreshes they aim at: how many aim at the refresh of the picture before, how many
 * come a whole picture's time or more late, and how far from a refresh they aim.
 */
internal class RefreshSteps {
    /**
     * A second's pictures: [same] aimed at the refresh of the one before; [gaps] aimed twice the usual step or more
     * after it (on a screen of 60 the usual step is one refresh, so a gap leaves a refresh out; on a screen of 120
     * it is two); [offNs] is the middle of their distances from a refresh, null when there was none to judge by.
     */
    data class Aimed(val pictures: Int, val same: Int, val gaps: Int, val offNs: Long?)

    private var last = NONE
    private var same = 0
    private var gaps = 0
    private val offs = ArrayList<Long>()

    /** A picture is wanted at [wantedNs]; a refresh was seen at [refreshNs], one every [periodNs] (0: not known). */
    @Synchronized fun picture(wantedNs: Long, refreshNs: Long, periodNs: Long) {
        if (periodNs <= 0L) return
        val refresh = RefreshAim.refresh(wantedNs, refreshNs, periodNs)
        if (last != NONE) {
            val step = Math.round((refresh - last).toDouble() / periodNs)
            val usual = maxOf(1L, Math.round(PICTURE_NS.toDouble() / periodNs))
            if (step <= 0L) same++ else if (step >= 2 * usual) gaps++
        }
        last = refresh
        offs += abs(wantedNs - refresh)
    }

    /** The count since the last call; the next one goes on from the last picture. */
    @Synchronized fun take(): Aimed = Aimed(offs.size, same, gaps, offs.sorted().getOrNull(offs.size / 2)).also {
        same = 0
        gaps = 0
        offs.clear()
    }

    /** A start or a jump: the next picture has no picture before it. */
    @Synchronized fun rest() { last = NONE }

    private companion object {
        const val NONE = Long.MIN_VALUE
        /** The time between two of the smoothing's pictures: 60 a second. */
        const val PICTURE_NS = 16_666_667L
    }
}

/**
 * What the smoothing keeps about the screen's refresh and where its pictures aim, for the line a second. The
 * player's screen tells it the refreshes it sees, the renderer the player's place, the worker each picture it hands
 * over, and once a second the screen asks for the count.
 *
 * A picture's wanted time is worked out from the player's place. The player's library evens these times out with its
 * own measure of the pictures' rate before it takes the nearest refresh, so the count is a pointer to where the
 * pictures aim, not the library's own choice for each picture.
 */
internal class AimWatch {
    private val steps = RefreshSteps()
    @Volatile private var refreshNs = 0L
    @Volatile private var periodNs = 0L
    private var placeUs = NONE
    private var placeAtNs = 0L

    /** The speed the film plays at, as the screen tells it each second: only at the film's own speed are pictures counted. */
    @Volatile var speed = 1f

    /** The screen refreshed at [atNs] by the device's clock, and does so [rate] times a second (0: it doesn't tell). */
    fun refreshed(atNs: Long, rate: Float) {
        refreshNs = atNs
        periodNs = if (rate > 0f) (1e9 / rate).toLong() else 0L
    }

    /**
     * The renderer tells the player's place at [nowNs] by the device's clock; a place told again is no new one. A
     * place that moves again after it stood begins the count anew: the picture before it lies far back.
     */
    @Synchronized fun place(placeUs: Long, nowNs: Long) {
        if (placeUs == this.placeUs) return
        if (this.placeUs != NONE && nowNs - placeAtNs > STANDS_NS) steps.rest()
        this.placeUs = placeUs
        placeAtNs = nowNs
    }

    /**
     * The worker hands over the picture of the film's time [pictureUs] at [nowNs]. Counted only while the player's
     * place moves: one that stands (a pause, a film that loads) says nothing about when a picture is wanted. At
     * another speed nothing is counted, and the count begins anew after it.
     */
    @Synchronized fun picture(pictureUs: Long, nowNs: Long) {
        if (speed != 1f) { steps.rest(); return }
        if (placeUs == NONE || nowNs - placeAtNs > STANDS_NS) return
        steps.picture(RefreshAim.wantedNs(placeUs, placeAtNs, pictureUs), refreshNs, periodNs)
    }

    /** A second went by: its count. */
    fun second(): RefreshSteps.Aimed = steps.take()

    /** A new run of the worker: its first picture has no picture before it. */
    fun rest() = steps.rest()

    /** What was counted until now is forgotten, and the next picture has no picture before it. */
    fun forget() {
        steps.take()
        steps.rest()
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
        /** A place that has not changed for this long stands. */
        const val STANDS_NS = 50_000_000L
    }
}
