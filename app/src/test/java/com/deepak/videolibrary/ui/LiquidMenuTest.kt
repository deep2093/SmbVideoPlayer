package com.deepak.videolibrary.ui

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cinema Glass's menus (owner, 2026-12-15): a menu grows out of its button, from a round drop to the full menu, and
 * sits where Material's menu would.
 */
class LiquidMenuTest {
    // A 44 px button, a menu 232 px wide, and at most 8 px of overshoot.
    private val button = 44f
    private val full = 232f
    private val give = 8f

    @Test fun itStartsAsTheButtonAndEndsAsTheMenu() {
        assertEquals(44f, liquidMenuExtent(0f, button, full, give), 0.001f)
        assertEquals(138f, liquidMenuExtent(0.5f, button, full, give), 0.001f)
        assertEquals(232f, liquidMenuExtent(1f, button, full, give), 0.001f)
    }

    @Test fun theOpeningSpringCarriesItALittlePastTheMenuButNotFar() {
        assertEquals(235.76f, liquidMenuExtent(1.02f, button, full, give), 0.01f)
        assertEquals(240f, liquidMenuExtent(1.5f, button, full, give), 0.001f)
    }

    @Test fun itIsNeverSmallerThanTheButtonNorStartsLargerThanASmallMenu() {
        assertEquals(44f, liquidMenuExtent(-0.3f, button, full, give), 0.001f)
        assertEquals(30f, liquidMenuExtent(0f, button, 30f, give), 0.001f)
        assertEquals(30f, liquidMenuExtent(1f, button, 30f, give), 0.001f)
    }

    @Test fun theCornerGoesFromAFullCircleToTheMenusCorner() {
        assertEquals(22f, liquidMenuCorner(0f, button, 24f), 0.001f)
        assertEquals(23f, liquidMenuCorner(0.5f, button, 24f), 0.001f)
        assertEquals(24f, liquidMenuCorner(1f, button, 24f), 0.001f)
        // Past either end it stays what it was there.
        assertEquals(22f, liquidMenuCorner(-1f, button, 24f), 0.001f)
        assertEquals(24f, liquidMenuCorner(1.3f, button, 24f), 0.001f)
    }

    @Test fun theDropFadesInAsItStartsToGrow() {
        assertEquals(0f, liquidMenuAlpha(0f), 0.001f)
        assertEquals(0.5f, liquidMenuAlpha(0.1f), 0.001f)
        assertEquals(1f, liquidMenuAlpha(0.2f), 0.001f)
        assertEquals(1f, liquidMenuAlpha(1.04f), 0.001f)
        assertEquals(0f, liquidMenuAlpha(-0.2f), 0.001f)
    }

    @Test fun theLinesComeInOneBehindTheOther() {
        assertEquals(0f, liquidMenuRowShow(0f, 0), 0.001f)
        assertEquals(0f, liquidMenuRowShow(0.25f, 0), 0.001f)
        assertEquals(0.5f, liquidMenuRowShow(0.45f, 0), 0.001f)
        assertEquals(0.325f, liquidMenuRowShow(0.45f, 1), 0.001f)
        assertTrue(liquidMenuRowShow(0.6f, 3) < liquidMenuRowShow(0.6f, 2))
    }

    @Test fun everyLineIsThereOnceTheMenuIsOpenHoweverLongItIs() {
        for (index in 0..40) assertEquals("line $index", 1f, liquidMenuRowShow(1f, index), 0f)
        // And none is left showing once it has folded away, even if the spring dips under zero.
        for (index in 0..40) assertEquals("line $index", 0f, liquidMenuRowShow(-0.02f, index), 0f)
    }

    // A 1080 x 2400 window, a 600 x 700 menu, 48 px of clear room around it and Material's 144 px margin.
    private val window = IntSize(1080, 2400)
    private val menu = IntSize(600, 700)
    private val ring = 48
    private val margin = 144

    private fun place(anchor: IntRect, rightToLeft: Boolean = false) = liquidMenuSpot(anchor, window, menu, ring, margin, rightToLeft)

    /** Where the menu itself ends up in the window. */
    private fun menuAt(spot: LiquidMenuSpot) = spot.box + IntOffset(ring, ring) + spot.shift

    @Test fun aMenuOpensUnderItsAnchorFromItsStart() {
        val spot = place(IntRect(200, 400, 700, 900))
        assertEquals(IntOffset(200, 900), menuAt(spot))
        assertEquals(IntOffset.Zero, spot.shift)
        assertFalse(spot.fromRight)
        assertFalse(spot.fromBottom)
    }

    @Test fun aToolbarsMoreButtonOpensItFromTheTopEnd() {
        val spot = place(IntRect(936, 120, 1068, 252))
        // No room to its right, so its end lines up with the button's end.
        assertEquals(IntOffset(468, 252), menuAt(spot))
        assertTrue(spot.fromRight)
        assertFalse(spot.fromBottom)
    }

    @Test fun nearTheBottomItOpensUpwardsFromItsBottomEdge() {
        val spot = place(IntRect(200, 1900, 700, 2300))
        assertEquals(IntOffset(200, 1200), menuAt(spot))
        assertTrue(spot.fromBottom)
    }

    @Test fun inARightToLeftLanguageItOpensFromTheOtherSide() {
        val fromItsStart = place(IntRect(544, 400, 1044, 900), rightToLeft = true)
        assertEquals(IntOffset(444, 900), menuAt(fromItsStart))
        assertTrue(fromItsStart.fromRight)
        // No room towards the left: its left edge lines up with the anchor's.
        val fromItsEnd = place(IntRect(36, 400, 236, 900), rightToLeft = true)
        assertEquals(IntOffset(36, 900), menuAt(fromItsEnd))
        assertFalse(fromItsEnd.fromRight)
    }

    @Test fun withNoRoomBesideTheAnchorItGoesAgainstTheNearerSideOfTheWindow() {
        val wide = IntSize(900, 700)
        val spot = liquidMenuSpot(IntRect(700, 300, 800, 400), window, wide, ring, margin, rightToLeft = false)
        assertEquals(1080 - 900, (spot.box + IntOffset(ring, ring) + spot.shift).x)
        assertTrue(spot.fromRight)
    }

    @Test fun withNoRoomAboveOrBelowItKeepsTheMarginAtTheNearerEnd() {
        // The anchor fills most of the window and its middle is in the lower half.
        val spot = place(IntRect(0, 200, 1080, 2300))
        assertEquals(IntOffset(0, 2400 - 144 - 700), menuAt(spot))
        assertTrue(spot.fromBottom)
    }

    @Test fun thePopupStaysInTheWindowAndTheMenuMovesInsideItsRing() {
        // 36 px from the window's edge: less than the ring. The popup stops at the edge, the menu is still at 36.
        val spot = place(IntRect(36, 400, 536, 900))
        assertEquals(IntOffset(0, 852), spot.box)
        assertEquals(IntOffset(-12, 0), spot.shift)
        assertEquals(IntOffset(36, 900), menuAt(spot))
    }
}
