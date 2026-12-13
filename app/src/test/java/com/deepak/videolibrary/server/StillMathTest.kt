package com.deepak.videolibrary.server

import com.skywing.api.SpriteIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where a moment's still is in the server's sheets (Phase 3B, D-108). */
class StillMathTest {
    private val index = SpriteIndex(intervalMs = 10_000, count = 150, width = 160, height = 90, columns = 10, rows = 10, sheets = 2)

    @Test fun firstStill() {
        assertEquals(StillSpot(0, 0, 0, 160, 90), stillSpot(index, 0))
        assertEquals(StillSpot(0, 160, 0, 160, 90), stillSpot(index, 10_000))
        assertEquals(StillSpot(0, 0, 90, 160, 90), stillSpot(index, 100_000))
    }

    @Test fun lastStillClamps() {
        assertEquals(StillSpot(1, 9 * 160, 4 * 90, 160, 90), stillSpot(index, 99_000_000))
    }

    @Test fun secondSheetStarts() {
        assertEquals(StillSpot(1, 0, 0, 160, 90), stillSpot(index, 1_000_000))
    }

    @Test fun emptyIndexGivesNull() {
        assertNull(stillSpot(index.copy(count = 0), 5_000))
        assertNull(stillSpot(index.copy(intervalMs = 0), 5_000))
    }
}
