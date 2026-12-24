package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the player's screen keeps about the film that goes through the smoothing: the rate measured while it played. */
class NativeSvpControllerTest {
    private val controller = NativeSvpController()

    @Test fun aMeasuredRateIsKeptWhileTheSameFilmComes() {
        controller.film(0)
        controller.measured = Rate(24, 1)
        controller.film(0) // a jump, or a new player at the same film
        assertEquals(Rate(24, 1), controller.measured)
    }

    @Test fun anotherFilmOfTheListStartsWithoutIt() {
        controller.film(0)
        controller.measured = Rate(24, 1)
        controller.film(1)
        assertNull(controller.measured)
    }

    /** Where the film isn't known, nothing measured before is trusted. */
    @Test fun aFilmThatIsNotKnownStartsWithoutIt() {
        controller.film(0)
        controller.measured = Rate(24, 1)
        controller.film(-1)
        assertNull(controller.measured)
        controller.measured = Rate(25, 1)
        controller.film(-1)
        assertNull(controller.measured)
    }

    /** Another list in the same screen: its first film has the same place in the list and is another film. */
    @Test fun anotherListForgetsTheFilm() {
        controller.film(0)
        controller.measured = Rate(24, 1)
        controller.forgetFilm()
        controller.film(0)
        assertNull(controller.measured)
    }
}
