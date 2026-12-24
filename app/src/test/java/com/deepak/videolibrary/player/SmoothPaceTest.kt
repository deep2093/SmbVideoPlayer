package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** Android's performance hint for the smoothing's threads: which run gives it, what time it asks to keep, and its lines for the log. */
class SmoothPaceTest {
    @Test fun theWorkersPartIsHalfABeat() {
        assertEquals(16_666_667L, SmoothPace.BEAT_NS)
        assertEquals(8_333_333L, SmoothPace.TARGET_NS)
    }

    @Test fun onTheProcessorsWayTheHintIsAsBefore() = assertEquals(SmoothPace.Hint.AS_BEFORE, SmoothPace.hintFor(useGpu = false, onTheChipToo = false))

    @Test fun onTheChipsWayThereIsNoneUnlessTheTrialSaysSo() = assertEquals(SmoothPace.Hint.NONE, SmoothPace.hintFor(useGpu = true, onTheChipToo = false))

    @Test fun withTheTrialBothWaysReportTheWork() {
        assertEquals(SmoothPace.Hint.WORK, SmoothPace.hintFor(useGpu = true, onTheChipToo = true))
        assertEquals(SmoothPace.Hint.WORK, SmoothPace.hintFor(useGpu = false, onTheChipToo = true))
    }

    @Test fun theLineSaysWhatTheDeviceCanDoAndWhatIsAsked() {
        assertEquals("Smooth60 pace v=1 canHint=1 hintRateMs=16.7 hint=0", SmoothPace.line(16_666_666L, hintOnTheChip = false))
        assertEquals("Smooth60 pace v=1 canHint=1 hintRateMs=5.0 hint=1", SmoothPace.line(5_000_000L, hintOnTheChip = true))
    }

    @Test fun aDeviceWithoutTheHintSaysSo() {
        assertEquals("Smooth60 pace v=1 canHint=0 hintRateMs=- hint=1", SmoothPace.line(null, hintOnTheChip = true))
        assertEquals("Smooth60 pace v=1 canHint=0 hintRateMs=- hint=0", SmoothPace.line(-1L, hintOnTheChip = false))
    }

    @Test fun aRunSaysWhetherAndroidGaveItASession() {
        assertEquals("Smooth60 hint v=1 run=7 threads=5 targetMs=8.3 given=1", SmoothPace.sessionLine(run = 7, threads = 5, given = true))
        assertEquals("Smooth60 hint v=1 run=8 threads=0 targetMs=8.3 given=0", SmoothPace.sessionLine(run = 8, threads = 0, given = false))
    }
}
