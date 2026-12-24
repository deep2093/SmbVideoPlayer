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

    /** Unless said otherwise the player's place (5 s) has passed the newest film picture the engine got (4 s). */
    private fun look(nowMs: Long, stuck: String? = null, shown: Int = 0, playing: Boolean = false, loading: Boolean = false,
        loadedAheadMs: Long = 0, mayStand: Boolean = true, placeUs: Long = 5_000_000, newestFilmUs: Long = 4_000_000) =
        guard.second(nowMs, stuck, shown, playing, loading, loadedAheadMs, mayStand, placeUs, newestFilmUs)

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

    /**
     * A film whose pictures lie far apart, as a recording of a screen on which nothing moves: the engine already has
     * the next picture, and its time lies after the player's place. Nothing stands there; the film simply has no picture.
     */
    @Test fun aFilmWhosePicturesLieFarApartIsLeftAlone() {
        assertNull(look(10_000, stuck = "standing", playing = true, placeUs = 5_000_000, newestFilmUs = 17_000_000))
        repeat(11) { assertNull(look(11_000 + it * 1000L, playing = true, placeUs = 6_000_000 + it * 1_000_000L, newestFilmUs = 17_000_000)) }
    }

    /** The place has gone past the newest picture the engine got, and still none is shown: that one stands. */
    @Test fun whenThePlaceHasPassedTheNewestPictureItStands() {
        assertNull(look(10_000, stuck = "standing", playing = true, placeUs = 16_500_000, newestFilmUs = 17_000_000))
        assertNull(look(11_000, playing = true, placeUs = 17_500_000, newestFilmUs = 17_000_000)) // from here on it counts
        assertNull(look(12_000, playing = true, placeUs = 18_500_000, newestFilmUs = 17_000_000))
        assertEquals("standing", look(13_000, playing = true, placeUs = 19_500_000, newestFilmUs = 17_000_000))
    }

    /** The small window with the screen off, or any moment in which no picture can be shown: the screen says so with [mayStand]. */
    @Test fun whileNoPictureCanBeShownNothingStands() {
        assertNull(look(10_000, stuck = "standing", playing = true))
        assertNull(look(11_000, playing = true, mayStand = false))
        repeat(10) { assertNull(look(12_000 + it * 1000L, playing = true)) }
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
