package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A film whose own file shows no picture is played once more, as a smaller copy (Phase 5C, D-163). */
class NoPictureFilmsTest {
    private val films = NoPicture()

    @Test fun aFilmWithoutAPictureStartsAgainOnce() {
        assertTrue(films.originalShows("a"))
        assertTrue(films.heard("a", NO_PICTURE_TEXT, copy = false, mayAsk = true))
        assertFalse(films.originalShows("a"))
        assertNull("the copy is on its way", films.text)
        assertFalse("there was no copy: it stays as it is", films.heard("a", NO_PICTURE_TEXT, copy = false, mayAsk = true))
        assertEquals(NO_PICTURE_TEXT, films.text)
    }

    /** A picked Original, a film from the drive, or one whose copy failed: the words stay, and a later pick of Auto finds the copy. */
    @Test fun withoutAskingTheWordsStay() {
        assertFalse(films.heard("a", DOLBY_ONLY_TEXT, copy = false, mayAsk = false))
        assertEquals(DOLBY_ONLY_TEXT, films.text)
        assertFalse(films.originalShows("a"))
    }

    @Test fun theWordsGoWithTheNextFilm() {
        films.heard("a", NO_PICTURE_TEXT, copy = false, mayAsk = false)
        assertFalse(films.heard("b", null, copy = false, mayAsk = true))
        assertNull(films.text)
        assertTrue(films.originalShows("b"))
    }

    /** That a copy can't be shown says nothing about the film's own file. */
    @Test fun aCopyWithoutAPictureMarksNothing() {
        assertFalse(films.heard("a", NO_PICTURE_TEXT, copy = true, mayAsk = true))
        assertEquals(NO_PICTURE_TEXT, films.text)
        assertTrue(films.originalShows("a"))
    }

    @Test fun theCopyIsToldOnce() {
        assertFalse("nothing to tell", films.tellOnce("a"))
        films.heard("a", NO_PICTURE_TEXT, copy = false, mayAsk = true)
        assertTrue(films.tellOnce("a"))
        assertFalse(films.tellOnce("a"))
    }
}
