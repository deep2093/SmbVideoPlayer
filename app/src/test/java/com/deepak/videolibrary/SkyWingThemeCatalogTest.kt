package com.deepak.videolibrary

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.deepak.videolibrary.ui.DEFAULT_THEME
import com.deepak.videolibrary.ui.LibraryTheme
import com.deepak.videolibrary.ui.libraryThemes
import com.deepak.videolibrary.ui.onAccentFor
import com.deepak.videolibrary.ui.themeIdFor
import org.junit.Assert.*
import org.junit.Test

/** The five themes of the design phase (owner, 2026-12-14): Liquid Glass first and by default. */
class SkyWingThemeCatalogTest {
    @Test fun fiveThemesWithStableIds() {
        assertEquals(listOf("LIQUID_GLASS", "MIDNIGHT", "GRAPHITE", "DAYLIGHT", "EMBER"), libraryThemes.map { it.id })
        assertEquals(listOf("Liquid Glass", "Midnight", "Graphite", "Daylight", "Ember"), libraryThemes.map { it.label })
        assertEquals("LIQUID_GLASS", DEFAULT_THEME)
        assertEquals(listOf("DAYLIGHT"), libraryThemes.filter { it.light }.map { it.id })
        val glass = libraryThemes.first { it.id == "LIQUID_GLASS" }
        assertTrue(glass.glass && glass.adaptive != null && glass.accentFill != null && glass.panelFill != null)
        assertTrue(libraryThemes.all { it.description.isNotBlank() })
    }

    @Test fun everyOldThemeMovesToTheNearestNewOne() {
        mapOf(
            "AURORA_GLASS_LIGHT" to "DAYLIGHT", "LIQUID_DAY" to "DAYLIGHT", "PEARL_MIST" to "DAYLIGHT", "CALM_LIGHT" to "DAYLIGHT",
            "CRYSTAL_GLASS_LIGHT" to "LIQUID_GLASS", "ADAPTIVE_MIDNIGHT" to "LIQUID_GLASS", "ADAPTIVE_VIVID" to "LIQUID_GLASS",
            "ONYX_VIVID" to "LIQUID_GLASS", "CALM_DARK" to "GRAPHITE", "ONYX" to "MIDNIGHT", "ONYX_SLATE" to "MIDNIGHT",
            "EMBER" to "EMBER", "SOMETHING_ELSE" to "LIQUID_GLASS", null to "LIQUID_GLASS",
        ).forEach { (saved, expected) -> assertEquals("$saved", expected, themeIdFor(saved)) }
    }

    @Test fun textIsReadableInEveryTheme() {
        libraryThemes.forEach { theme ->
            listOf(theme.background, page(theme), panel(theme)).forEach { under ->
                assertTrue("${theme.id} ink", contrast(theme.ink, under) >= 4.5f)
                assertTrue("${theme.id} secondary ink", contrast(theme.inkSecondary.compositeOver(under), under) >= 4.5f)
            }
        }
    }

    @Test fun buttonsInTheAccentColourAreReadable() {
        libraryThemes.filter { it.accentFill == null }.forEach { theme ->
            assertTrue(theme.id, contrast(onAccentFor(theme.accent), theme.accent) >= 4.5f)
        }
    }

    /** What the page is under the content: the wallpaper's first colour for glass themes. */
    private fun page(theme: LibraryTheme): Color = theme.wallpaper.firstOrNull() ?: theme.background

    /** A card or panel as drawn over the page. */
    private fun panel(theme: LibraryTheme): Color = (theme.panelFill ?: theme.card).compositeOver(page(theme))

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }
}
