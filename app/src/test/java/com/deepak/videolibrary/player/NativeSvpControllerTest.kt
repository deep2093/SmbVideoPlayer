package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the player's screen keeps about the film that goes through the smoothing: the rate measured while it played. */
class NativeSvpControllerTest {
    private val controller = NativeSvpController()

    @Test fun aMeasuredRateIsKeptWhileTheSameFilmComes() {
        controller.film(0)
        controller.measuredFor(0, Rate(24, 1))
        controller.film(0) // a jump, or a new player at the same film
        assertEquals(Rate(24, 1), controller.measured)
    }

    @Test fun anotherFilmOfTheListStartsWithoutIt() {
        controller.film(0)
        controller.measuredFor(0, Rate(24, 1))
        controller.film(1)
        assertNull(controller.measured)
    }

    /** The film before still measures its last pictures when the next one's pictures come already: that isn't the next one's rate. */
    @Test fun whatIsMeasuredInTheFilmBeforeIsNotTakenForTheNext() {
        controller.film(0)
        controller.film(1)
        controller.measuredFor(0, Rate(25, 1))
        assertNull(controller.measured)
        controller.measuredFor(1, Rate(24, 1))
        assertEquals(Rate(24, 1), controller.measured)
    }

    /** Where the film isn't known, nothing measured before is trusted. */
    @Test fun aFilmThatIsNotKnownStartsWithoutIt() {
        controller.film(0)
        controller.measuredFor(0, Rate(24, 1))
        controller.film(-1)
        assertNull(controller.measured)
        controller.measuredFor(-1, Rate(25, 1))
        assertNull(controller.measured)
    }

    // ---- stepping aside ----

    @Test fun withoutAListenerNobodyStepsAside() = assertEquals(false, controller.aside(0, "fast"))

    @Test fun theListenerHearsWhichFilmAndWhy() {
        val heard = mutableListOf<Pair<Int, String>>()
        controller.films = 2
        controller.onAside = { index, why -> heard += index to why }
        assertEquals(true, controller.aside(1, "fast"))
        assertEquals(listOf(1 to "fast"), heard)
    }

    /** A film nobody can name can't be left alone on purpose: the smoothing goes on as before. */
    @Test fun aFilmThatIsNotKnownCannotStepAside() {
        controller.films = 2
        controller.onAside = { _, _ -> throw AssertionError("not for a film that isn't known") }
        assertEquals(false, controller.aside(-1, "fast"))
        assertEquals("a place the list doesn't have", false, controller.aside(2, "fast"))
    }

    @Test fun theFilmComingNowIsKnown() {
        assertEquals(-1, controller.filmNow)
        controller.film(2)
        assertEquals(2, controller.filmNow)
    }

    /** Another list in the same screen: its first film has the same place in the list and is another film. */
    @Test fun anotherListForgetsTheFilm() {
        controller.film(0)
        controller.measuredFor(0, Rate(24, 1))
        controller.forgetFilm()
        controller.film(0)
        assertNull(controller.measured)
    }
}
