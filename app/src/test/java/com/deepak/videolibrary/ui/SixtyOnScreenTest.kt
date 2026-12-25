package com.deepak.videolibrary.ui

import com.deepak.videolibrary.player.FilmPictures
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the screen is asked for 60: only once the film has told its kind, so that an HDR film is never asked for. */
class SixtyOnScreenTest {
    private val film = "films/one.mkv"
    private val other = "films/two.mkv"
    private val plain = FilmPictures.Track(dolbyVision = false, hdr = false)

    private fun SixtyOnScreen.told(film: String) = tracks(film, plain, noPicture = false, sixtyOn = true, floating = false)

    @Test fun `the screen is asked for 60 only when the film has told its kind`() {
        val sixty = SixtyOnScreen()
        assertFalse(sixty.asksScreen(wants = true, film = film))
        sixty.told(film)
        assertTrue(sixty.asksScreen(wants = true, film = film))
    }

    @Test fun `a film whose kind is known from an earlier opening is asked for at once`() {
        val sixty = SixtyOnScreen()
        sixty.told(film)
        sixty.told(other)
        assertTrue(sixty.asksScreen(wants = true, film = film))
        assertTrue(sixty.asksScreen(wants = true, film = other))
    }

    @Test fun `a film that is not one for 60 is never asked for`() {
        val sixty = SixtyOnScreen()
        assertFalse(sixty.asksScreen(wants = false, film = film))
        sixty.told(film)
        sixty.waited(film)
        assertFalse(sixty.asksScreen(wants = false, film = film))
    }

    /** While its ask waits, a film for 60 is still one for 60: it must not ask the screen for anything else by itself. */
    @Test fun `a film whose ask for 60 waits still counts as a film for 60`() {
        val sixty = SixtyOnScreen()
        assertFalse(sixty.asksScreen(wants = true, film = film))
        assertTrue(sixty.wants)
        sixty.told(film)
        assertTrue(sixty.asksScreen(wants = true, film = film))
        assertTrue(sixty.wants)
        assertFalse(sixty.asksScreen(wants = false, film = film))
        assertFalse(sixty.wants)
    }

    @Test fun `a film that never tells its kind is asked for after its wait all the same`() {
        val sixty = SixtyOnScreen()
        assertFalse(sixty.asksScreen(wants = true, film = film))
        sixty.waited(film)
        assertTrue(sixty.asksScreen(wants = true, film = film))
        // The wait was this film's: another one waits for its own kind.
        assertFalse(sixty.asksScreen(wants = true, film = other))
    }
}
