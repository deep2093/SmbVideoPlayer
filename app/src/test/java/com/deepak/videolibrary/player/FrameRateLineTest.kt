package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The player's frame-rate line (owner, 2026-12-21: "framerate layout should be minimal"). */
class FrameRateLineTest {
    @Test fun smoothingShowsBoth() = assertEquals("24 → 60 fps", frameRateLine(smoothing = true, videoFps = 24f, shownFps = 60f))

    @Test fun plainShowsOne() = assertEquals("30 fps", frameRateLine(smoothing = false, videoFps = 30f, shownFps = 30f))

    @Test fun ratesAreWholeNumbers() {
        assertEquals("24 → 60 fps", frameRateLine(smoothing = true, videoFps = 23.976f, shownFps = 59.6f))
        assertEquals("24 fps", frameRateLine(smoothing = false, videoFps = 23.976f, shownFps = 23.9f))
    }

    @Test fun aRateThatStaysTheSameIsSaidOnce() = assertEquals("60 fps", frameRateLine(smoothing = true, videoFps = 59.94f, shownFps = 60.2f))

    /** The server's smaller copies carry no rate of their own. */
    @Test fun aCopyWithoutARateShowsWhatIsShown() = assertEquals("60 fps", frameRateLine(smoothing = true, videoFps = 0f, shownFps = 60f))

    @Test fun nothingMeasuredShowsNothing() {
        assertNull(frameRateLine(smoothing = true, videoFps = 24f, shownFps = 0f))
        assertNull(frameRateLine(smoothing = false, videoFps = 24f, shownFps = 0f))
    }
}
