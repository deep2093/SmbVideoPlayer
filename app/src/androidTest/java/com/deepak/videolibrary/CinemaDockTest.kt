package com.deepak.videolibrary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import com.deepak.videolibrary.ui.FloatingLibraryNavigation
import com.deepak.videolibrary.ui.GlassSettings
import com.deepak.videolibrary.ui.LocalGlassSettings
import com.deepak.videolibrary.ui.LocalLibraryTheme
import com.deepak.videolibrary.ui.themeFamilies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Cinema Glass's bottom bar (owner, 2026-12-15): the chosen tab's film follows a finger dragged across the bar and
 * the tab under it is chosen on release. Taps work as before, and the other themes keep the bar they had.
 */
class CinemaDockTest {
    @get:Rule val rule = createComposeRule()

    private val labels = listOf("Phone", "Folders", "Videos", "Files", "Settings")
    private val icons = List(labels.size) { Icons.Filled.Settings }
    private val selected = mutableIntStateOf(0)
    private val picked = mutableListOf<Int>()

    private fun show(family: String, glassOn: Boolean = true, rightToLeft: Boolean = false) {
        val look = themeFamilies.first { it.key == family }.night
        rule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(
                    LocalLibraryTheme provides look,
                    LocalGlassSettings provides GlassSettings(glassOn = glassOn),
                    LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        FloatingLibraryNavigation(
                            selected.intValue, labels, icons, Modifier.align(Alignment.BottomCenter),
                            onSelect = { picked += it; selected.intValue = it },
                        )
                    }
                }
            }
        }
    }

    private fun centreOf(label: String): Offset = rule.onNodeWithText(label).fetchSemanticsNode().boundsInRoot.center

    private fun drag(from: String, to: String) {
        val start = centreOf(from)
        val end = centreOf(to)
        rule.onRoot().performTouchInput {
            down(start)
            for (step in 1..8) moveTo(lerp(start, end, step / 8f))
            up()
        }
        rule.waitForIdle()
    }

    @Test fun draggingAcrossTheBarChoosesTheTabUnderTheFinger() {
        show("CINEMA_GLASS")
        drag("Phone", "Files")
        assertEquals(listOf(3), picked)
        rule.onNodeWithText("Files").assertIsSelected()
        rule.onNodeWithText("Phone").assertIsNotSelected()
    }

    /** How bright the bar is inside [label]'s tab, clear of its icon and name: brighter where the film lies. */
    private fun brightnessIn(label: String, picture: androidx.compose.ui.graphics.PixelMap): Float {
        val bounds = rule.onNodeWithText(label).fetchSemanticsNode().boundsInRoot
        return picture[(bounds.left + bounds.width * 0.12f).toInt(), (bounds.center.y + 2f).toInt()].luminance()
    }

    /** The film travels with the finger while it is still down, not only once it lifts. */
    @Test fun theFilmFollowsTheFingerWhileItIsDown() {
        // Solid glass, so the only thing that brightens a tab is the film (no light under the finger).
        show("CINEMA_GLASS", glassOn = false)
        val start = centreOf("Phone")
        val end = centreOf("Files")
        // A finger that never stops moving: a new place every frame, as a real drag gives. The film must keep up
        // with it frame by frame, not wait for it to stand still.
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { down(start) }
        for (step in 1..24) {
            rule.onRoot().performTouchInput { moveTo(lerp(start, end, step / 24f)) }
            rule.mainClock.advanceTimeByFrame()
        }
        val held = rule.onRoot().captureToImage().toPixelMap()
        val phone = brightnessIn("Phone", held)
        val folders = brightnessIn("Folders", held)
        val files = brightnessIn("Files", held)
        assertTrue("the film is under the finger on Files ($files) and has left Phone ($phone)", files > phone + 0.02f)
        assertEquals("no film on the tab it left", folders, phone, 0.01f)
        assertEquals("nothing is chosen until the finger lifts", emptyList<Int>(), picked)

        rule.onRoot().performTouchInput { up() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf(3), picked)
    }

    @Test fun draggingBackToWhereItStartedChoosesNothingNew() {
        show("CINEMA_GLASS")
        val start = centreOf("Phone")
        val far = centreOf("Videos")
        rule.onRoot().performTouchInput {
            down(start)
            for (step in 1..6) moveTo(lerp(start, far, step / 6f))
            for (step in 1..6) moveTo(lerp(far, start, step / 6f))
            up()
        }
        rule.waitForIdle()
        // Back where it began: a change of mind. Nothing is chosen, and the page does not jump to its top.
        assertEquals(emptyList<Int>(), picked)
        rule.onNodeWithText("Phone").assertIsSelected()
    }

    /** Right-to-left languages mirror the tabs: the film and the drag go with them (review, 2026-12-15). */
    @Test fun inARightToLeftLanguageTheDragStillChoosesTheTabUnderTheFinger() {
        show("CINEMA_GLASS", glassOn = false, rightToLeft = true)
        assertTrue("the first tab is on the right", centreOf("Phone").x > centreOf("Files").x)
        // At rest the film lies on the chosen tab, wherever that tab is drawn.
        val resting = rule.onRoot().captureToImage().toPixelMap()
        assertTrue("the film is on Phone", brightnessIn("Phone", resting) > brightnessIn("Settings", resting) + 0.02f)
        drag("Phone", "Files")
        assertEquals(listOf(3), picked)
        val after = rule.onRoot().captureToImage().toPixelMap()
        assertTrue("the film is on Files", brightnessIn("Files", after) > brightnessIn("Phone", after) + 0.02f)
    }

    @Test fun aTapStillChoosesATab() {
        show("CINEMA_GLASS")
        rule.onNodeWithText("Phone").assertIsSelected()
        rule.onNodeWithText("Videos").performClick()
        rule.waitForIdle()
        assertEquals(listOf(2), picked)
        rule.onNodeWithText("Videos").assertIsSelected()
        rule.onNodeWithText("Phone").assertIsNotSelected()
    }

    @Test fun theOtherThemesKeepTheBarTheyHad() {
        show("OCEAN")
        drag("Phone", "Files")
        assertEquals(emptyList<Int>(), picked)
        rule.onNodeWithText("Videos").performClick()
        rule.waitForIdle()
        assertEquals(listOf(2), picked)
    }
}
