package com.skywing.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The readability test of the next build's Part 3 (board 2): for every theme, the ten pairs of colours the app draws
 * most must reach WCAG 2.2 AA. Text needs 4.5 : 1, the focus ring 3 : 1. A new or changed theme that falls below the
 * line fails here, so it can't ship.
 */
class ThemeContrastTest {
    @Test fun everyThemeReadsAtTheWcagMinimum() {
        val failures = skyThemes.flatMap { theme ->
            val c = theme.colors
            val selected = c.accentSubtle.compositeOver(c.layer2)
            listOf(
                Triple("text on the window", c.text to c.base, 4.5),
                Triple("text on a card", c.text to c.layer2, 4.5),
                Triple("grey text on a card", c.textSecondary to c.layer2, 4.5),
                Triple("grey text in a menu", c.textSecondary to c.layer3, 4.5),
                Triple("text on a selected row", c.text to selected, 4.5),
                Triple("accent text on a card", c.accent to c.layer2, 4.5),
                Triple("text on an accent button", c.onAccent to c.accent, 4.5),
                Triple("Delete (red) in a menu", c.danger to c.layer3, 4.5),
                Triple("focus ring on the window", c.focus to c.base, 3.0),
                Triple("focus ring on a card", c.focus to c.layer2, 3.0),
            ).mapNotNull { (what, pair, need) ->
                val ratio = contrast(pair.first, pair.second)
                if (ratio >= need) null else "${theme.label}: $what reads ${"%.2f".format(ratio)} : 1, needs $need"
            }
        }
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    @Test fun theTestCatchesAPairBelowTheLine() {
        // Grey 0x777777 on white is 4.48 : 1, just under the line.
        assertTrue(contrast(Color(0xFF777777), Color.White) < 4.5)
        assertTrue(contrast(Color(0xFF767676), Color.White) >= 4.5)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.compositeOver(b).luminance() + 0.05
        val lb = b.luminance() + 0.05
        return maxOf(la, lb).toDouble() / minOf(la, lb)
    }
}
