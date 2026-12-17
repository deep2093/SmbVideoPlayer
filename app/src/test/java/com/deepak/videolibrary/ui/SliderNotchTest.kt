package com.deepak.videolibrary.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The app's slider gives a light tick as the finger passes a notch (owner, 2026-12-15: touch feedback on every shared
 * control): each step where the slider has steps, else each tenth of the way, so a smooth slider does not buzz all
 * the way along. Cinema Glass's slider also shows a dot at each stop of a slider with steps.
 */
class SliderNotchTest {
    @Test fun aSliderWithStepsHasANotchAtEachStep() {
        // Two steps between the ends: four places.
        assertEquals(listOf(0, 1, 2, 3), listOf(0f, 1f, 2f, 3f).map { sliderNotch(it, 0f..3f, steps = 2) })
    }

    @Test fun aSmoothSliderHasANotchAtEachTenthOfTheWay() {
        assertEquals(0, sliderNotch(0f, 0f..1f, steps = 0))
        assertEquals(3, sliderNotch(0.30f, 0f..1f, steps = 0))
        assertEquals(3, sliderNotch(0.34f, 0f..1f, steps = 0))
        assertEquals(4, sliderNotch(0.36f, 0f..1f, steps = 0))
        assertEquals(10, sliderNotch(1f, 0f..1f, steps = 0))
        // Blur runs from 0 to 2: its start, 1, is half-way.
        assertEquals(5, sliderNotch(1f, 0f..2f, steps = 0))
    }

    @Test fun aValueOffTheSliderCountsAsItsNearestEnd() {
        assertEquals(0, sliderNotch(-1f, 0f..1f, steps = 0))
        assertEquals(10, sliderNotch(7f, 0f..1f, steps = 0))
        assertEquals(0, sliderNotch(Float.NaN, 0f..1f, steps = 0))
        // A slider with nowhere to go has one notch.
        assertEquals(0, sliderNotch(1f, 1f..1f, steps = 0))
    }

    /** Left and Right on a keyboard or a D-pad: Material's slider here does nothing on a key. */
    @Test fun anArrowKeyMovesASliderWithStepsToTheNextStop() {
        // Two steps between the ends: the stops are 0, 1, 2 and 3.
        assertEquals(2f, sliderKeyStep(1f, 0f..3f, steps = 2, forward = true), 0.0001f)
        assertEquals(0f, sliderKeyStep(1f, 0f..3f, steps = 2, forward = false), 0.0001f)
        // From between two stops it counts from the nearer one.
        assertEquals(2f, sliderKeyStep(1.2f, 0f..3f, steps = 2, forward = true), 0.0001f)
        // A range that does not start at nothing: the stops are 10, 15 and 20.
        assertEquals(15f, sliderKeyStep(10f, 10f..20f, steps = 1, forward = true), 0.0001f)
        assertEquals(20f, sliderKeyStep(15f, 10f..20f, steps = 1, forward = true), 0f)
    }

    @Test fun anArrowKeyMovesASmoothSliderATwentiethOfTheWay() {
        assertEquals(0.35f, sliderKeyStep(0.30f, 0f..1f, steps = 0, forward = true), 0.0001f)
        assertEquals(0.25f, sliderKeyStep(0.30f, 0f..1f, steps = 0, forward = false), 0.0001f)
        // Blur runs from 0 to 2: a twentieth is a tenth of one.
        assertEquals(1.1f, sliderKeyStep(1f, 0f..2f, steps = 0, forward = true), 0.0001f)
        // From anywhere, not only from a twentieth.
        assertEquals(0.37f, sliderKeyStep(0.32f, 0f..1f, steps = 0, forward = true), 0.0001f)
    }

    @Test fun anArrowKeyNeverTakesASliderPastItsEnds() {
        assertEquals(1f, sliderKeyStep(0.98f, 0f..1f, steps = 0, forward = true), 0f)
        assertEquals(1f, sliderKeyStep(1f, 0f..1f, steps = 0, forward = true), 0f)
        assertEquals(0f, sliderKeyStep(0.02f, 0f..1f, steps = 0, forward = false), 0f)
        assertEquals(3f, sliderKeyStep(3f, 0f..3f, steps = 2, forward = true), 0f)
        assertEquals(0f, sliderKeyStep(0f, 0f..3f, steps = 2, forward = false), 0f)
        // A value off the slider comes back onto it; one with nowhere to go stays at its start.
        assertEquals(0.05f, sliderKeyStep(-4f, 0f..1f, steps = 0, forward = true), 0.0001f)
        assertEquals(1f, sliderKeyStep(1f, 1f..1f, steps = 0, forward = true), 0f)
        assertEquals(0f, sliderKeyStep(Float.NaN, 0f..1f, steps = 0, forward = true), 0f)
    }

    @Test fun aSmoothSliderHasNoStopsToMark() {
        assertEquals(0, sliderTicks(300f, steps = 0).size)
    }

    @Test fun aSliderWithStepsIsMarkedAtBothEndsAndAtEachStepBetween() {
        // One step: the two ends and the middle.
        assertArrayEquals(floatArrayOf(0f, 150f, 300f), sliderTicks(300f, steps = 1), 0.001f)
        // Four steps: five equal parts.
        assertArrayEquals(floatArrayOf(0f, 60f, 120f, 180f, 240f, 300f), sliderTicks(300f, steps = 4), 0.001f)
    }
}
