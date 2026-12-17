package com.deepak.videolibrary.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource

/**
 * The shrinking bottom bar (owner, 2026-12-15, from Pixallery's Clear Glass, now in every theme): scrolling a page down
 * by [threshold] pixels shrinks the bar to a pill of the page you're on; scrolling back up as far, a tap on the pill or
 * another page brings the whole bar back. Only real scrolling counts (what a list moved), not a drag on a short page.
 */
@Stable
internal class BarShrink(private val threshold: Float) {
    var shrunk by mutableStateOf(false)
        private set

    /** "Shrink the bottom bar while scrolling" in Settings; off keeps it whole. */
    var enabled: Boolean = true
        set(value) {
            field = value
            if (!value) expand()
        }

    /** How far the page has moved in one direction since the last change (down is negative). */
    private var travel = 0f

    fun onScroll(dy: Float) {
        if (!enabled || dy == 0f) return
        travel = if (travel == 0f || (dy < 0f) == (travel < 0f)) travel + dy else dy
        if (!shrunk && travel <= -threshold) {
            shrunk = true
            travel = 0f
        } else if (shrunk && travel >= threshold) {
            shrunk = false
            travel = 0f
        }
    }

    fun expand() {
        shrunk = false
        travel = 0f
    }

    /** Watches the pages' scrolling: what the lists below actually moved. */
    val connection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            onScroll(consumed.y)
            return Offset.Zero
        }
    }
}
