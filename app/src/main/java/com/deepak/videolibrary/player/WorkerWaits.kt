package com.deepak.videolibrary.player

/**
 * The two things the smoothing's worker waits for before it draws a picture, and what each counts for.
 *
 * Waiting for a texture to come back from Media3 is time to spare: the worker is ahead of the screen. The watch tells
 * by it that a bad second was not the engine's doing ([SmoothingWatch.enginesOwn]), and the worker makes up in it for
 * work it saved by leaving pictures out ([SmoothingPace.waited]).
 *
 * Waiting for the graphics chip to be done with that texture ([TextureFences]) is not: where pictures are missing, the
 * chip may be behind, and the size too much for it. So it counts for neither of the two. The fences count it for the
 * line a second ([FenceSecond]).
 */
internal class WorkerWaits(private val steps: StepTimes, private val pace: SmoothingPace, private val fences: TextureFences) {
    /** The worker waited [ns] for a texture to come back. */
    fun forATexture(ns: Long) {
        steps.note(SmoothStep.WAIT, ns)
        pace.waited(ns / 1_000)
    }

    /** Waits until the chip is done with [texture], right before the worker draws into it. */
    fun forTheChip(texture: Int): TextureFences.Answer = fences.beforeDrawing(texture)
}
