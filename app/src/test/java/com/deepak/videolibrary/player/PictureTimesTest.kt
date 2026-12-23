package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The longest time between two pictures, for the app's log of a change of size (Phase 5D). */
class PictureTimesTest {
    private val pictures = PictureTimes()
    private fun shown(vararg ms: Long) = ms.forEach { pictures.shown(it * 1_000_000) }
    private fun gap(sinceMs: Long) = pictures.longestGapMs(sinceMs * 1_000_000)

    @Test fun theLongestGapIsFound() {
        shown(0, 40, 80, 300, 340)
        assertEquals(220L, gap(0))
        assertEquals("only what came since then", 40L, gap(100))
        assertNull("one picture has no gap", gap(340))
    }

    @Test fun onlyTheLastPicturesAreKept() {
        shown(0, 5_000)
        repeat(2_000) { shown(5_000L + it * 16) }
        assertEquals(16L, gap(0))
    }
}
