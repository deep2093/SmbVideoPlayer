package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** HDR films of every kind and Dolby Vision never go through "60": they play in regular mode. */
class NoSixtyTest {
    /** Only two names, so that the name is always true: Dolby Vision, and HDR for HDR10, HDR10+ and HLG alike. */
    @Test fun dolbyVisionAndEveryOtherHdrHaveTheirName() {
        assertEquals(NoSixty.DOLBY_VISION, NoSixty.of(dolbyVision = true, hdr = true))
        assertEquals(NoSixty.DOLBY_VISION, NoSixty.of(dolbyVision = true, hdr = false))
        assertEquals(NoSixty.HDR, NoSixty.of(dolbyVision = false, hdr = true))
        assertNull(NoSixty.of(dolbyVision = false, hdr = false))
    }

    @Test fun aFilmThatIsNeitherGoesThroughSixtyWhenTheChoiceIsOn() {
        assertTrue(NoSixty.smooths(sixtyOn = true, kind = null, aboveSixty = false, failedOnIt = false))
        assertFalse(NoSixty.smooths(sixtyOn = false, kind = null, aboveSixty = false, failedOnIt = false))
    }

    @Test fun anHdrOrDolbyVisionFilmNeverDoes() {
        for (kind in NoSixty.values()) assertFalse("$kind", NoSixty.smooths(sixtyOn = true, kind = kind, aboveSixty = false, failedOnIt = false))
    }

    @Test fun aFilmAboveSixtyPicturesOrOneTheEngineFailedOnDoesNotEither() {
        assertFalse(NoSixty.smooths(sixtyOn = true, kind = null, aboveSixty = true, failedOnIt = false))
        assertFalse(NoSixty.smooths(sixtyOn = true, kind = null, aboveSixty = false, failedOnIt = true))
    }

    // ---- The note that says so ----

    private val note = NoSixtyNote()

    @Test fun theNotesWordsAreTheseTwo() {
        assertEquals("HDR video: 60 fps smooth isn't available", NoSixty.HDR.note)
        assertEquals("Dolby Vision: 60 fps smooth isn't available", NoSixty.DOLBY_VISION.note)
    }

    @Test fun whenSuchAFilmStartsWhileSixtyIsOnTheNoteComes() {
        assertEquals(NoSixty.HDR.note, note.atStart("a", NoSixty.HDR, sixtyOn = true, floating = false))
        assertEquals(NoSixty.DOLBY_VISION.note, note.atStart("b", NoSixty.DOLBY_VISION, sixtyOn = true, floating = false))
    }

    /** A jump, a turned screen and a change of the size by Auto let the same film tell its picture again: no second note. */
    @Test fun itComesOnceForEachOpenedFilm() {
        assertNotNull(note.atStart("a", NoSixty.HDR, sixtyOn = true, floating = false))
        assertNull(note.atStart("a", NoSixty.HDR, sixtyOn = true, floating = false))
        assertNull(note.atStart("a", NoSixty.HDR, sixtyOn = true, floating = false))
        assertNotNull(note.atStart("b", NoSixty.DOLBY_VISION, sixtyOn = true, floating = false)) // the next film
        assertNotNull(note.atStart("a", NoSixty.HDR, sixtyOn = true, floating = false)) // and the first one, opened again
    }

    @Test fun withSixtyOffItDoesNotComeByItself() {
        assertNull(note.atStart("a", NoSixty.HDR, sixtyOn = false, floating = false))
        assertNull(note.atStart("a", NoSixty.DOLBY_VISION, sixtyOn = false, floating = false))
    }

    @Test fun aFilmThatCanGoThroughSixtyHasNoNote() =
        assertNull(note.atStart("a", null, sixtyOn = true, floating = false))

    /** Not in the small floating window, and not later by itself for that film either. */
    @Test fun inTheSmallFloatingWindowItDoesNotCome() {
        assertNull(note.atStart("a", NoSixty.HDR, sixtyOn = true, floating = true))
        assertNull(note.atStart("a", NoSixty.HDR, sixtyOn = true, floating = false))
    }

    /** A tap on "60" in such a film only shows the note, every time, whether "60" is on or off. */
    @Test fun aTapOnSixtyInSuchAFilmShowsItEveryTime() {
        repeat(3) { assertEquals(NoSixtyNote.Tap.Say(NoSixty.HDR.note), note.atTap(NoSixty.HDR, known = true)) }
        assertEquals(NoSixtyNote.Tap.Say(NoSixty.DOLBY_VISION.note), note.atTap(NoSixty.DOLBY_VISION, known = true))
        // A tap does not use up the film's own note.
        assertNotNull(note.atStart("a", NoSixty.HDR, sixtyOn = true, floating = false))
    }

    @Test fun aTapInAFilmThatCanGoThroughSixtyTurnsTheChoiceOver() =
        assertEquals(NoSixtyNote.Tap.Toggle, note.atTap(null, known = true))

    /**
     * In the moment before a film has told its picture, the player still has the film before in mind: a tap then
     * neither shows a note that may be wrong nor changes the choice in a film that may be HDR.
     */
    @Test fun aTapBeforeTheFilmsKindIsKnownDoesNothing() {
        assertEquals(NoSixtyNote.Tap.Wait, note.atTap(null, known = false))
        assertEquals(NoSixtyNote.Tap.Wait, note.atTap(NoSixty.HDR, known = false))
    }
}
