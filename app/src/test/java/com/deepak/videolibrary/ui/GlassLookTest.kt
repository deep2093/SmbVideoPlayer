package com.deepak.videolibrary.ui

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
}
