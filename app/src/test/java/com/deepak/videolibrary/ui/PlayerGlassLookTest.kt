package com.deepak.videolibrary.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Glass controls appear in the liquid themes with the glass effect
 * on. The glass has no blur behind it (the video picture is never blurred), so its veils alone must keep white symbols
 * and words readable, even over a white picture.
 */
class PlayerGlassLookTest {
    private val glassOn = GlassSettings()
    private val glassOff = GlassSettings(glassOn = false)
    private val cinema = themeFamilies.first { it.key == "CINEMA_GLASS" }

    @Test fun onlyCinemaGlassCinemaDropletAndLagoonHaveGlassPlayers() {
        val glass = libraryThemes.filter { playerGlassOn(it, glassOn) }.map { it.id }.toSet()
        assertEquals(setOf(cinema.day.id, cinema.night.id, "CINEMA_DROPLET_DAY", "CINEMA_DROPLET_NIGHT",
            "LAGOON_GLASS_DAY", "LAGOON_GLASS_NIGHT"), glass)
    }

    @Test fun studioPlayerColorsKeepTextAndControlsReadableInEveryTheme() {
        val looks = libraryThemes.filter { it.studio != null }
        assertEquals(StudioStyle.entries.size * 2, looks.size)
        looks.forEach { look ->
            assertTrue(look.id, contrast(Color.White, look.playbackPanel) >= 4.5f)
            assertTrue(look.id, contrast(look.playbackAccent, look.playbackPanel) >= 4.5f)
            assertTrue(look.id, contrast(studioInk(look.playbackAccent), look.playbackAccent) >= 4.5f)
        }
    }

    @Test fun tintedGlassIsStillGlass() {
        assertTrue(playerGlassOn(glassLook(cinema.night, glassOn = true, tinted = true), glassOn))
    }

    @Test fun withTheGlassEffectOffNoLookHasAGlassPlayer() {
        libraryThemes.forEach { look ->
            val solid = glassLook(look, glassOn = false, tinted = false)
            // As the app sets it: the look made solid and the setting off. Either one alone is enough.
            assertFalse(look.id, playerGlassOn(solid, glassOff))
            assertFalse(look.id, playerGlassOn(look, glassOff))
            assertFalse(look.id, playerGlassOn(solid, glassOn))
        }
    }

    @Test fun whiteSymbolsShowOnAGlassButtonOverAWhitePicture() {
        assertTrue(contrast(Color.White, PLAYER_GLASS_VEIL.compositeOver(Color.White)) >= 3f)
    }

    @Test fun wordsAndChipsReadOnAGlassPanelOverAWhitePicture() {
        val panel = PLAYER_PANEL_VEIL.compositeOver(Color.White)
        assertTrue("words", contrast(Color.White, panel) >= 4.5f)
        // The player's chips (onDark) sit on the panel: their words read, and the chosen one stands out.
        listOf(cinema.day, cinema.night).forEach { look ->
            val choice = choicePalette(look, onDark = true)
            val notChosen = choice.track.compositeOver(panel)
            assertTrue("${look.id} words on a chip", contrast(choice.label, notChosen) >= 4.5f)
            assertTrue("${look.id} chosen against not chosen", contrast(choice.pill, notChosen) >= 3f)
        }
    }

    /** Glass, not a solid plate: the picture still shows through both veils. */
    @Test fun thePictureShowsThroughTheGlass() {
        assertTrue(PLAYER_GLASS_VEIL.alpha <= 0.6f)
        assertTrue(PLAYER_PANEL_VEIL.alpha <= 0.85f)
    }

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }
}
