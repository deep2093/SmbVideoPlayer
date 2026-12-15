package com.deepak.videolibrary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.ui.LocalLibraryTheme
import com.deepak.videolibrary.ui.SkySlider
import com.deepak.videolibrary.ui.SkySwitch
import com.deepak.videolibrary.ui.themeFamilies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/**
 * Cinema Glass's switch and slider (owner, 2026-12-15: "Switches and sliders with a glass thumb"): they are drawn by
 * the app, so they must still turn on and off, slide, and tell a screen reader what they are. The thumb turns to clear
 * glass while a finger holds it and is solid again after. The other themes keep the controls they had.
 */
class LiquidControlsTest {
    @get:Rule val rule = createComposeRule()

    private var on by mutableStateOf(false)
    private var level by mutableFloatStateOf(0.3f)
    private val changes = mutableListOf<Boolean>()

    private fun show(family: String) {
        val look = themeFamilies.first { it.key == family }.night
        rule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalLibraryTheme provides look) {
                    Column(Modifier.fillMaxWidth().background(Color.Black).padding(16.dp)) {
                        SkySwitch(on, { changes += it; on = it }, Modifier.testTag("switch"))
                        SkySlider(level, { level = it }, label = "Tint", modifier = Modifier.testTag("slider"))
                    }
                }
            }
        }
    }

    private val isASwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    /** What a screen reader is told the slider is at. */
    private fun says(value: Float) = SemanticsMatcher("slider value is $value") { node ->
        val told = node.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
        told != null && abs(told.current - value) < 0.001f && told.range == 0f..1f
    }

    @Test fun aLiquidSwitchTurnsOnAndOffAtATapAndSaysSo() {
        show("CINEMA_GLASS")
        val switch = rule.onNodeWithTag("switch")
        switch.assert(isASwitch).assertIsOff()
        switch.performClick()
        rule.runOnIdle { assertTrue(on) }
        switch.assert(isASwitch).assertIsOn()
        switch.performClick()
        rule.runOnIdle { assertFalse(on) }
        switch.assertIsOff()
        assertEquals(listOf(true, false), changes)
    }

    @Test fun aLiquidSwitchsThumbCanBeDraggedAcross() {
        show("CINEMA_GLASS")
        val switch = rule.onNodeWithTag("switch")
        switch.performTouchInput { swipeRight() }
        rule.runOnIdle { assertEquals(listOf(true), changes) }
        switch.assertIsOn()
        // Dragged the way it already is: it stays (a tap would have turned it over).
        switch.performTouchInput { swipeRight() }
        rule.runOnIdle { assertEquals(listOf(true), changes) }
        switch.performTouchInput { swipeLeft() }
        rule.runOnIdle { assertEquals(listOf(true, false), changes) }
        switch.assertIsOff()
    }

    /** Off, the thumb is at the left: white at rest, see-through over the grey track while held, white again after. */
    @Test fun aLiquidSwitchsThumbIsClearGlassWhileHeldAndSolidAgainAfter() {
        show("CINEMA_GLASS")
        val switch = rule.onNodeWithTag("switch")
        fun thumbAt(x: Float): Float {
            val picture = switch.captureToImage().toPixelMap()
            return picture[(picture.width * x).toInt(), picture.height / 2].luminance()
        }
        assertTrue("at rest ${thumbAt(0.31f)}", thumbAt(0.31f) > 0.9f)
        switch.performTouchInput { down(center) }
        rule.waitForIdle()
        assertTrue("held ${thumbAt(0.31f)}", thumbAt(0.31f) < 0.6f)
        switch.performTouchInput { up() }
        rule.waitForIdle()
        // Lifting the finger was a tap: it is on now, the thumb at the right.
        switch.assertIsOn()
        assertTrue("let go ${thumbAt(0.69f)}", thumbAt(0.69f) > 0.9f)
    }

    @Test fun aLiquidSliderFollowsASwipeAndTellsAScreenReaderItsValue() {
        show("CINEMA_GLASS")
        val slider = rule.onNodeWithContentDescription("Tint")
        slider.assert(says(0.3f))
        rule.onNodeWithTag("slider").performTouchInput { swipeRight() }
        rule.runOnIdle { assertTrue("level $level", level > 0.9f) }
        slider.assert(says(level))
        rule.onNodeWithTag("slider").performTouchInput { swipeLeft() }
        rule.runOnIdle { assertTrue("level $level", level < 0.1f) }
        // A screen reader can set it too.
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        rule.runOnIdle { assertEquals(0.5f, level, 0.001f) }
        slider.assert(says(0.5f))
    }

    @Test fun inAnotherThemeTheSwitchAndTheSliderStillWork() {
        show("OCEAN")
        val switch = rule.onNodeWithTag("switch")
        switch.assert(isASwitch).assertIsOff()
        switch.performClick()
        rule.runOnIdle { assertTrue(on) }
        switch.assertIsOn()
        switch.performClick()
        rule.runOnIdle { assertFalse(on) }
        switch.assertIsOff()
        val slider = rule.onNodeWithContentDescription("Tint")
        slider.assert(says(0.3f))
        rule.onNodeWithTag("slider").performTouchInput { swipeRight() }
        rule.runOnIdle { assertTrue("level $level", level > 0.9f) }
        slider.assert(says(level))
    }
}
