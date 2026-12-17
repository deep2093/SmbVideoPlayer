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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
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
 * glass while a finger holds it and is solid again after. The other themes keep the controls they had. A slider with
 * steps has a dot at each stop, and a keyboard or a D-pad that reaches a control shows a ring round it.
 */
class LiquidControlsTest {
    @get:Rule val rule = createComposeRule()

    private var on by mutableStateOf(false)
    private var level by mutableFloatStateOf(0.3f)
    private val changes = mutableListOf<Boolean>()
    private var steps by mutableIntStateOf(0)
    private var rightToLeft by mutableStateOf(false)

    /** Null: as the device has it. Else whether a keyboard (true) or a finger was the last thing used. */
    private var keyboard by mutableStateOf<Boolean?>(null)
    private val inputs = object : InputModeManager {
        override val inputMode: InputMode get() = if (keyboard == true) InputMode.Keyboard else InputMode.Touch
        override fun requestInputMode(inputMode: InputMode): Boolean = false
    }

    private fun show(family: String) {
        val look = themeFamilies.first { it.key == family }.night
        rule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(
                    LocalLibraryTheme provides look,
                    LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LocalLayoutDirection.current,
                    LocalInputModeManager provides if (keyboard == null) LocalInputModeManager.current else inputs,
                ) {
                    Column(Modifier.testTag("page").fillMaxWidth().background(Color.Black).padding(16.dp)) {
                        SkySwitch(on, { changes += it; on = it }, Modifier.testTag("switch"))
                        SkySlider(level, { level = it }, label = "Tint", modifier = Modifier.testTag("slider"), steps = steps)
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

    /**
     * How far across a picture of the slider the place [along] its rail is (0 its start, 1 its end). The rail is
     * found in the picture, as the lit part of its middle row on the black page; the knob's two end places are half
     * a 32dp knob in from the rail's ends. It starts at the right when the layout is right to left.
     */
    private fun PixelMap.across(along: Float): Int {
        val knob = with(rule.density) { 32.dp.toPx() }
        val lit = (0 until width).filter { this[it, height / 2].luminance() > 0.02f }
        val start = lit.first() + knob / 2f
        val end = lit.last() - knob / 2f
        val x = if (rightToLeft) end - (end - start) * along else start + (end - start) * along
        return x.toInt().coerceIn(0, width - 1)
    }

    /** The darkest and the lightest the middle of the slider's rail is within a dp of the place [along] it. */
    private fun rail(along: Float): Pair<Float, Float> {
        val picture = rule.onNodeWithTag("slider").captureToImage().toPixelMap()
        val reach = with(rule.density) { 1.dp.roundToPx() }
        val centre = picture.across(along)
        val seen = (centre - reach..centre + reach).map { picture[it.coerceIn(0, picture.width - 1), picture.height / 2].luminance() }
        return seen.min() to seen.max()
    }

    /** The lightest pixel in the column [x], from [near] to [far] above the picture's middle row. */
    private fun PixelMap.lightestAbove(x: Int, near: Dp, far: Dp): Float {
        val rows = with(rule.density) { (height / 2 - far.roundToPx())..(height / 2 - near.roundToPx()) }
        return rows.maxOf { this[x, it.coerceIn(0, height - 1)].luminance() }
    }

    /**
     * Half-way along with four steps, the stops a fifth and four fifths of the way are clear of the knob: a dark dot
     * on the blue before the knob and a light dot on the dim rail after it, each against the bare rail beside it.
     */
    private fun assertADotShowsEitherSideOfTheKnob() {
        val beforeKnob = rail(0.1f).first - rail(0.2f).first
        val afterKnob = rail(0.8f).second - rail(0.9f).second
        assertTrue("a dark dot on the filled part: $beforeKnob", beforeKnob > 0.2f)
        assertTrue("a light dot on the rest: $afterKnob", afterKnob > 0.2f)
    }

    @Test fun aLiquidSliderWithStepsHasADotAtEachStop() {
        level = 0.5f
        show("CINEMA_GLASS")
        // No steps: no dots, the rail is one shade where they would be.
        val (filledDark, filledLight) = rail(0.2f)
        val (restDark, restLight) = rail(0.8f)
        assertTrue("no dot on the filled part: $filledDark to $filledLight", filledLight - filledDark < 0.05f)
        assertTrue("no dot on the rest: $restDark to $restLight", restLight - restDark < 0.05f)
        rule.runOnIdle { steps = 4 }
        rule.waitForIdle()
        assertADotShowsEitherSideOfTheKnob()
        // A screen reader still finds it by its name, and is told its steps.
        rule.onNodeWithContentDescription("Tint").assert(
            SemanticsMatcher("slider has 4 steps") { it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.steps == 4 },
        )
    }

    /** Right to left the rail fills from the right, and each dot keeps the shade of the part it is on. */
    @Test fun rightToLeftALiquidSlidersDotsAreMirrored() {
        level = 0.5f
        steps = 4
        rightToLeft = true
        show("CINEMA_GLASS")
        val picture = rule.onNodeWithTag("slider").captureToImage().toPixelMap()
        val left = picture[picture.width / 10, picture.height / 2].luminance()
        val right = picture[picture.width * 9 / 10, picture.height / 2].luminance()
        assertTrue("filled from the right: left $left right $right", right > left + 0.2f)
        assertADotShowsEitherSideOfTheKnob()
    }

    /**
     * The knob is 22dp tall, in the middle of a slider tall enough to take a touch. The ring is looked for in the
     * page's picture, as it was when the slider was no taller than its knob and the ring lay outside the slider's own.
     * The ring's line is 13dp to 15dp above the knob's middle.
     */
    @Test fun aLiquidSliderReachedWithAKeyboardHasARingRoundItsKnob() {
        keyboard = true
        show("CINEMA_GLASS")
        val slider = rule.onNodeWithTag("slider")
        fun aboveKnob(): Float {
            val page = rule.onNodeWithTag("page")
            val picture = page.captureToImage().toPixelMap()
            val middle = (slider.fetchSemanticsNode().boundsInRoot.center.y - page.fetchSemanticsNode().boundsInRoot.top).toInt()
            // The knob is the only white thing on the slider's middle row; a ring round it keeps the same middle.
            val white = (0 until picture.width).filter { picture[it, middle].luminance() > 0.9f }
            val x = (white.first() + white.last()) / 2
            val rows = with(rule.density) { (middle - 15.5.dp.roundToPx())..(middle - 12.5.dp.roundToPx()) }
            return rows.maxOf { picture[x, it.coerceIn(0, picture.height - 1)].luminance() }
        }
        // The keyboard is somewhere else first: on the switch.
        rule.onNodeWithTag("switch").performSemanticsAction(SemanticsActions.RequestFocus)
        rule.waitForIdle()
        assertTrue("not reached: ${aboveKnob()}", aboveKnob() < 0.2f)
        slider.performSemanticsAction(SemanticsActions.RequestFocus)
        rule.waitForIdle()
        slider.assertIsFocused()
        assertTrue("reached with a keyboard: ${aboveKnob()}", aboveKnob() > 0.6f)
        // A finger is used again: the slider may keep the focus, but the ring goes.
        rule.runOnIdle { keyboard = false }
        rule.waitForIdle()
        assertTrue("a finger: ${aboveKnob()}", aboveKnob() < 0.2f)
    }

    /** The track is 32dp tall in the middle of the switch; the ring's line is 18dp to 20dp above its middle. */
    @Test fun aLiquidSwitchReachedWithAKeyboardHasARingRoundIt() {
        keyboard = true
        show("CINEMA_GLASS")
        val switch = rule.onNodeWithTag("switch")
        fun aboveTrack(): Float {
            val picture = switch.captureToImage().toPixelMap()
            return picture.lightestAbove(picture.width / 2, near = 17.5.dp, far = 20.5.dp)
        }
        // The keyboard is somewhere else first: on the slider.
        rule.onNodeWithTag("slider").performSemanticsAction(SemanticsActions.RequestFocus)
        rule.waitForIdle()
        assertTrue("not reached: ${aboveTrack()}", aboveTrack() < 0.2f)
        switch.performSemanticsAction(SemanticsActions.RequestFocus)
        rule.waitForIdle()
        switch.assertIsFocused()
        assertTrue("reached with a keyboard: ${aboveTrack()}", aboveTrack() > 0.6f)
        rule.runOnIdle { keyboard = false }
        rule.waitForIdle()
        assertTrue("a finger: ${aboveTrack()}", aboveTrack() < 0.2f)
    }
}
