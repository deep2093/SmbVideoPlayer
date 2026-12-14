package com.deepak.videolibrary.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Cinema Glass's bottom bar (owner, 2026-12-15): the chosen tab's film of glass follows the finger across the bar and
 * settles on the nearest tab when the finger lifts.
 */
class LiquidDockTest {
    // A bar with a 6 px inset and five tabs of 100 px.
    private val inset = 6f
    private val tab = 100f
    private val count = 5

    @Test fun theFilmsCentreIsUnderTheFinger() {
        assertEquals(0f, dockPositionAt(inset + 50f, inset, tab, count), 0.001f)
        assertEquals(3f, dockPositionAt(inset + 350f, inset, tab, count), 0.001f)
        // Half way between the second and third tabs.
        assertEquals(1.5f, dockPositionAt(inset + 200f, inset, tab, count), 0.001f)
    }

    @Test fun theFilmStaysOnTheBar() {
        assertEquals(0f, dockPositionAt(-40f, inset, tab, count), 0.001f)
        assertEquals(0f, dockPositionAt(inset + 10f, inset, tab, count), 0.001f)
        assertEquals(4f, dockPositionAt(inset + 495f, inset, tab, count), 0.001f)
        assertEquals(4f, dockPositionAt(9_000f, inset, tab, count), 0.001f)
    }

    @Test fun aBarThatIsNotLaidOutYetHasNoPosition() {
        assertEquals(0f, dockPositionAt(120f, inset, 0f, count), 0.001f)
        assertEquals(0f, dockPositionAt(120f, inset, tab, 1), 0.001f)
    }

    @Test fun liftingTheFingerSettlesOnTheNearestTab() {
        assertEquals(1, dockTabAt(1.49f, count))
        assertEquals(2, dockTabAt(1.51f, count))
        assertEquals(0, dockTabAt(-3f, count))
        assertEquals(4, dockTabAt(9f, count))
    }
}
