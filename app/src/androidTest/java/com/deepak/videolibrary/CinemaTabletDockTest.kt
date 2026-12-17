package com.deepak.videolibrary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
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
 * The bar on a tablet (owner, 2026-12-16: "shrinking bottom bar stay in the middle on tab"): whole, it lies in the
 * middle; shrunk, its pill goes to the corner the page starts at. At the top of the window it is lower, each tab's
 * name beside its symbol, and it never shrinks.
 */
class CinemaTabletDockTest {
    @get:Rule val rule = createComposeRule()

    private val labels = listOf("Phone", "Folders", "Videos", "Files", "Settings")
    private var shrunk by mutableStateOf(false)

    private fun show(family: String = "CINEMA_GLASS", atTop: Boolean = false, rightToLeft: Boolean = false, size: DpSize = DpSize(1000.dp, 640.dp)) {
        val look = themeFamilies.first { it.key == family }.night
        rule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    CompositionLocalProvider(
                        LocalLibraryTheme provides look,
                        LocalGlassSettings provides GlassSettings(),
                        LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    ) {
                        Box(Modifier.fillMaxSize().testTag("page").background(Color.Black)) {
                            FloatingLibraryNavigation(
                                2, labels, List(labels.size) { Icons.Filled.Settings },
                                Modifier.align(if (atTop) Alignment.TopCenter else Alignment.BottomCenter).testTag("dock"),
                                shrunk = shrunk, atTop = atTop, onSelect = {},
                            )
                        }
                    }
                }
            }
        }
    }

    private fun boundsOf(label: String) = rule.onNodeWithText(label).fetchSemanticsNode().boundsInRoot
    /** The 1000dp-wide page itself, wherever the test's window puts it. */
    private val page get() = rule.onNodeWithTag("page").fetchSemanticsNode().boundsInRoot

    @Test fun wholeTheBarLiesInTheMiddleOfAWideScreen() {
        show()
        // The middle one of five tabs is in the middle of the screen, and the bar is no wider than it ever was.
        assertEquals(page.center.x, boundsOf("Videos").center.x, 3f)
        val barWidth = boundsOf("Settings").right - boundsOf("Phone").left
        assertTrue("bar $barWidth of ${page.width}", barWidth < page.width * 0.5f)
    }

    @Test fun shrunkThePillGoesToTheCornerThePageStartsAt() {
        show()
        rule.runOnIdle { shrunk = true }
        rule.waitForIdle()
        // Only the page you're on is left (the whole row is hidden from a screen reader), near the left corner.
        val pill = boundsOf("Videos")
        assertTrue("pill at ${pill.left}..${pill.right} of ${page.width}", pill.left >= page.left && pill.right < page.left + page.width * 0.2f)
        rule.runOnIdle { shrunk = false }
        rule.waitForIdle()
        assertEquals(page.center.x, boundsOf("Videos").center.x, 3f)
    }

    @Test fun rightToLeftThePillGoesToTheRightCorner() {
        show(rightToLeft = true)
        rule.runOnIdle { shrunk = true }
        rule.waitForIdle()
        val pill = boundsOf("Videos")
        assertTrue("pill at ${pill.left}..${pill.right} of ${page.width}", pill.left > page.left + page.width * 0.8f && pill.right <= page.right)
    }

    @Test fun cinemaDropletsPillGoesToTheCornerToo() {
        show("CINEMA_DROPLET")
        rule.runOnIdle { shrunk = true }
        rule.waitForIdle()
        assertTrue(boundsOf("Videos").right < page.left + page.width * 0.2f)
    }

    /** A phone with the bar at the top (any theme): names stay under symbols, the bar is as tall as ever, and whole. */
    @Test fun atTheTopOfAPhoneTheBarKeepsItsShapeAndNeverShrinks() {
        show("OCEAN", atTop = true, size = DpSize(400.dp, 800.dp))
        val dp = page.width / 400f
        val whole = rule.onNodeWithTag("dock").fetchSemanticsNode().boundsInRoot
        // As tall as the bar at the bottom: a symbol with its name under it (56dp or a little more) and 6dp round it.
        assertTrue("height ${whole.height / dp}dp", whole.height / dp in 66f..74f)
        assertTrue("at the top", whole.top - page.top < page.height * 0.1f)
        rule.runOnIdle { shrunk = true }
        rule.waitForIdle()
        labels.forEach { assertEquals(it, 1, rule.onAllNodesWithText(it).fetchSemanticsNodes().size) }
        // The name is under the symbol: the tab is as tall as at the bottom, not the 44dp it is with the name beside it.
        assertTrue("tab ${boundsOf("Videos").height / dp}dp", boundsOf("Videos").height / dp >= 55f)
    }

    @Test fun atTheTopTheBarIsLowerWithNamesBesideSymbolsAndNeverShrinks() {
        show(atTop = true)
        val whole = rule.onNodeWithTag("dock").fetchSemanticsNode().boundsInRoot
        val dp = page.width / 1000f
        assertEquals("a 44dp tab and 6dp of glass round it", 56f, whole.height / dp, 1.5f)
        assertTrue("at the top", whole.top - page.top < page.height * 0.1f)
        labels.forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        assertEquals(page.center.x, boundsOf("Videos").center.x, 3f)
        assertTrue("tab ${boundsOf("Videos").height / dp}dp", boundsOf("Videos").height / dp in 43f..50f)
        // Told to shrink, it stays whole: every tab is still there, once.
        rule.runOnIdle { shrunk = true }
        rule.waitForIdle()
        labels.forEach { assertEquals(it, 1, rule.onAllNodesWithText(it).fetchSemanticsNodes().size) }
        assertEquals(page.center.x, boundsOf("Videos").center.x, 3f)
    }
}
