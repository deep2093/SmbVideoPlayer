package com.deepak.videolibrary

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.ui.EqualButtons
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The SkyWing Server page's buttons line up: equal widths, two to a row (owner, 2026-12-14: "no symmetry"). */
class EqualButtonsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun buttonsShareTheWidthEquallyTwoToARow() {
        var clicked = ""
        val labels = listOf("Clear cache", "Retry failed", "Rebuild thumbnails", "Recheck unconfirmed")
        rule.setContent {
            VideoLibraryTheme {
                EqualButtons(labels.map { it to { clicked = it } }, enabled = true, modifier = Modifier.width(320.dp))
            }
        }
        val bounds = labels.map { rule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
        // A button merges its text, so these are the buttons' own bounds: all one width, two on each row.
        val widths = bounds.map { it.width }
        assert(widths.all { kotlin.math.abs(it - widths.first()) < 1.5f }) { "equal widths: $widths" }
        val rows = bounds.map { it.center.y }.map { y -> bounds.count { kotlin.math.abs(it.center.y - y) < 4f } }
        assertEquals(listOf(2, 2, 2, 2), rows)
        rule.onNodeWithText("Rebuild thumbnails").performClick()
        rule.runOnIdle { assertEquals("Rebuild thumbnails", clicked) }
    }

    // A label that wraps doesn't make its button taller than its neighbour (review M1).
    @Test fun aWrappedLabelKeepsItsRowOneHeight() {
        rule.setContent {
            VideoLibraryTheme {
                EqualButtons(listOf("Scan" to {}, "Rebuild every thumbnail on the server now" to {}), enabled = true, modifier = Modifier.width(240.dp))
            }
        }
        val short = rule.onNodeWithText("Scan").fetchSemanticsNode().boundsInRoot.height
        val long = rule.onNodeWithText("Rebuild every thumbnail on the server now").fetchSemanticsNode().boundsInRoot.height
        assert(kotlin.math.abs(short - long) < 1.5f) { "one height per row: $short vs $long" }
    }
}
