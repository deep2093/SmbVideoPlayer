package com.deepak.videolibrary.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The column choices say how the device is held, and which one is in use now (owner, 2026-12-14). */
class GridColumnsLabelTest {
    @Test fun choicesNameHowTheDeviceIsHeldAndMarkTheOneInUse() {
        assertEquals("Columns when held upright (now)", gridColumnsLabel(sideways = false, now = true))
        assertEquals("Columns when turned sideways", gridColumnsLabel(sideways = true, now = false))
        assertEquals("Columns when turned sideways (now)", gridColumnsLabel(sideways = true, now = true))
    }
}
