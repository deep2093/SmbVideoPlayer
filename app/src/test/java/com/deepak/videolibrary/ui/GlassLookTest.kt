package com.deepak.videolibrary.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Glass in every theme (owner, 2026-12-15): Glass effect off gives solid bars; Clear is a thinner film than Tinted. */
class GlassLookTest {
    private val look = themeFamilies.first { it.key == "OCEAN" }.night

    @Test fun tintedIsTheThemeItself() {
        assertSame(look, glassLook(look, glassOn = true, clear = false))
    }

    @Test fun clearThinsTheFilmsOverBarsAndPanels() {
        val clear = glassLook(look, glassOn = true, clear = true)
        assertEquals(look.glassTint.alpha * CLEAR_FILM, clear.glassTint.alpha, 0.001f)
        assertEquals(look.panelFill!!.alpha * CLEAR_FILM, clear.panelFill!!.alpha, 0.001f)
        assertTrue(clear.glassTint.alpha < look.glassTint.alpha)
    }

    @Test fun glassOffGivesSolidBarsAndPanels() {
        val solid = glassLook(look, glassOn = false, clear = true)
        assertEquals(look.menu, solid.glassTint)
        assertEquals(look.menu, solid.card)
        assertNull(solid.panelFill)
        assertTrue(solid.reduceTransparency)
    }
}
