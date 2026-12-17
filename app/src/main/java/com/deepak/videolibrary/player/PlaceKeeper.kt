package com.deepak.videolibrary.player

import kotlin.math.abs

/**
 * Decides which of a player's reports is a new place of a film (Phase 4B, rules 1 and 2, D-126). On one device a wrong
 * report is put right seconds later; with a server it would go to every other device. So a report counts only once the
 * film really started (a player says 0, or some seconds, until it has jumped to the saved place), and only when it moved
 * since the last place kept: a film left paused for hours, watched on elsewhere and then closed here is not a new place.
 *
 * [strict]: the library is attached; without a server every report counts, as before. One keeper for a visit to the
 * player, with a state for each film, so the last report of a film still counts after the next one opened.
 */
class PlaceKeeper(private val strict: Boolean) {
    private class Film(val resume: Long) {
        var started = false
        var first: Long? = null
        var anchor = resume
    }

    private val films = HashMap<String, Film>()

    /** The film [path] is about to play from [resumeMs]; also when it was open before. */
    fun open(path: String, resumeMs: Long) {
        films[path] = Film(resumeMs)
    }

    /** The film [path] comes up at 0 and jumps once its place has been read: nothing counts until it is [open]ed again. */
    fun forget(path: String) {
        films.remove(path)
    }

    /** The player says the film is at [positionMs]: true when that is a new place, to be kept. */
    fun offer(path: String, positionMs: Long): Boolean {
        if (!strict) return true
        val film = films[path] ?: return false
        if (!film.started) {
            // The lowest so far: after a second jump back by hand the twenty seconds count from there.
            val first = minOf(film.first ?: positionMs, positionMs).also { film.first = it }
            if (positionMs < film.resume - NEAR_MS && positionMs - first < PLAYED_MS) return false
            film.started = true
            if (abs(positionMs - film.resume) <= NEAR_MS) {
                film.anchor = positionMs
                return false
            }
        }
        if (abs(positionMs - film.anchor) < MOVED_MS) return false
        film.anchor = positionMs
        return true
    }

    private companion object {
        /** This close to the saved place, the film started there. */
        const val NEAR_MS = 15_000L

        /** A film that plays on this long from somewhere else was never going to jump. */
        const val PLAYED_MS = 20_000L

        /** Less than this is the same place. */
        const val MOVED_MS = 1_000L
    }
}
