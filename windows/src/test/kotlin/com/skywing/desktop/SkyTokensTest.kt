package com.skywing.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.skywing.desktop.ui.theme.SkyPalettes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The design tokens (plan 6.2, Tokens board) and the six themes of the next build's Part 3 (boards 1 and 2). */
class SkyTokensTest {
    @Test fun theThemesAreTheSixOfBoardOne() {
        assertEquals(listOf("GRAPHITE", "DUSK", "EMBER", "INK", "PAPER", "MIST"), skyThemes.map { it.id })
        assertEquals(listOf("Graphite", "Dusk", "Ember", "Ink", "Paper", "Mist"), skyThemes.map { it.label })
        assertEquals(listOf("PAPER", "MIST"), skyThemes.filter { it.light }.map { it.id })
        skyThemes.forEach { assertTrue(it.mood.isNotBlank(), it.id) }
    }

    @Test fun graphiteHasTheColoursOfItsLadders() {
        val graphite = SkyPalettes.Graphite
        assertEquals(Color(0xFF0E1114), graphite.base)
        assertEquals(Color(0xFF13161A), graphite.layer1)
        assertEquals(Color(0xFF191C21), graphite.layer2)
        assertEquals(Color(0xFF212529), graphite.layer3)
        assertEquals(Color(0xFF292D32), graphite.control)
        assertEquals(Color(0x14FFFFFF), graphite.stroke)
        assertEquals(Color(0xFFEFF0F2), graphite.text)
        assertEquals(Color(0xFFB2B6BC), graphite.textSecondary)
        assertEquals(Color(0xFF6E7277), graphite.textDisabled)
        assertEquals(Color(0xFF6EADFE), graphite.accent)
        assertEquals(Color(0xFF0D1014), graphite.onAccent)
        assertEquals(Color(0xFF65C98C), graphite.success)
        assertEquals(Color(0xFFF4B352), graphite.warning)
        assertEquals(Color(0xFFF7726B), graphite.danger)
        assertEquals(Color(0x8C000000), graphite.scrim)
    }

    @Test fun paperHasTheColoursOfItsLadders() {
        val paper = SkyPalettes.Paper
        assertEquals(Color(0xFFF3F2F1), paper.base)
        assertEquals(Color(0xFFFFFFFF), paper.layer3)
        assertEquals(Color(0x14000000), paper.stroke)
        assertEquals(Color(0xFF201E1A), paper.text)
        assertEquals(Color(0xFF2466C3), paper.accent)
        assertEquals(Color.White, paper.onAccent)
        assertEquals(Color(0xFFC32A28), paper.danger)
        assertTrue(paper.light)
    }

    @Test fun selectionIsTheAccentAt16PercentAndTheFocusRingIsTheAccent() {
        for (theme in skyThemes) {
            val c = theme.colors
            assertEquals(c.accent.copy(alpha = 0.16f), c.accentSubtle, theme.id)
            assertEquals(c.accent, c.focus, theme.id)
        }
    }

    @Test fun inkIsPureBlackWithANearBlackRail() {
        val ink = skyThemes.first { it.id == "INK" }.colors
        assertEquals(Color.Black, ink.base)
        assertEquals(Color(0xFF07080A), ink.layer1)
    }

    @Test fun textReadsOnEveryLayerOfEveryTheme() {
        for (theme in skyThemes) {
            val c = theme.colors
            for (layer in listOf(c.base, c.layer1, c.layer2, c.layer3)) {
                assertTrue(contrast(c.text, layer) >= 7.0, "${theme.id}: text on a layer reads ${contrast(c.text, layer)}:1")
                assertTrue(contrast(c.textSecondary, layer) >= 4.5, "${theme.id}: secondary text on a layer reads ${contrast(c.textSecondary, layer)}:1")
            }
            assertTrue(contrast(c.onAccent, c.accent) >= 4.5, "${theme.id}: text on the accent reads ${contrast(c.onAccent, c.accent)}:1")
            assertTrue(contrast(c.accent, c.accentSubtle.compositeOver(c.layer1)) >= 3.0, "${theme.id}: the accent on a selected row")
        }
    }

    @Test fun savedThemesOfEveryEarlierBuildMoveToTheNearestNewOne() {
        val moves = mapOf(
            // M3 and Part 2 themes.
            "DARK" to "GRAPHITE", "ADAPTIVE" to "GRAPHITE", "MIDNIGHT" to "DUSK", "OLED" to "INK", "LIGHT" to "PAPER",
            // Builds before M3.
            "LIQUID" to "GRAPHITE", "SKYWING_CRYSTAL_DARK" to "GRAPHITE",
            "SKYWING_AURORA_LIGHT" to "PAPER", "LIQUID_GLASS" to "PAPER",
            "AMOLED" to "INK", "SLATE" to "DUSK",
            "ADAPTIVE_GLOW" to "GRAPHITE", "ADAPTIVE_MIDNIGHT" to "GRAPHITE", "ADAPTIVE_VIVID" to "GRAPHITE",
        )
        moves.forEach { (old, new) -> assertEquals(new, SkyThemeStore.themeFor(old).id, old) }
        skyThemes.forEach { assertEquals(it.id, SkyThemeStore.themeFor(it.id).id) }
        assertEquals("GRAPHITE", SkyThemeStore.themeFor("SOMETHING_ELSE").id)
        assertEquals("GRAPHITE", SkyThemeStore.themeFor(null).id)
    }

    @Test fun theOldNamesFollowTheNewTokens() {
        val graphite = skyThemes.first()
        assertEquals(graphite.colors.base, graphite.background)
        assertEquals(graphite.colors.layer1, graphite.surface)
        assertEquals(graphite.colors.layer2, graphite.card)
        assertEquals(graphite.colors.layer3, graphite.menu)
        assertEquals(graphite.colors.text, graphite.ink)
        assertEquals(graphite.colors.textSecondary, graphite.muted)
        assertEquals(graphite.colors.onAccent, graphite.onAccent)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.compositeOver(b).luminance() + 0.05
        val lb = b.luminance() + 0.05
        return maxOf(la, lb).toDouble() / minOf(la, lb)
    }
}
