package com.deepak.videolibrary.player

/** What the smoothing keeps about this device from one film to the next, and for how long that counts. */
internal object SmoothingState {
    /**
     * The state of the engine that a device's limits were measured with. It goes up when the engine's texts change so
     * that a picture takes another time to make: what was measured before then no longer counts.
     */
    const val ENGINE = 3
}
