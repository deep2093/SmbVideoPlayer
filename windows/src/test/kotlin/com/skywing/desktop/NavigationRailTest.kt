package com.skywing.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule

/** Small batch (owner, 2026-12-01, "One switch everywhere"): the Fold menu switch and the menu's glide. */
class NavigationRailTest {
    @get:Rule val compose = createComposeRule()

    @Test fun railShapeFoldsEveryPageOnlyWhenTheSwitchIsOn() {
        // An actor page no longer folds the menu by itself: the switch decides for every page.
        val off = ViewsData(actorLayout = ActorLayout.STUDIO)
        assertEquals(RailShape(wide = true, switch = true), railShape(wideRail = true, off))
        assertEquals(RailShape(wide = false, switch = true), railShape(wideRail = true, off.copy(foldMenu = true)))
        // Below 1200 dp the menu is already icons (or top tabs), so there is no switch to show.
        assertEquals(RailShape(wide = false, switch = false), railShape(wideRail = false, off))
        assertEquals(RailShape(wide = false, switch = false), railShape(wideRail = false, off.copy(foldMenu = true)))
    }

    @Test fun theSwitchFlipsAndSaysItsState() {
        var on by mutableStateOf(false)
        compose.setContent { FoldMenuSwitch(wide = true, on = on) { on = !on } }
        compose.onNodeWithText("Fold menu").assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        compose.onNodeWithText("Fold menu").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Fold menu").assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
    }

    @Test fun foldedTheSwitchIsAnIconWithTheSameNameAndState() {
        compose.setContent { FoldMenuSwitch(wide = false, on = true) {} }
        compose.onNodeWithText("Fold menu").assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
    }

    @Test fun theMenuGlidesWhenAnimationsAreOn() {
        val width = railWidth(animate = true, afterMillis = 100)
        assertTrue(width > 72.dp && width < 240.dp, "halfway through the glide, not $width")
    }

    @Test fun theMenuFoldsAtOnceWhenAnimationsAreOff() {
        // A few frames for the change to reach the layout; a glide would still be near 200 dp here.
        assertEquals(72.dp, railWidth(animate = false, afterMillis = 50))
    }

    // Section change (owner, 2026-12-01: "moving between differnet section make it smooth with animation").
    @Test fun theFirstSectionShowsAtOnce() {
        showSections(animate = true)
        assertTrue(greenAtCentre() < 0.02f, "solid at once")
    }

    @Test fun aNewSectionFadesInAndTheOldOneGoesAtOnce() {
        showSections(animate = true)
        section = "Videos"
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("Page Home").assertDoesNotExist()
        compose.onNodeWithText("Page Videos").assertExists()
        val halfway = greenAtCentre()
        assertTrue(halfway > 0.05f && halfway < 0.95f, "fading in, not $halfway")
        compose.mainClock.advanceTimeBy(300)
        assertTrue(greenAtCentre() < 0.02f, "solid at the end")
    }

    // Small batch polish (owner, 2026-12-01: "when i open setting it just opens without any kind of animation"). Measured:
    // the 0.2 s fade was drawn but read as a cut; it takes the app's page time (0.25 s) now.
    @Test fun theFadeTakesAQuarterSecond() {
        showSections(animate = true)
        section = "Settings"
        compose.mainClock.advanceTimeBy(200)
        assertTrue(greenAtCentre() > 0.02f, "still fading at 0.2 s")
        compose.mainClock.advanceTimeBy(150)
        assertTrue(greenAtCentre() < 0.02f, "solid after 0.25 s and its first frame")
    }

    // Every Settings page and part fades in the same way when another is chosen.
    @Test fun aSettingsPageFadesIn() {
        val text = java.io.File("src/main/kotlin/com/skywing/desktop/SettingsScreen.kt").readText()
        val twoPanes = text.substringAfter("private fun SettingsTwoPanes(").substringBefore("\n}\n")
        assertTrue("SectionEnter(" in twoPanes, "the page beside the list fades in")
    }

    @Test fun aNewSectionIsThereAtOnceWithoutAnimations() {
        showSections(animate = false)
        section = "Videos"
        compose.mainClock.advanceTimeBy(50)
        assertTrue(greenAtCentre() < 0.02f, "solid at once")
    }

    private var section by mutableStateOf("Home")

    /** A red page over white: while it fades in, white shows through (green above 0). */
    private fun showSections(animate: Boolean) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalAnimationEffects provides animate) {
                Box(Modifier.size(80.dp).background(Color.White).testTag("page")) {
                    SectionEnter(section) { Box(Modifier.size(80.dp).background(Color.Red)) { Text("Page $section") } }
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun greenAtCentre(): Float {
        val pixels = compose.onNodeWithTag("page").captureToImage().toPixelMap()
        return pixels[pixels.width / 2, pixels.height / 2].green
    }

    /** The rail's width [afterMillis] after it was asked to fold. */
    private fun railWidth(animate: Boolean, afterMillis: Long): Dp {
        var wide by mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalAnimationEffects provides animate) {
                NavRail(wide = wide, selected = "Home", nowPlaying = null, onSelect = {}, onTogglePause = {}, modifier = Modifier.testTag("rail"))
            }
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(240.dp, compose.onNodeWithTag("rail").getBoundsInRoot().width)
        wide = false
        compose.mainClock.advanceTimeBy(afterMillis)
        return compose.onNodeWithTag("rail").getBoundsInRoot().width
    }
}
