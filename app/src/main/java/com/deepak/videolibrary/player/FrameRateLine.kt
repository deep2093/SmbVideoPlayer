package com.deepak.videolibrary.player

import kotlin.math.abs
import kotlin.math.roundToInt

/** Pictures are counted over a second, so the count is one or so off now and then. */
private const val WOBBLE = 1.5f

/**
 * The player's frame-rate line, as short as it can be (owner, 2026-12-21): "24 → 60 fps" while smoothing, else "24 fps".
 * A count close to the film's own rate, or to the 60 smoothing aims at, is said as that rate, so the line keeps still.
 * A server's smaller copy carries no rate of its own ([videoFps] 0), so only what is shown is said. Null: nothing measured yet.
 */
fun frameRateLine(smoothing: Boolean, videoFps: Float, shownFps: Float): String? {
    val video = videoFps.roundToInt()
    val steady = listOf(videoFps, 60f).firstOrNull { it > 0f && abs(shownFps - it) <= WOBBLE } ?: shownFps
    val shown = steady.roundToInt()
    return when {
        shown <= 0 -> null
        smoothing && video > 0 && video != shown -> "$video → $shown fps"
        else -> "$shown fps"
    }
}
