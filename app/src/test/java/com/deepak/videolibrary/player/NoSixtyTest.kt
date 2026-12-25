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

    // ---- What the player knows of the films of a list ----

    private val films = FilmPictures()
    private val hdr = FilmPictures.Track(dolbyVision = false, hdr = true)
    private val plain = FilmPictures.Track(dolbyVision = false, hdr = false)
    private val dolby = FilmPictures.Track(dolbyVision = true, hdr = true)
    private fun FilmPictures.told(film: String, own: FilmPictures.Track?, noPicture: Boolean = false) =
        tracks(film, own, noPicture, sixtyOn = true, floating = false)

    /**
     * A list of an HDR film, a film that is not HDR and a Dolby Vision film. When the player moves on, its first
     * report about the next film has no picture track of that film yet: nothing is said and nothing is known then.
     */
    @Test fun inAListEachFilmIsJudgedByItsOwnTrackList() {
        assertEquals(NoSixty.HDR.note, films.told("a", hdr))
        assertEquals(NoSixtyNote.Tap.Say(NoSixty.HDR.note), films.tap("a"))
        // On to the film that is not HDR: first a report without its picture track.
        assertNull(films.told("b", null))
        assertFalse(films.known("b"))
        assertEquals(NoSixtyNote.Tap.Wait, films.tap("b"))
        assertNull(films.told("b", plain))
        assertTrue(films.known("b"))
        assertNull(films.kind("b"))
        assertEquals(NoSixtyNote.Tap.Toggle, films.tap("b"))
        // On to the Dolby Vision film, again with an empty report first.
        assertNull(films.told("c", null))
        assertEquals(NoSixtyNote.Tap.Wait, films.tap("c"))
        assertEquals(NoSixty.DOLBY_VISION.note, films.told("c", dolby))
        assertEquals(NoSixty.DOLBY_VISION, films.kind("c"))
        // Back to the first: it is still known, and opened again it says its note again.
        assertEquals(NoSixtyNote.Tap.Say(NoSixty.HDR.note), films.tap("a"))
        assertEquals(NoSixty.HDR.note, films.told("a", hdr))
    }

    /**
     * A film once known as HDR or Dolby Vision stays one: its smaller copies play in regular mode too, also when
     * their own picture is not HDR. So "60" does not come and go when Auto changes the size.
     */
    @Test fun aFilmKnownAsHdrStaysOneWhenASmallerCopyOfItPlays() {
        assertEquals(NoSixty.HDR.note, films.told("a", hdr))
        assertNull("no second note for the same film", films.told("a", plain))
        assertEquals(NoSixty.HDR, films.kind("a"))
        assertEquals(NoSixtyNote.Tap.Say(NoSixty.HDR.note), films.tap("a"))
        // And the name it was first known by stays: a Dolby Vision film whose copy is plain HDR is still Dolby Vision.
        films.told("d", dolby)
        films.told("d", hdr)
        assertEquals(NoSixty.DOLBY_VISION, films.kind("d"))
    }

    /** A copy that is not HDR and plays before the film itself was seen is judged by its own picture. */
    @Test fun aCopyThatPlaysFirstIsJudgedByItsOwnPicture() {
        assertNull(films.told("a", plain))
        assertNull(films.kind("a"))
        assertEquals(NoSixtyNote.Tap.Toggle, films.tap("a"))
    }

    @Test fun aFilmWithoutAnyPictureTrackIsKnownAsNoSuchFilm() {
        assertNull(films.told("a", null, noPicture = true))
        assertTrue(films.known("a"))
        assertEquals(NoSixtyNote.Tap.Toggle, films.tap("a"))
    }

    /** A film steps aside as already smooth by the rate of its OWN picture track: from about 59 pictures a second up. */
    @Test fun aFilmIsAlreadySmoothByItsOwnTracksRate() {
        assertTrue(NoSixty.alreadySmooth(59.94f))
        assertTrue(NoSixty.alreadySmooth(60f))
        assertTrue(NoSixty.alreadySmooth(120f))
        assertFalse(NoSixty.alreadySmooth(23.976f))
        assertFalse(NoSixty.alreadySmooth(50f))
        assertFalse(NoSixty.alreadySmooth(-1f))
    }

    /**
     * When the player moves on in a list, its first report about the next film shows no picture track of that film,
     * and the player still holds the picture format of the film before. Nothing is concluded for the next film then.
     */
    @Test fun withoutItsOwnTrackAFilmIsNeverTakenForSmoothAlready() = assertFalse(NoSixty.alreadySmooth(null))

    /** In a film that stepped aside a tap on "60" only says why; the choice for the other films stays. */
    @Test fun aTapInAFilmThatSteppedAsideOnlySaysWhy() {
        val note = NoSixtyNote()
        repeat(2) { assertEquals(NoSixtyNote.Tap.Say("This video is already smooth"), note.atTap(null, known = true, aside = "fast")) }
        assertEquals(NoSixtyNote.Tap.Say("60 fps smooth isn't available for this video"), note.atTap(null, known = true, aside = "rate"))
        // HDR's own note comes first, and a film that has not told its picture waits as before.
        assertEquals(NoSixtyNote.Tap.Say(NoSixty.HDR.note), note.atTap(NoSixty.HDR, known = true, aside = "fast"))
        assertEquals(NoSixtyNote.Tap.Wait, note.atTap(null, known = false, aside = "fast"))
        assertEquals(NoSixtyNote.Tap.Toggle, note.atTap(null, known = true, aside = null))
    }

    /** The player remembers for each film why it stepped aside: the first reason stays, and other films are not touched. */
    @Test fun thePlayerRemembersWhyAFilmSteppedAside() {
        films.told("a", FilmPictures.Track(dolbyVision = false, hdr = false))
        films.told("b", FilmPictures.Track(dolbyVision = false, hdr = false))
        assertEquals(NoSixtyNote.Tap.Toggle, films.tap("a"))
        films.aside("a", "fast")
        films.aside("a", "rate")
        assertEquals(NoSixtyNote.Tap.Say("This video is already smooth"), films.tap("a"))
        assertEquals(NoSixtyNote.Tap.Toggle, films.tap("b"))
        films.aside("b", "rate")
        assertEquals(NoSixtyNote.Tap.Say("60 fps smooth isn't available for this video"), films.tap("b"))
    }
}
