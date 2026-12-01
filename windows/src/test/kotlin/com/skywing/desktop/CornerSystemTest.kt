package com.skywing.desktop

import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.theme.SkyRadius
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Small batch polish (owner, 2026-12-01: "match the radius everywhere. currently every section using there own radius
 * shade it should be one radius shape everywhere"; "all of these selected section highlighted borders radius should
 * match main box radius"). Three sizes, and a corner inside a box follows the box's.
 */
class CornerSystemTest {
    @Test fun threeSizesOnly() {
        assertEquals(listOf(8.dp, 12.dp, 16.dp), listOf(SkyRadius.control, SkyRadius.card, SkyRadius.panel))
    }

    @Test fun innerCornerIsOuterMinusTheGap() {
        assertEquals(8.dp, SkyRadius.inner(SkyRadius.card, 4.dp))
        assertEquals(8.dp, SkyRadius.inner(SkyRadius.panel, 8.dp))
        assertEquals(12.dp, SkyRadius.inner(SkyRadius.panel, 4.dp))
        assertEquals(4.dp, SkyRadius.inner(SkyRadius.card, 10.dp), "never under 4 dp")
    }

    // The owner's three pictures: the Settings selected row, the Virtual/Custom switch and the selection bar.
    @Test fun theOwnersThreeBoxesFollowTheRule() {
        val settings = File("src/main/kotlin/com/skywing/desktop/SettingsScreen.kt").readText()
            .substringAfter("private fun SettingsListRow(").substringBefore("\n}\n")
        assertTrue("RoundedCornerShape(SkyRadius.panel)" in settings && "SkyRadius.inner(SkyRadius.panel, 8.dp)" in settings,
            "the selected row has the page boxes' corner and its tile follows it")
        val tabs = File("src/main/kotlin/com/skywing/desktop/FoldersScreen.kt").readText()
        assertTrue("skyPanel(RoundedCornerShape(SkyRadius.card)).padding(4.dp)" in tabs, "the tab switch is a card with a 4 dp gap")
        val chip = File("src/main/kotlin/com/skywing/desktop/SkyUi.kt").readText().substringAfter("internal fun SkyChip(").substringBefore("\n}\n")
        assertTrue("SkyRadius.inner(SkyRadius.card, 4.dp)" in chip, "its chips follow the card's corner")
        val bars = File("src/main/kotlin/com/skywing/desktop/VideoViews.kt").readText()
        assertTrue("RoundedCornerShape(50)" !in bars && "skyPanel(RoundedCornerShape(SkyRadius.card))" in bars, "the selection bars are cards")
    }

    // Every file: read from the source, so no box picks its own corner again.
    @Test fun noHandPickedCorners() {
        val rules = listOf(
            Regex("""RoundedCornerShape\(\s*[0-9.]+\.dp"""),
            Regex("""RoundedCornerShape\(\s*\d+\s*\)"""),
            Regex("""RoundedCornerShape\(\s*percent"""),
            Regex("""RoundedCornerShape\((topStart|topEnd|bottomStart|bottomEnd)\s*=\s*[0-9.]+\.dp"""),
            Regex("""CornerRadius\(\s*[0-9.]+\.dp"""),
            Regex("""MenuDefaults\.shape"""),
        )
        val left = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" && it.name != "Tokens.kt" }.flatMap { file ->
            file.readLines().mapIndexedNotNull { i, line ->
                if (rules.any { it.containsMatchIn(line) }) "${file.name}:${i + 1}: ${line.trim().take(140)}" else null
            }
        }.toList()
        assertTrue(left.isEmpty(), "Hand-picked corners (use SkyRadius, SkyRadius.inner, LineShape or CircleShape):\n" + left.joinToString("\n"))
    }
}
