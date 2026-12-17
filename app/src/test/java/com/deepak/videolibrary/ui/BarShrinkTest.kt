package com.deepak.videolibrary.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shrinking bottom bar (owner, 2026-12-15, from Pixallery): scroll down to shrink it, up or a tap to bring it back. */
class BarShrinkTest {
    @Test fun scrollingDownAWayShrinksItAndUpBringsItBack() {
        val bar = BarShrink(threshold = 24f)
        bar.onScroll(-10f); bar.onScroll(-10f)
        assertFalse("a little scroll leaves it", bar.shrunk)
        bar.onScroll(-10f)
        assertTrue(bar.shrunk)
        bar.onScroll(15f)
        assertTrue("a small move back up leaves it shrunk", bar.shrunk)
        bar.onScroll(15f)
        assertFalse(bar.shrunk)
    }

    @Test fun aTapOrAnotherPageBringsItBack() {
        val bar = BarShrink(threshold = 24f)
        bar.onScroll(-100f)
        bar.expand()
        assertFalse(bar.shrunk)
        bar.onScroll(-10f)
        assertFalse("counting starts again after a tap", bar.shrunk)
    }

    @Test fun switchedOffItNeverShrinks() {
        val bar = BarShrink(threshold = 24f)
        bar.enabled = false
        bar.onScroll(-500f)
        assertFalse(bar.shrunk)
    }
}
