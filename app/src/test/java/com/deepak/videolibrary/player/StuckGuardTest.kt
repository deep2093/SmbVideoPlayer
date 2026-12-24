package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What follows when a film with smoothing sticks ([StuckWatch] says when): the player is built anew. Where the film
 * loads and loads after a jump, as soon as so much is loaded that the player itself would have gone on; where the
 * picture stands, only when it still stands two seconds later.
 */
class StuckGuardTest {
    private val guard = StuckGuard()

    private fun look(nowMs: Long, stuck: String? = null, shown: Int = 0, playing: Boolean = false, loading: Boolean = false,
        loadedAheadMs: Long = 0, mayStand: Boolean = true) = guard.second(nowMs, stuck, shown, playing, loading, loadedAheadMs, mayStand)

    // ---- It loads and loads ----

    @Test fun aFilmThatStillLoadsWithSixSecondsLoadedIsBuiltAnew() {
        assertEquals("loading", look(10_000, stuck = "loading", loading = true, loadedAheadMs = 30_000))
    }

    /** After a stall the player itself waits until five seconds are loaded: with less than six the guard leaves it alone. */
    @Test fun aFilmThatWaitsForTheNetworkIsLeftAlone() {
        assertNull(look(10_000, stuck = "loading", loading = true, loadedAheadMs = 2_500))
        assertNull(look(11_000, loading = true, loadedAheadMs = 4_000))
        assertNull(look(12_000, loading = true, loadedAheadMs = 5_999))
    }

    @Test fun itIsBuiltAnewWhenEnoughIsLoadedAndItStillLoads() {
        assertNull(look(10_000, stuck = "loading", loading = true, loadedAheadMs = 2_500))
        assertNull(look(11_000, loading = true, loadedAheadMs = 4_000))
        assertEquals("loading", look(12_000, loading = true, loadedAheadMs = 6_000))
        repeat(10) { assertNull(look(13_000 + it * 1000L, loading = true, loadedAheadMs = 30_000)) }
    }

    @Test fun aFilmThatGoesOnByItselfIsLeftAlone() {
        assertNull(look(10_000, stuck = "loading", loading = true, loadedAheadMs = 2_500))
        assertNull(look(11_000, loading = false, playing = true, shown = 60, loadedAheadMs = 5_200))
        repeat(10) { assertNull(look(12_000 + it * 1000L, loading = true, loadedAheadMs = 30_000)) }
    }

    // ---- The picture stands ----

    /** A finished picture that only waits for its time comes within about three seconds: the guard gives it two more than the four the watch waited. */
    @Test fun aPictureThatStandsIsGivenTwoMoreSeconds() {
        assertNull(look(10_000, stuck = "standing", playing = true))
        assertNull(look(11_000, playing = true))
        assertEquals("standing", look(12_000, playing = true))
    }

    @Test fun aPictureThatComesInBetweenEndsIt() {
        assertNull(look(10_000, stuck = "standing", playing = true))
        assertNull(look(11_000, playing = true, shown = 1))
        repeat(10) { assertNull(look(12_000 + it * 1000L, playing = true)) }
    }

    @Test fun aPauseInBetweenEndsIt() {
        assertNull(look(10_000, stuck = "standing", playing = true))
        assertNull(look(11_000, playing = false))
        repeat(10) { assertNull(look(12_000 + it * 1000L, playing = true)) }
    }

    /** A film that never showed a picture in this player, or is at its end, has none to stand. */
    @Test fun aFilmWithoutAPictureOrAtItsEndIsLeftAlone() {
        assertNull(look(10_000, stuck = "standing", playing = true, mayStand = false))
        repeat(10) { assertNull(look(11_000 + it * 1000L, playing = true, mayStand = false)) }
    }

    @Test fun itSaysSoOnce() {
        look(10_000, stuck = "standing", playing = true)
        look(11_000, playing = true)
        assertEquals("standing", look(12_000, playing = true))
        repeat(10) { assertNull(look(13_000 + it * 1000L, playing = true)) }
    }

    @Test fun withoutAWordFromTheWatchNothingFollows() {
        repeat(30) { assertNull(look(it * 1000L, playing = true, loading = true, loadedAheadMs = 30_000)) }
    }
}
