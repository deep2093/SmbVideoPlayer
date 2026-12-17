package com.deepak.videolibrary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.ui.CompactMenu
import com.deepak.videolibrary.ui.GlassSettings
import com.deepak.videolibrary.ui.LocalGlassSettings
import com.deepak.videolibrary.ui.LocalLibraryTheme
import com.deepak.videolibrary.ui.MenuAction
import com.deepak.videolibrary.ui.SkyDropdownMenu
import com.deepak.videolibrary.ui.themeFamilies
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Cinema Glass's menus (owner, 2026-12-15): the menu grows out of its button and folds back into it. It still shows
 * the same lines, runs a chosen line once and closes; and the other themes keep the menu they had. The toolbar, Add
 * and tab menus do the same, and a screen reader is told that a menu opened.
 */
class LiquidMenuTest {
    @get:Rule val rule = createComposeRule()

    private val labels = listOf("Play", "Download", "Details")
    private var expanded by mutableStateOf(false)
    private val chosen = mutableListOf<String>()
    private var dismissed = 0

    /** The long-press menu, unless a test brings its own. */
    private val compactMenu: @Composable () -> Unit = {
        CompactMenu(
            expanded,
            onDismiss = { dismissed++; expanded = false },
            actions = labels.map { label -> MenuAction(label) { chosen += label } },
        )
    }

    /** A menu opened from a small button in the top-end corner, as a toolbar's "more" button opens one. */
    private fun show(family: String, open: Boolean, glassOn: Boolean = true, menu: @Composable () -> Unit = compactMenu) {
        val look = themeFamilies.first { it.key == family }.night
        assertEquals("only Cinema Glass is liquid", family == "CINEMA_GLASS", look.liquid)
        expanded = open
        rule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(
                    LocalLibraryTheme provides look,
                    LocalGlassSettings provides GlassSettings(glassOn = glassOn),
                ) {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        Box(Modifier.align(Alignment.TopEnd).padding(top = 64.dp).size(48.dp)) {
                            menu()
                        }
                    }
                }
            }
        }
    }

    private fun showsEveryLineAndChoosingOneRunsItOnceAndCloses() {
        labels.forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        rule.onNodeWithText("Download").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Download"), chosen)
        assertEquals(1, dismissed)
        // Folded away (or faded, in the other themes) and gone.
        labels.forEach { rule.onNodeWithText(it).assertDoesNotExist() }
    }

    private fun showsNothing() {
        rule.waitForIdle()
        labels.forEach { rule.onNodeWithText(it).assertDoesNotExist() }
        assertEquals(emptyList<String>(), chosen)
        assertEquals(0, dismissed)
    }

    @Test fun inCinemaGlassAnOpenMenuShowsItsLinesAndChoosingOneRunsItOnce() {
        show("CINEMA_GLASS", open = true)
        showsEveryLineAndChoosingOneRunsItOnceAndCloses()
    }

    /** "Glass effect" off: a solid panel, the same motion, the same menu. */
    @Test fun inCinemaGlassWithTheGlassEffectOffTheMenuWorksTheSame() {
        show("CINEMA_GLASS", open = true, glassOn = false)
        showsEveryLineAndChoosingOneRunsItOnceAndCloses()
    }

    @Test fun inCinemaGlassAClosedMenuShowsNothing() {
        show("CINEMA_GLASS", open = false)
        showsNothing()
    }

    @Test fun inCinemaGlassAMenuOpenedLaterShowsItsLines() {
        show("CINEMA_GLASS", open = false)
        showsNothing()
        expanded = true
        showsEveryLineAndChoosingOneRunsItOnceAndCloses()
    }

    @Test fun theOtherThemesKeepTheMenuTheyHad() {
        show("OCEAN", open = true)
        showsEveryLineAndChoosingOneRunsItOnceAndCloses()
    }

    @Test fun inTheOtherThemesAClosedMenuShowsNothing() {
        show("OCEAN", open = false)
        showsNothing()
    }

    /** What a screen reader is told when the Cinema Glass menu opens. Material's own menu carries no such name. */
    private val announcedAsMenu = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Menu")

    @Test fun inCinemaGlassAScreenReaderIsToldAMenuOpened() {
        show("CINEMA_GLASS", open = true)
        rule.onNode(announcedAsMenu).assertExists()
        rule.onNodeWithText("Download").performClick()
        rule.waitForIdle()
        rule.onNode(announcedAsMenu).assertDoesNotExist()
    }

    /** A toolbar's menu: a heading, then lines that close the menu and then act; the last one is switched off. */
    private fun showStandardMenu(family: String) = show(family, open = true) {
        SkyDropdownMenu(expanded, onDismissRequest = { dismissed++; expanded = false }) {
            Text("Sort by")
            labels.forEach { label ->
                DropdownMenuItem(text = { Text(label) }, enabled = label != "Details", onClick = { expanded = false; chosen += label })
            }
        }
    }

    private fun standardMenuShowsItsLinesAndChoosingOneRunsItOnceAndCloses() {
        (labels + "Sort by").forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        // A line that is switched off does nothing.
        rule.onNodeWithText("Details").assertIsNotEnabled().performClick()
        rule.waitForIdle()
        assertEquals(emptyList<String>(), chosen)
        rule.onNodeWithText("Download").assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertEquals(listOf("Download"), chosen)
        // The line closed the menu itself: nothing was dismissed from outside.
        assertEquals(0, dismissed)
        (labels + "Sort by").forEach { rule.onNodeWithText(it).assertDoesNotExist() }
    }

    @Test fun inCinemaGlassAStandardMenuGrowsOutOfItsButtonToo() {
        showStandardMenu("CINEMA_GLASS")
        rule.onNode(announcedAsMenu).assertExists()
        standardMenuShowsItsLinesAndChoosingOneRunsItOnceAndCloses()
    }

    @Test fun inTheOtherThemesAStandardMenuIsStillMaterials() {
        showStandardMenu("OCEAN")
        rule.onNode(announcedAsMenu).assertDoesNotExist()
        standardMenuShowsItsLinesAndChoosingOneRunsItOnceAndCloses()
    }

    @Test fun inCinemaGlassAStandardMenuClosedFromOutsideFoldsAwayAndIsGone() {
        showStandardMenu("CINEMA_GLASS")
        rule.onNodeWithText("Play").assertIsDisplayed()
        expanded = false
        rule.waitForIdle()
        (labels + "Sort by").forEach { rule.onNodeWithText(it).assertDoesNotExist() }
        rule.onNode(announcedAsMenu).assertDoesNotExist()
    }
}
