package com.deepak.videolibrary

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.deepak.videolibrary.ui.DEFAULT_FAMILY
import com.deepak.videolibrary.ui.LibraryTheme
import com.deepak.videolibrary.ui.ThemeMode
import com.deepak.videolibrary.ui.familyKeyFor
import com.deepak.videolibrary.ui.libraryThemes
import com.deepak.videolibrary.ui.lookFor
import com.deepak.videolibrary.ui.onAccentFor
import com.deepak.videolibrary.ui.themeFamilies
import org.junit.Assert.*
import org.junit.Test

/**
 * Pixallery's themes (owner, 2026-12-15): six families, each with a day and a night look; Aurora left out. Every
 * theme is glass, and each look keeps its text readable.
 */
class SkyWingThemeCatalogTest {
    /** Cinema Glass (owner, 2026-12-15: "go ahead with the new theme, name it Cinema Glass"): a seventh theme beside the six. */
    @Test fun cinemaGlassIsTheSeventhTheme() {
        val cinema = themeFamilies[6]
        assertEquals("CINEMA_GLASS", cinema.key)
        assertEquals("Cinema Glass", cinema.label)
        assertEquals("CINEMA_GLASS", familyKeyFor("CINEMA_GLASS"))
        assertEquals("CINEMA_GLASS", familyKeyFor("CINEMA_GLASS_NIGHT"))
        // Cinema Droplet (the eighth) is found by its own name, not taken for Cinema Glass.
        assertEquals("CINEMA_DROPLET", familyKeyFor("CINEMA_DROPLET"))
        assertEquals("CINEMA_DROPLET", familyKeyFor("CINEMA_DROPLET_DAY"))
        // The approved mockup's colours: near-black with soft white words at night, cool white with dark words by day.
        assertEquals(Color(0xFF0A0A0E), cinema.night.background)
        assertEquals(Color(0xFFFAFAFC), cinema.night.ink)
        assertEquals(Color(0xFF68B9FF), cinema.night.accent)
        assertEquals(Color(0xFFF0F3FA), cinema.day.background)
        assertEquals(Color(0xFF12151D), cinema.day.ink)
        assertEquals(Color(0xFF0063C6), cinema.day.accent)
        // Its bar bends what is behind it. Lagoon joins Cinema Glass and Cinema Droplet on the liquid path.
        // the other themes stay as they were.
        assertTrue(cinema.day.lens && cinema.night.lens)
        assertEquals(
            setOf("CINEMA_GLASS_DAY", "CINEMA_GLASS_NIGHT", "CINEMA_DROPLET_DAY", "CINEMA_DROPLET_NIGHT", "LAGOON_GLASS_DAY", "LAGOON_GLASS_NIGHT"),
            libraryThemes.filter { it.liquid }.map { it.id }.toSet(),
        )
        // The six earlier themes keep the glass they had: the same tint over a lens bar, colours as they are.
        themeFamilies.take(6).flatMap { listOf(it.day, it.night) }.forEach { look ->
            assertFalse(look.id, look.liquid)
            assertEquals(look.id, com.deepak.videolibrary.ui.LENS_TINT_ALPHA, look.lensTintAlpha, 0f)
            assertEquals(look.id, 1f, look.lensSaturation, 0f)
        }
        // The chosen tab is a film of glass, not a colour, as in the mockup.
        assertNotNull(cinema.day.accentFill)
        assertNotNull(cinema.night.accentFill)
    }

    @Test fun thirteenFamiliesEachWithADayAndANightLook() {
        assertEquals(listOf("OCEAN", "PEARL", "GALLERY", "PRISM", "LIQUID_GLASS", "CLEAR_GLASS", "CINEMA_GLASS", "CINEMA_DROPLET",
            "LAGOON_GLASS", "REDLINE", "SUGAR_POP", "NIGHTWAVE", "FIESTA"), themeFamilies.map { it.key })
        assertEquals(listOf("Ocean", "Pearl", "Gallery", "Prism", "Liquid Glass", "Clear Glass", "Cinema Glass", "Cinema Droplet",
            "Lagoon Glass", "Redline", "Sugar Pop", "Nightwave", "Fiesta"), themeFamilies.map { it.label })
        assertEquals("LIQUID_GLASS", DEFAULT_FAMILY)
        themeFamilies.forEach { family ->
            assertTrue(family.key, family.day.light && !family.night.light)
            assertEquals(family.key + "_DAY", family.day.id)
            assertEquals(family.key + "_NIGHT", family.night.id)
            assertTrue(family.key, family.day.glass && family.night.glass)
            assertTrue(family.key, family.description.isNotBlank())
        }
        assertEquals(26, libraryThemes.size)
        assertTrue(themeFamilies.none { it.label == "Aurora" })
        // Gallery and Prism take their colours from the covers, by day and by night.
        listOf("GALLERY", "PRISM").forEach { key ->
            val family = themeFamilies.first { it.key == key }
            assertTrue(key, family.day.adaptive?.light == true && family.night.adaptive?.light == false)
        }
    }

    @Test fun asThePhoneDayOrNightPicksTheLook() {
        assertEquals("PEARL_DAY", lookFor("PEARL", ThemeMode.SYSTEM, systemDark = false).id)
        assertEquals("PEARL_NIGHT", lookFor("PEARL", ThemeMode.SYSTEM, systemDark = true).id)
        assertEquals("PEARL_DAY", lookFor("PEARL", ThemeMode.DAY, systemDark = true).id)
        assertEquals("PEARL_NIGHT", lookFor("PEARL", ThemeMode.NIGHT, systemDark = false).id)
        assertEquals(listOf("As the phone", "Day", "Night"), ThemeMode.entries.map { it.label })
    }

    @Test fun everyOldThemeMovesToTheNearestFamily() {
        mapOf(
            "LIQUID_GLASS" to "LIQUID_GLASS", "MIDNIGHT" to "PEARL", "ONYX" to "PEARL", "ONYX_SLATE" to "PEARL", "ONYX_VIVID" to "PRISM",
            "GRAPHITE" to "GALLERY", "CALM_DARK" to "GALLERY", "DAYLIGHT" to "PEARL", "LIQUID_DAY" to "PEARL", "PEARL_MIST" to "PEARL",
            "CALM_LIGHT" to "PEARL", "AURORA_GLASS_LIGHT" to "PEARL", "EMBER" to "PRISM", "ADAPTIVE_VIVID" to "PRISM",
            "ADAPTIVE_MIDNIGHT" to "GALLERY", "CRYSTAL_GLASS_LIGHT" to "GALLERY", "CLEAR_GLASS" to "CLEAR_GLASS",
            "OCEAN_NIGHT" to "OCEAN", "SOMETHING_ELSE" to "LIQUID_GLASS", null to "LIQUID_GLASS",
        ).forEach { (saved, expected) -> assertEquals("$saved", expected, familyKeyFor(saved)) }
    }

    @Test fun textIsReadableInEveryLook() {
        libraryThemes.forEach { theme ->
            listOf(page(theme), panel(theme), solidBar(theme)).forEach { under ->
                assertTrue("${theme.id} ink", contrast(theme.ink, under) >= 4.5f)
                assertTrue("${theme.id} secondary ink", contrast(theme.inkSecondary.compositeOver(under), under) >= 4.5f)
            }
        }
    }

    @Test fun mainButtonsAreReadable() {
        val filled = libraryThemes.mapNotNull { theme -> theme.prominent?.let { theme.id to it } }
        assertEquals(listOf("CLEAR_GLASS_DAY", "CLEAR_GLASS_NIGHT"), filled.map { it.first })
        filled.forEach { (id, fill) -> assertTrue(id, contrast(onAccentFor(fill), fill) >= 4.5f) }
    }

    /** What the page is under the content: the wallpaper's first colour. */
    private fun page(theme: LibraryTheme): Color = theme.wallpaper.firstOrNull() ?: theme.background

    /** A card or panel as drawn over the page. */
    private fun panel(theme: LibraryTheme): Color = (theme.panelFill ?: theme.card).compositeOver(page(theme))

    /** A bar with the glass effect off. */
    private fun solidBar(theme: LibraryTheme): Color = theme.menu.compositeOver(page(theme))

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }
}
