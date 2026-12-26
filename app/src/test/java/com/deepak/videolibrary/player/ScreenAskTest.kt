package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Which rate the player asks the screen for: 60 while smooth playback runs, and 120 for a large film without it on a
 * screen that also has a mode of its own under 60.
 */
class ScreenAskTest {
    /** A tablet of 2560 by 1600 whose screen has the modes 120, 96, 60, 48 and 30. */
    private val tablet = listOf(120f, 96f, 60f, 48f, 30f)

    /** A screen that can do 60 and 120 and nothing else, as a phone's. */
    private val both = listOf(60f, 120f)

    private fun filmAsks(
        width: Int = 3840, height: Int = 2160, rate: Float = 23.976f, screenWidth: Int = 2560, screenHeight: Int = 1600,
        rates: List<Float> = tablet, batterySaver: Boolean = false,
    ) = ScreenAsk.filmAsks(width, height, rate, screenWidth, screenHeight, rates, batterySaver)

    // ---- Smooth playback asks as it always did ----

    @Test fun smoothPlaybackAsksForTheModeNearestSixty() {
        assertEquals(60f, ScreenAsk.wanted(sixty = true, film = false, rates = both))
        assertEquals(59.94f, ScreenAsk.wanted(sixty = true, film = false, rates = listOf(59.94f, 120f)))
        assertEquals(60f, ScreenAsk.wanted(sixty = true, film = false, rates = listOf(60f, 90f)))
        assertEquals(61.5f, ScreenAsk.wanted(sixty = true, film = false, rates = listOf(61.5f, 120f)))
        assertNull(ScreenAsk.wanted(sixty = true, film = false, rates = listOf(90f)))
        assertNull(ScreenAsk.wanted(sixty = true, film = false, rates = listOf(62f, 120f)))
        assertNull(ScreenAsk.wanted(sixty = true, film = false, rates = emptyList()))
    }

    /** While smooth playback runs, what the film would ask for by itself plays no part. */
    @Test fun whileSmoothPlaybackRunsTheFilmsOwnAskChangesNothing() {
        for (rates in listOf(both, listOf(59.94f, 119.88f), listOf(90f), listOf(48f, 60f, 120f))) {
            assertEquals(ScreenAsk.wanted(sixty = true, film = false, rates = rates), ScreenAsk.wanted(sixty = true, film = true, rates = rates))
        }
    }

    @Test fun aFilmThatDoesNotAskLeavesTheScreenAsItIs() {
        for (rates in listOf(both, listOf(60f), listOf(48f, 60f, 90f, 120f), emptyList())) assertNull(ScreenAsk.wanted(sixty = false, film = false, rates = rates))
    }

    // ---- A large film without smooth playback ----

    @Test fun aFilmsOwnAskIsTheModeNearest120OrNothing() {
        assertEquals(120f, ScreenAsk.wanted(sixty = false, film = true, rates = listOf(48f, 60f, 120f)))
        assertEquals(119.88f, ScreenAsk.wanted(sixty = false, film = true, rates = listOf(60f, 119.88f)))
        assertNull(ScreenAsk.wanted(sixty = false, film = true, rates = listOf(60f, 90f)))
        assertNull(ScreenAsk.wanted(sixty = false, film = true, rates = listOf(60f)))
    }

    @Test fun aFilmLargerThanTheScreenWhoseRateGoesInto120Asks() {
        for (rate in listOf(23.976f, 24f, 29.97f, 30f, 59.94f, 60f)) assertEquals("at $rate", true, filmAsks(rate = rate))
        // The screen may be told upright while the film lies sideways.
        assertEquals(true, filmAsks(screenWidth = 1600, screenHeight = 2560))
        // Larger in one way is larger: a wide film of 3840 by 1600.
        assertEquals(true, filmAsks(width = 3840, height = 1600))
    }

    @Test fun aRateThatDoesNotGoInto120DoesNotAsk() {
        for (rate in listOf(25f, 50f, 48f, 23.5f, 0f, -1f)) assertEquals("at $rate", false, filmAsks(rate = rate))
    }

    /** A film of more than 60 pictures a second has the player's own way with the screen (its fastest mode): that stays. */
    @Test fun aFilmFasterThanSixtyIsLeftToThePlayersOwnWay() {
        for (rate in listOf(90f, 119.88f, 120f, 61.5f)) assertEquals("at $rate", false, filmAsks(rate = rate, rates = listOf(48f, 60f, 120f, 144f)))
        assertEquals(true, filmAsks(rate = 60f, rates = listOf(48f, 60f, 120f, 144f)))
    }

    /** A run for smooth playback puts the screen's mode back as it always did; another run only when it set one. */
    @Test fun theModeIsPutBackAsBeforeForSmoothPlaybackAndElseOnlyByARunThatSetOne() {
        assertEquals(true, ScreenAsk.putsBack(sixty = true, changed = false))
        assertEquals(true, ScreenAsk.putsBack(sixty = true, changed = true))
        assertEquals(true, ScreenAsk.putsBack(sixty = false, changed = true))
        assertEquals(false, ScreenAsk.putsBack(sixty = false, changed = false))
    }

    @Test fun aFilmThatFitsTheScreenDoesNotAsk() {
        assertEquals(false, filmAsks(width = 1920, height = 1080))
        assertEquals(false, filmAsks(width = 2560, height = 1600))
        assertEquals(false, filmAsks(width = 0, height = 0))
    }

    /** Also where the screen has a mode under 60: without a mode near 120 there is nothing to ask for. */
    @Test fun aScreenWithoutAModeNear120IsNotAsked() {
        assertEquals(false, filmAsks(rates = listOf(96f, 60f, 48f, 30f)))
        assertEquals(false, filmAsks(rates = listOf(48f, 60f)))
        assertEquals(false, filmAsks(rates = listOf(48f, 60f, 90f)))
        assertEquals(false, filmAsks(rates = listOf(60f)))
        assertEquals(false, filmAsks(rates = emptyList()))
        assertEquals(true, filmAsks(rates = listOf(48f, 60f, 119.88f)))
    }

    // ---- Only a screen with a mode of its own under 60 is asked ----

    /** A screen with a mode of its own under 60 can be put to a slow mode for a film: there the ask for 120 is made. */
    @Test fun aScreenWithAModeOfItsOwnUnderSixtyIsAsked() {
        for (rate in listOf(23.976f, 29.97f)) assertEquals("at $rate", true, filmAsks(rate = rate, rates = tablet))
        assertEquals(true, filmAsks(rates = listOf(48f, 60f, 120f)))
        assertEquals(true, filmAsks(rates = listOf(30f, 60f, 120f)))
        assertEquals(true, filmAsks(rates = listOf(50f, 60f, 120f)))
        // Under 60 begins where the screen's 60 ends: 2 under it.
        assertEquals(true, filmAsks(rates = listOf(58f, 120f)))
    }

    /** A screen of 60 and 120 alone is left as it is, whatever the film's rate. */
    @Test fun aScreenWithNoModeOfItsOwnUnderSixtyIsLeftAsItIs() {
        for (rate in listOf(23.976f, 24f, 29.97f, 30f, 59.94f, 60f)) assertEquals("at $rate", false, filmAsks(rate = rate, rates = both))
        assertEquals(false, filmAsks(rates = listOf(60f, 90f, 120f)))
        // A mode a little under 60 is the screen's 60, not a mode of its own under it.
        assertEquals(false, filmAsks(rates = listOf(59.94f, 119.88f)))
        assertEquals(false, filmAsks(rates = listOf(58.1f, 120f)))
    }

    /** On such a screen no mode is asked for at all, so nothing is set there and nothing is put back. */
    @Test fun onAScreenWithNoModeUnderSixtyNoModeIsAskedFor() {
        assertNull(ScreenAsk.wanted(sixty = false, film = filmAsks(rates = both), rates = both))
        assertEquals(120f, ScreenAsk.wanted(sixty = false, film = filmAsks(rates = tablet), rates = tablet))
    }

    /** The film that plays now is asked about in the same way: the screens differ in their modes alone. */
    @Test fun theFilmThatPlaysAsksOnlyOnAScreenWithAModeUnderSixty() {
        ScreenAsk.newFilm()
        ScreenAsk.film(3840, 2160, 23.976f, sixty = false)
        assertEquals(true, ScreenAsk.asksNow(2560, 1600, tablet, batterySaver = false))
        assertEquals(false, ScreenAsk.asksNow(2560, 1600, both, batterySaver = false))
    }

    @Test fun notWhileAndroidsBatterySaverIsOn() = assertEquals(false, filmAsks(batterySaver = true))

    // ---- The film that plays, and when the screen is looked at anew ----

    /** While smooth playback runs the film's size and rate change nothing: the screen is looked at exactly when it was before. */
    @Test fun whileSmoothPlaybackRunsTheFilmIsNoReasonToLookAnew() {
        ScreenAsk.newFilm()
        assertEquals(0, ScreenAsk.film(3840, 2160, 23.976f, sixty = true))
        assertEquals(0, ScreenAsk.film(1920, 1080, 25f, sixty = true))
        assertEquals(false, ScreenAsk.asksNow(2560, 1600, tablet, batterySaver = false))
    }

    @Test fun withoutSmoothPlaybackAnotherSizeOrRateIsAReasonToLookAnew() {
        ScreenAsk.newFilm()
        val first = ScreenAsk.film(3840, 2160, 23.976f, sixty = false)
        assertEquals(first, ScreenAsk.film(3840, 2160, 23.976f, sixty = false))
        assertEquals(true, ScreenAsk.asksNow(2560, 1600, tablet, batterySaver = false))
        val second = ScreenAsk.film(1920, 1080, 23.976f, sixty = false)
        assertEquals(false, first == second)
        assertEquals(false, ScreenAsk.asksNow(2560, 1600, tablet, batterySaver = false))
        assertEquals(false, second == ScreenAsk.film(1920, 1080, 25f, sixty = false))
    }

    // ---- The rate of a film whose file names none ----

    /** Pictures [count] long, each [everyUs] after the one before, from [fromUs] on. */
    private fun PictureRate.play(count: Int, everyUs: Double, fromUs: Long = 1_000_000_000_000L, whole: Boolean = false) {
        for (k in 0 until count) {
            val us = fromUs + (k * everyUs).toLong()
            picture(if (whole) us / 1000 * 1000 else us)
        }
    }

    @Test fun theRateIsMeasuredFromThePicturesThatAreShown() {
        val rate = PictureRate()
        rate.play(47, 1_000_000.0 * 1001 / 24000)
        assertEquals(0f, rate.rate)
        rate.play(48, 1_000_000.0 * 1001 / 24000)
        assertEquals(23.976f, rate.rate, 0.005f)
    }

    /** Many files tell their pictures' times in whole milliseconds: over two seconds that still tells 23.976 from 24 and from 25. */
    @Test fun timesInWholeMillisecondsGiveTheRateNearlyAsWell() {
        val film = PictureRate().apply { play(48, 1_000_000.0 * 1001 / 24000, whole = true) }
        assertEquals(23.976f, film.rate, 0.015f)
        assertEquals(true, filmAsks(rate = film.rate))
        val pal = PictureRate().apply { play(48, 40_000.0, whole = true) }
        assertEquals(25f, pal.rate, 0.015f)
        assertEquals(false, filmAsks(rate = pal.rate))
    }

    @Test fun aJumpBeginsTheMeasureAnewAndKeepsWhatWasMeasured() {
        val rate = PictureRate()
        rate.play(48, 41_708.0)
        val before = rate.rate
        // Thirty pictures of another rate, then a jump forwards and one backwards: no 48 in a row, so nothing changes.
        rate.play(30, 40_000.0, fromUs = 1_000_003_000_000L)
        rate.play(30, 40_000.0, fromUs = 1_000_900_000_000L)
        rate.play(47, 40_000.0, fromUs = 1_000_100_000_000L)
        assertEquals(before, rate.rate)
        // The forty-eighth picture after the last jump completes a stretch that began at the jump.
        rate.picture(1_000_100_000_000L + 47 * 40_000L)
        assertEquals(25f, rate.rate, 0.005f)
    }

    @Test fun aMeasureWithinHalfAPercentChangesNothingAndAnotherRateTakesItsPlace() {
        val rate = PictureRate()
        rate.play(48, 41_708.0)
        val before = rate.rate
        rate.play(48, 41_650.0, fromUs = 1_000_010_000_000L)
        assertEquals(before, rate.rate)
        rate.play(48, 40_000.0, fromUs = 1_000_020_000_000L)
        assertEquals(25f, rate.rate, 0.005f)
        rate.forget()
        assertEquals(0f, rate.rate)
    }

    /** A picture the player left out makes one step twice as long: such a stretch tells no rate, and what was measured stays. */
    @Test fun aStretchWithAPictureLeftOutTellsNoRate() {
        val rate = PictureRate()
        rate.play(48, 41_708.0)
        val before = rate.rate
        for (k in 0 until 49) if (k != 20) rate.picture(1_000_010_000_000L + (k * 41_708.3).toLong())
        assertEquals(before, rate.rate)
        val fresh = PictureRate()
        for (k in 0 until 49) if (k != 20) fresh.picture(1_000_000_000_000L + (k * 41_708.3).toLong())
        assertEquals(0f, fresh.rate)
    }

    /** A film whose file names no rate asks once its pictures have told it. */
    @Test fun aFilmWithoutANamedRateAsksOnceItsPicturesHaveToldIt() {
        ScreenAsk.newFilm()
        val unknown = ScreenAsk.film(3840, 2160, 0f, sixty = false)
        assertEquals(false, ScreenAsk.asksNow(2560, 1600, tablet, batterySaver = false))
        for (k in 0 until 48) ScreenAsk.picture(1_000_000_000_000L + (k * 41_708.3).toLong())
        val known = ScreenAsk.film(3840, 2160, 0f, sixty = false)
        assertEquals(false, unknown == known)
        assertEquals(true, ScreenAsk.asksNow(2560, 1600, tablet, batterySaver = false))
        assertEquals(known, ScreenAsk.film(3840, 2160, 0f, sixty = false))
    }

    /** While smooth playback runs the pictures shown are the smoothed ones: they say nothing about the film's own rate. */
    @Test fun picturesShownWhileSmoothPlaybackRunsAreNotMeasured() {
        ScreenAsk.newFilm()
        ScreenAsk.film(3840, 2160, 0f, sixty = true)
        for (k in 0 until 48) ScreenAsk.picture(1_000_000_000_000L + k * 16_667L)
        ScreenAsk.film(3840, 2160, 0f, sixty = false)
        assertEquals(false, ScreenAsk.asksNow(2560, 1600, tablet, batterySaver = false))
    }

    @Test fun anotherFilmBeginsUnmeasured() {
        ScreenAsk.newFilm()
        ScreenAsk.film(3840, 2160, 0f, sixty = false)
        for (k in 0 until 48) ScreenAsk.picture(1_000_000_000_000L + (k * 41_708.3).toLong())
        ScreenAsk.film(3840, 2160, 0f, sixty = false)
        assertEquals(true, ScreenAsk.asksNow(2560, 1600, tablet, batterySaver = false))
        ScreenAsk.newFilm()
        ScreenAsk.film(3840, 2160, 0f, sixty = false)
        assertEquals(false, ScreenAsk.asksNow(2560, 1600, tablet, batterySaver = false))
    }
}
