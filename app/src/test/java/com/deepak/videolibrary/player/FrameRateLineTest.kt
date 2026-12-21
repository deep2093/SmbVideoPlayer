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

    /** Counted over one second, a 24 fps film gives 23, 24 or 25: the line keeps still. A real drop is said. */
    @Test fun aSmallWobbleIsNotShown() {
        for (shown in listOf(22.9f, 24.4f, 25.1f)) assertEquals("24 fps", frameRateLine(smoothing = false, videoFps = 23.976f, shownFps = shown))
        for (shown in listOf(59f, 60.8f, 61.2f)) assertEquals("24 → 60 fps", frameRateLine(smoothing = true, videoFps = 23.976f, shownFps = shown))
        assertEquals("18 fps", frameRateLine(smoothing = false, videoFps = 23.976f, shownFps = 18.2f))
        assertEquals("24 → 52 fps", frameRateLine(smoothing = true, videoFps = 23.976f, shownFps = 52f))
    }

    @Test fun aRateThatStaysTheSameIsSaidOnce() = assertEquals("60 fps", frameRateLine(smoothing = true, videoFps = 59.94f, shownFps = 60.2f))

    /** The server's smaller copies carry no rate of their own. */
    @Test fun aCopyWithoutARateShowsWhatIsShown() = assertEquals("60 fps", frameRateLine(smoothing = true, videoFps = 0f, shownFps = 60f))

    @Test fun nothingMeasuredShowsNothing() {
        assertNull(frameRateLine(smoothing = true, videoFps = 24f, shownFps = 0f))
        assertNull(frameRateLine(smoothing = false, videoFps = 24f, shownFps = 0f))
    }
}
