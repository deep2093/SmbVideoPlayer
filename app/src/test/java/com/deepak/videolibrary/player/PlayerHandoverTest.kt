package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a player that gives way leaves to the next one: another size, smoothing, the server's other address (Phase 5B). */
class PlayerHandoverTest {
    private val handover = PlayerHandover()

    private fun giveWay(at: Pair<Int, Long>, placed: Boolean = true, playing: Boolean = true, keepPause: Boolean = true) =
        handover.giveWay(placed, at, playing, keepPause)

    @Test fun theNextPlayerCarriesOnFromTheSameFilmAndMoment() {
        assertFalse(giveWay(2 to 20_000L))
        assertEquals(2 to 20_000L, handover.point)
        assertFalse(handover.paused)
        handover.taken()
        assertNull(handover.point)
    }

    /** "Smooth" tapped while the first player still asks for its film's place: the next one must ask again, not start at 0. */
    @Test fun aFirstPlayerNotYetAtItsPlaceLeavesNone() {
        giveWay(0 to 0L, placed = false, playing = false)
        assertNull(handover.point)
        assertFalse("nobody has paused it", handover.paused)
    }

    @Test fun aPausedFilmStaysPaused() {
        giveWay(1 to 5_000L, playing = false)
        assertTrue(handover.paused)
        handover.taken()
        assertFalse(handover.paused)
    }

    /** Retry, and the drive taking over, start the film. */
    @Test fun unlessItIsToStart() {
        giveWay(1 to 5_000L, playing = false, keepPause = false)
        assertFalse(handover.paused)
    }

    /** The second player waits for the server when it is replaced too: it is at the film's moment, and it isn't playing yet. */
    @Test fun twoInARowKeepTheMomentAndThePause() {
        giveWay(1 to 5_000L, playing = false)
        giveWay(1 to 9_000L, placed = false, playing = false)
        assertEquals("a jump made meanwhile holds", 1 to 9_000L, handover.point)
        assertTrue(handover.paused)
        handover.taken()
        giveWay(1 to 9_000L)
        giveWay(1 to 9_000L, placed = false, playing = false)
        assertFalse("it was playing", handover.paused)
    }

    /** Film two came up at 0 and its saved place is still being read: the next player needs it, or film two starts over. */
    @Test fun aPlaceStillBeingReadIsReadAgain() {
        handover.filmChanged()
        assertTrue(giveWay(1 to 0L))
        assertTrue("until it has been read", giveWay(1 to 0L, placed = false, playing = false))
        handover.placeRead()
        assertFalse(giveWay(1 to 30_000L))
    }
}
