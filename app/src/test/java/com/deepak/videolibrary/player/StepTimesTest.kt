package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** How long the smoothing's own steps take: for each step the longest one of a second and all of them together. */
class StepTimesTest {
    private val steps = StepTimes()

    @Test fun nothingMeasuredIsNought() = assertEquals(StepSecond(), steps.take())

    @Test fun aStepKeepsItsLongestAndItsSum() {
        steps.note(SmoothStep.READ, 3_000_000)
        steps.note(SmoothStep.READ, 5_200_000)
        steps.note(SmoothStep.READ, 1_000_000)
        val second = steps.take()
        assertEquals(StepTime(maxUs = 5_200, sumUs = 9_200), second[SmoothStep.READ])
        assertEquals(StepTime(), second[SmoothStep.DRAW])
    }

    @Test fun eachStepIsItsOwn() {
        steps.note(SmoothStep.RENDER, 11_000_000)
        steps.note(SmoothStep.DRAW, 4_000_000)
        steps.note(SmoothStep.WAIT, 300_000)
        steps.note(SmoothStep.PUSH, 1_100_000)
        val second = steps.take()
        assertEquals(11_000L, second[SmoothStep.RENDER].maxUs)
        assertEquals(4_000L, second[SmoothStep.DRAW].maxUs)
        assertEquals(300L, second[SmoothStep.WAIT].maxUs)
        assertEquals(1_100L, second[SmoothStep.PUSH].sumUs)
        assertEquals(0L, second[SmoothStep.READ].sumUs)
    }

    @Test fun aSecondStartsAnew() {
        steps.note(SmoothStep.RENDER, 11_000_000)
        steps.take()
        assertEquals(StepSecond(), steps.take())
    }

    /** Two threads measure at once (Media3's graphics thread and the worker): nothing is lost. */
    @Test fun twoThreadsMeasuringAtOnceLoseNothing() {
        val threads = List(2) { Thread { repeat(50_000) { steps.note(SmoothStep.READ, 1_000) } } }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(StepTime(maxUs = 1, sumUs = 100_000), steps.take()[SmoothStep.READ])
    }
}
