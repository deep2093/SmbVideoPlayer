package com.deepak.videolibrary.player

import kotlin.math.roundToInt

/**
 * The player's frame-rate line, as short as it can be (owner, 2026-12-21): "24 → 60 fps" while smoothing, else "24 fps".
 * A server's smaller copy carries no rate of its own ([videoFps] 0), so only what is shown is said. Null: nothing measured yet.
 */
fun frameRateLine(smoothing: Boolean, videoFps: Float, shownFps: Float): String? {
    val video = videoFps.roundToInt()
    val shown = shownFps.roundToInt()
    return when {
        shown <= 0 -> null
        smoothing && video > 0 && video != shown -> "$video → $shown fps"
        else -> "$shown fps"
    }
}
