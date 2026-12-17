package com.deepak.videolibrary.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioThemeTest {
    private val additions = themeFamilies.filter { it.day.studio != null }

    @Test fun savedKeysAndBothLookIdsReturnToTheRightFamily() {
        assertEquals(StudioStyle.entries.map { it.name }, additions.map { it.key })
        for (family in additions) {
            val style = StudioStyle.valueOf(family.key)
            assertEquals(style, family.day.studio)
            assertEquals(style, family.night.studio)
            for (saved in listOf(family.key, family.day.id, family.night.id)) {
                val key = familyKeyFor(saved)
                assertEquals(family.key, key)
                assertSame(family.day, lookFor(key, ThemeMode.SYSTEM, systemDark = false))
                assertSame(family.night, lookFor(key, ThemeMode.SYSTEM, systemDark = true))
                assertSame(family.day, lookFor(key, ThemeMode.DAY, systemDark = true))
                assertSame(family.night, lookFor(key, ThemeMode.NIGHT, systemDark = false))
            }
        }
        assertNull(lookFor("PRISM", ThemeMode.DAY, systemDark = false).studio)
        assertEquals("PRISM", familyKeyFor("ONYX_VIVID"))
    }

    private fun checkContrast(id: String, foreground: Color, fill: Color) {
        val a = foreground.luminance()
        val b = fill.luminance()
        val ratio = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
        assertTrue("$id contrast $ratio is below 4.5 for $foreground on $fill", ratio >= 4.5f)
    }

    @Test fun checkTextOnOpaqueSurfacesAndPlaybackControls() {
        for (look in libraryThemes.filter { it.studio != null }) {
            for (fill in listOf(look.surface, look.background, look.menu, look.card)) {
                checkContrast(look.id, look.ink, fill)
                checkContrast(look.id, look.inkSecondary, fill)
                checkContrast(look.id, look.accent, fill)
            }
            checkContrast(look.id, look.playbackAccent, look.playbackPanel)
            checkContrast(look.id, studioInk(look.accent), look.accent)
            for (index in -5..5) {
                val fill = look.studioColor(index)
                checkContrast(look.id, studioInk(fill), fill)
            }
        }
    }

    @Test fun solidClearAndTintedKeepTheDesignAndItsSavedId() {
        for (look in libraryThemes.filter { it.studio != null }) {
            assertEquals(look.studio == StudioStyle.LAGOON_GLASS, look.droplet)
            for (variant in listOf(
                glassLook(look, glassOn = true, tinted = false, clear = true),
                glassLook(look, glassOn = true, tinted = true),
                glassLook(look, glassOn = false, tinted = true),
            )) {
                assertEquals(look.studio, variant.studio)
                assertEquals(look.id, variant.id)
                if (variant.reduceTransparency) {
                    assertNull(variant.panelFill)
                    assertEquals(look.menu, variant.glassTint)
                    assertEquals(1f, variant.glassTint.alpha, 0f)
                }
            }
        }
    }
}
