package com.deepak.videolibrary.ui

import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Glass in every theme (owner, 2026-12-15), as Pixallery does it: Clear is the theme's own see-through glass, Tinted
 * puts a thick frost under the bars' words, and Glass effect off gives solid bars.
 */
class GlassLookTest {
    private val look = themeFamilies.first { it.key == "OCEAN" }.night

    /** Colours keep their see-through amount in 256 steps. */
    private val STEP = 1f / 255f

    @Test fun clearIsTheThemeItself() {
        assertSame(look, glassLook(look, glassOn = true, tinted = false))
    }

    @Test fun tintedPutsAThickFrostUnderTheBarsWords() {
        val tinted = glassLook(look, glassOn = true, tinted = true)
        assertTrue(tinted.glassTint.alpha >= 0.9f - STEP)
        assertEquals(look.glassFallback.copy(alpha = 1f), tinted.glassTint.copy(alpha = 1f))
        assertTrue(tinted.tinted)
    }

    @Test fun theLensBarsFollowClearAndTintedToo() {
        val lensLook = themeFamilies.first { it.key == "LIQUID_GLASS" }.day
        val clear = lensTint(glassLook(lensLook, glassOn = true, tinted = false))
        val tinted = lensTint(glassLook(lensLook, glassOn = true, tinted = true))
        assertEquals(LENS_TINT_ALPHA, clear.alpha, STEP)
        assertTrue(tinted.alpha >= 0.9f - STEP)
        assertTrue(tinted != Color.Unspecified)
    }

    @Test fun glassOffGivesSolidBarsAndPanels() {
        val solid = glassLook(look, glassOn = false, tinted = true)
        assertEquals(look.menu, solid.glassTint)
        assertEquals(look.menu, solid.card)
        assertNull(solid.panelFill)
        assertTrue(solid.reduceTransparency)
    }

    // ---- Cinema Glass's Tint and Blur sliders (owner, 2026-12-15: "adjustable tint/blur/reduced transparency") ----

    private val cinema = themeFamilies.first { it.key == "CINEMA_GLASS" }
    private val cinemaLooks = listOf(cinema.day, cinema.night)

    /** Every film the Tint slider moves: the blurred bars' and the lens bars', by day and by night. */
    private val films = cinemaLooks.flatMap { listOf(it.glassTint.alpha, it.lensTintAlpha) }

    @Test fun atTheSlidersStartCinemaGlassIsExactlyAsDesigned() {
        assertEquals(0.30f, LIQUID_TINT_DEFAULT, 0f)
        cinemaLooks.forEach { look ->
            assertSame(look, glassLook(look, glassOn = true, tinted = false))
            assertSame(look, glassLook(look, glassOn = true, tinted = false, liquidTint = LIQUID_TINT_DEFAULT))
        }
        // The sums give the designed values back to the last bit, not only nearly.
        films.forEach { base -> assertEquals(base, liquidTintAlpha(base, LIQUID_TINT_DEFAULT), 0f) }
        assertEquals(Color(0x821D1D23), glassLook(cinema.night, glassOn = true, tinted = false).glassTint)
        assertEquals(Color(0xAEF5F7FA), glassLook(cinema.day, glassOn = true, tinted = false).glassTint)
        // By night the lens bar's film is thin (owner, 2026-12-16: the glass looked "white matte"): the bar is clear,
        // and its shader dims bright covers under the words instead.
        assertEquals(0.22f, lensTint(glassLook(cinema.night, glassOn = true, tinted = false)).alpha, STEP)
        assertEquals(0.68f, lensTint(glassLook(cinema.day, glassOn = true, tinted = false)).alpha, STEP)
    }

    @Test fun moreTintNeverGivesAThinnerFilm() {
        films.forEach { base ->
            var last = liquidTintAlpha(base, 0f)
            for (step in 1..100) {
                val now = liquidTintAlpha(base, step / 100f)
                assertTrue("base $base at $step", now >= last)
                last = now
            }
            assertTrue("base $base", liquidTintAlpha(base, 0f) < base && base < liquidTintAlpha(base, 1f))
        }
    }

    @Test fun tintRunsFromClearButReadableToNearlySolid() {
        films.forEach { base ->
            // No clearer than the film the bars already use where nothing is blurred, and never quite solid. The one
            // film that may go clear altogether is the night lens bar's: its shader keeps the words readable.
            if (base != cinema.night.lensTintAlpha) assertTrue("base $base at 0", liquidTintAlpha(base, 0f) >= 0.30f)
            assertTrue("base $base at 1", liquidTintAlpha(base, 1f) in 0.85f..0.99f)
        }
        assertEquals(0f, liquidTintAlpha(cinema.night.lensTintAlpha, 0f), 0f)
    }

    @Test fun aTintOffTheSliderCountsAsItsNearestEnd() {
        listOf(0f, 0.1f, 0.5f, 0.68f, 1f).forEach { base ->
            assertEquals(liquidTintAlpha(base, 0f), liquidTintAlpha(base, -3f), 0f)
            assertEquals(liquidTintAlpha(base, 1f), liquidTintAlpha(base, 9f), 0f)
            assertEquals(base, liquidTintAlpha(base, Float.NaN), 0f)
            for (step in 0..10) assertTrue("base $base at $step", liquidTintAlpha(base, step / 10f) in 0f..1f)
        }
    }

    @Test fun theTintSliderThickensTheBlurredBarsAndTheLensBarsOfCinemaGlass() {
        cinemaLooks.forEach { look ->
            val clear = glassLook(look, glassOn = true, tinted = false, liquidTint = 0f)
            val thick = glassLook(look, glassOn = true, tinted = false, liquidTint = 1f)
            assertTrue(look.id, clear.glassTint.alpha < look.glassTint.alpha && look.glassTint.alpha < thick.glassTint.alpha)
            assertTrue(look.id, lensTint(clear).alpha < lensTint(look).alpha && lensTint(look).alpha < lensTint(thick).alpha)
            // Nearly solid at the slider's end (the thin night film reaches a little less than the others).
            assertTrue(look.id, lensTint(thick).alpha >= 0.85f)
            // Only how see-through the film is changes: its colour, and everything else about the look, stay.
            assertEquals(look.glassTint.copy(alpha = 1f), thick.glassTint.copy(alpha = 1f))
            assertEquals(look, thick.copy(glassTint = look.glassTint, lensTintAlpha = look.lensTintAlpha))
            // The slider stands in for Clear or Tinted here, so another theme's saved Tinted is not followed.
            assertEquals(thick, glassLook(look, glassOn = true, tinted = true, liquidTint = 1f))
            assertSame(look, glassLook(look, glassOn = true, tinted = true))
            // Glass effect off is solid wherever the slider was left.
            assertEquals(glassLook(look, glassOn = false, tinted = false), glassLook(look, glassOn = false, tinted = false, liquidTint = 1f))
        }
    }

    @Test fun theOtherThemesTakeNoNoticeOfTheTintSlider() {
        val others = libraryThemes.filterNot { it.liquid }
        assertEquals(12, others.size)
        others.forEach { other ->
            listOf(0f, LIQUID_TINT_DEFAULT, 1f).forEach { tint ->
                assertSame(other, glassLook(other, glassOn = true, tinted = false, liquidTint = tint))
                assertEquals(glassLook(other, glassOn = true, tinted = true), glassLook(other, glassOn = true, tinted = true, liquidTint = tint))
                assertEquals(glassLook(other, glassOn = false, tinted = false), glassLook(other, glassOn = false, tinted = false, liquidTint = tint))
            }
        }
    }

    @Test fun theBlurSliderRunsFromNoneToTwiceTheThemesOwn() {
        assertEquals(1f, liquidBlurScale(LIQUID_BLUR_DEFAULT), 0f)
        assertEquals(0f, liquidBlurScale(-1f), 0f)
        assertEquals(LIQUID_BLUR_MAX, liquidBlurScale(5f), 0f)
        assertEquals(2f, LIQUID_BLUR_MAX, 0f)
        assertEquals(1f, liquidBlurScale(Float.NaN), 0f)
        // Every other theme, and Cinema Glass until its slider is moved, has the blur it always had.
        assertEquals(1f, GlassSettings().blurScale, 0f)
    }

    @Test fun aSlidersPlaceIsSavedInHundredths() {
        assertEquals(LIQUID_TINT_DEFAULT, sliderHundredths(0.30f), 0f)
        assertEquals(LIQUID_TINT_DEFAULT, sliderHundredths(0.3049f), 0f)
        assertEquals(0.31f, sliderHundredths(0.3051f), 0f)
        assertEquals(LIQUID_BLUR_DEFAULT, sliderHundredths(1.004f), 0f)
        assertEquals(0f, sliderHundredths(Float.NaN), 0f)
    }

    /** While a slider is held the app is re-themed in a few steps, not at every hundredth. */
    @Test fun aHeldSliderReThemesInAFewSteps() {
        assertEquals(0.30f, sliderCoarse(0.31f, 0.05f), 0.0001f)
        assertEquals(0.35f, sliderCoarse(0.33f, 0.05f), 0.0001f)
        assertEquals(0f, sliderCoarse(0.02f, 0.05f), 0.0001f)
        assertEquals(1f, sliderCoarse(0.99f, 0.05f), 0.0001f)
        assertEquals(1.3f, sliderCoarse(1.26f, 0.1f), 0.0001f)
        assertEquals(0f, sliderCoarse(Float.NaN, 0.05f), 0.0001f)
        assertEquals(21, (0..100).map { sliderCoarse(it / 100f, 0.05f) }.map { Math.round(it * 100) }.toSet().size)
    }

    /** Owner, 2026-12-16: "add 2 new slider for all the themes one for tint and one for clear". */
    @Test fun `at the sliders' middles every theme is as it was, in both glass styles`() {
        for (look in libraryThemes) {
            assertEquals(look.id, glassLook(look, glassOn = true, tinted = false), glassLook(look, glassOn = true, tinted = false, otherTint = GLASS_LEVEL_DEFAULT, clearLevel = GLASS_LEVEL_DEFAULT))
            assertEquals(look.id, glassLook(look, glassOn = true, tinted = true), glassLook(look, glassOn = true, tinted = true, otherTint = GLASS_LEVEL_DEFAULT, clearLevel = GLASS_LEVEL_DEFAULT))
        }
        // The other themes' Clear at its middle is the theme itself, and Tinted the frost it always was.
        for (look in libraryThemes.filterNot { it.liquid }) {
            assertSame(look.id, look, glassLook(look, glassOn = true, tinted = false))
            assertEquals(look.id, maxOf(0.9f, look.glassTint.alpha), glassLook(look, glassOn = true, tinted = true).glassTint.alpha, 0.005f)
        }
        assertEquals(1f, clearBlurScale(GLASS_LEVEL_DEFAULT), 0.005f)
    }

    @Test fun `the tint slider thins and thickens the other themes' tinted glass and nothing else`() {
        for (look in libraryThemes.filter { !it.liquid && it.glass }) {
            val thin = glassLook(look, glassOn = true, tinted = true, otherTint = 0f)
            val middle = glassLook(look, glassOn = true, tinted = true)
            val thick = glassLook(look, glassOn = true, tinted = true, otherTint = 1f)
            assertEquals(look.id + ": at its start, the theme's own clear film", look.glassTint.alpha, thin.glassTint.alpha, 0.005f)
            assertEquals(look.id + ": at its end, solid", 1f, thick.glassTint.alpha, 0.005f)
            assertTrue(look.id, thin.glassTint.alpha <= middle.glassTint.alpha && middle.glassTint.alpha <= thick.glassTint.alpha)
            assertTrue(thin.tinted && thick.tinted)
            assertEquals(look.ink, thick.ink)
            assertEquals(look.background, thick.background)
            // It is for Tinted only: Clear does not follow it.
            assertSame(look, glassLook(look, glassOn = true, tinted = false, otherTint = 1f))
        }
        // A look with no glass, and the two Cinema themes (which have a Tint of their own), are not moved by it.
        for (look in libraryThemes.filter { !it.glass || it.liquid }) {
            assertEquals(look.id, glassLook(look, glassOn = true, tinted = true), glassLook(look, glassOn = true, tinted = true, otherTint = 1f))
            assertEquals(look.id, glassLook(look, glassOn = true, tinted = false), glassLook(look, glassOn = true, tinted = false, otherTint = 0f))
        }
    }

    @Test fun `the clear slider makes clear glass clearer one way and more blurred the other`() {
        // The other themes: thinner films past the middle, the theme itself before it; the blur follows.
        for (look in libraryThemes.filter { !it.liquid && it.glass }) {
            val clearest = glassLook(look, glassOn = true, tinted = false, clearLevel = 1f)
            assertTrue(look.id, clearest.glassTint.alpha <= look.glassTint.alpha)
            if (look.glassTint.alpha > 0f) assertTrue(look.id, clearest.glassTint.alpha < look.glassTint.alpha)
            assertSame(look.id, look, glassLook(look, glassOn = true, tinted = false, clearLevel = 0f))
            assertEquals(look.ink, clearest.ink)
            // Tinted does not follow it.
            assertEquals(glassLook(look, glassOn = true, tinted = true), glassLook(look, glassOn = true, tinted = true, clearLevel = 1f))
        }
        assertEquals(LIQUID_BLUR_MAX, clearBlurScale(0f), 0.005f)
        assertEquals(CLEAREST_BLUR, clearBlurScale(1f), 0.005f)
        assertTrue("never no blur at all: a bar would swap its glass for a thicker film", clearBlurScale(1f) > 0f)
        assertTrue(clearBlurScale(0.25f) > 1f && clearBlurScale(0.75f) < 1f)
        // Cinema Glass and Cinema Droplet: the middle is the clear glass they had; back to the theme as made at the
        // start; clearer still at the end.
        for (look in libraryThemes.filter { it.liquid }) {
            val middle = glassLook(look, glassOn = true, tinted = false, clear = true)
            assertEquals(look.id, CLEAR_FILM, middle.glassTint.alpha, 0.005f)
            val start = glassLook(look, glassOn = true, tinted = false, clear = true, clearLevel = 0f)
            assertEquals(look.id, look.glassTint.alpha, start.glassTint.alpha, 0.005f)
            assertEquals(look.id, look.blurRadius, start.blurRadius)
            assertEquals(look.id, look.card.alpha, start.card.alpha, 0.005f)
            val end = glassLook(look, glassOn = true, tinted = false, clear = true, clearLevel = 1f)
            assertTrue(look.id, end.glassTint.alpha < middle.glassTint.alpha && end.card.alpha < middle.card.alpha)
            assertTrue(look.id, end.blurRadius > 0.dp && end.blurRadius < middle.blurRadius)
            assertTrue(start.clear && middle.clear && end.clear)
            // With nothing chosen they are the film they were made with, whatever the Clear slider says.
            assertEquals(look.id, glassLook(look, glassOn = true, tinted = false), glassLook(look, glassOn = true, tinted = false, clearLevel = 1f))
        }
    }

    @Test fun `the new sliders catch at their middle so the theme as made can be found again`() {
        assertEquals(GLASS_LEVEL_DEFAULT, sliderCatch(0.48f), 0f)
        assertEquals(GLASS_LEVEL_DEFAULT, sliderCatch(0.53f), 0f)
        assertEquals(GLASS_LEVEL_DEFAULT, sliderCatch(GLASS_LEVEL_DEFAULT), 0f)
        assertEquals(0.45f, sliderCatch(0.45f), 0f)
        assertEquals(0.56f, sliderCatch(0.56f), 0f)
        assertEquals(0f, sliderCatch(0f), 0f)
        assertEquals(1f, sliderCatch(1f), 0f)
        assertTrue(sliderCatch(Float.NaN).isNaN())
        // What is saved and shown at the catch is the middle to the last bit.
        assertEquals(GLASS_LEVEL_DEFAULT, sliderHundredths(sliderCatch(0.512f)), 0f)
        assertEquals(GLASS_LEVEL_DEFAULT, sliderCoarse(sliderCatch(0.512f), 0.05f), 0f)
    }
}
