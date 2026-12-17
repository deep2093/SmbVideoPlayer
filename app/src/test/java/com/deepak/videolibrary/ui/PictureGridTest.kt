package com.deepak.videolibrary.ui

import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.artwork.online.MovieCandidate
import com.deepak.videolibrary.artwork.online.PerformerCandidate
import org.junit.Assert.assertEquals
import org.junit.Test

/** Change cover's results (design phase, owner 2026-12-14): big pictures, as many across as fit, at most four. */
class PictureGridTest {
    @Test fun scenesShowOneAcrossOnAPhoneAndMoreOnATablet() {
        assertEquals(1, pictureColumns(330.dp, SCENE_MIN_WIDTH))
        assertEquals(3, pictureColumns(900.dp, SCENE_MIN_WIDTH))
    }

    @Test fun postersShowTwoAcrossOnAPhoneAndFourOnATablet() {
        assertEquals(2, pictureColumns(330.dp, POSTER_MIN_WIDTH))
        assertEquals(4, pictureColumns(900.dp, POSTER_MIN_WIDTH))
    }

    // Review finding 1: same-name people and movies stay easy to tell apart.
    @Test fun aPersonsLineKeepsWhatTellsSameNamesApart() {
        val person = PerformerCandidate("stashdb", "StashDB", "1", "Alex", "1990, Canada", "https://a/1.jpg", null)
        assertEquals("Alex · 1990, Canada", personCaption(person))
        assertEquals("Alex · StashDB", personCaption(person.copy(disambiguation = null)))
        assertEquals("Alex · 1990, Canada · 3 photos", personCaption(person.copy(images = listOf("a", "b", "c"))))
    }

    @Test fun aMoviesLineShowsYearAndSite() {
        assertEquals("Film · 2020 · Studio", movieCaption(MovieCandidate("1", "Film", "2020", "Studio", null, null)))
        assertEquals("Film", movieCaption(MovieCandidate("1", "Film", null, " ", null, null)))
    }
}
