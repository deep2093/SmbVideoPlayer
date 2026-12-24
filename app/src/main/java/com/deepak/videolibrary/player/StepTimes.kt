package com.deepak.videolibrary.player

import java.util.concurrent.atomic.AtomicLongArray

/** The smoothing's own steps for one picture; [key] is the step's name in the line a second. */
internal enum class SmoothStep(val key: String) {
    /** Reading a film picture back from the chip, on Media3's graphics thread. */
    READ("read"),
    /** Copying it into the engine's ring, on the same thread. */
    PUSH("push"),
    /** The engine's call for one output, on the worker thread. */
    RENDER("render"),
    /** Upload, colour pass and the wait for the chip, on the worker thread. */
    DRAW("draw"),
    /** The worker's wait for a free texture: Media3 hasn't given one back yet. */
    WAIT("wait"),
}

/** One step in one stretch: its longest run and all its runs together, in microseconds. */
internal data class StepTime(val maxUs: Long = 0, val sumUs: Long = 0)

/** All steps of one stretch, in the order of [SmoothStep]. */
internal data class StepSecond(val times: List<StepTime> = List(SmoothStep.entries.size) { StepTime() }) {
    operator fun get(step: SmoothStep): StepTime = times.getOrElse(step.ordinal) { StepTime() }
}

/**
 * How long the smoothing's own steps take. Two threads note (Media3's graphics thread and the worker), the main thread
 * reads once a second; nobody waits for anybody.
 */
internal class StepTimes {
    private val steps = SmoothStep.entries.size
    private val maxNs = AtomicLongArray(steps)
    private val sumNs = AtomicLongArray(steps)

    fun note(step: SmoothStep, ns: Long) {
        maxNs.accumulateAndGet(step.ordinal, ns) { a, b -> maxOf(a, b) }
        sumNs.addAndGet(step.ordinal, ns)
    }

    /** What was noted since the last call. */
    fun take(): StepSecond = StepSecond(List(steps) { StepTime(maxNs.getAndSet(it, 0) / 1000, sumNs.getAndSet(it, 0) / 1000) })
}
