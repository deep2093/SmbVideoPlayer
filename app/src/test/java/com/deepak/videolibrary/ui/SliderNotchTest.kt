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
