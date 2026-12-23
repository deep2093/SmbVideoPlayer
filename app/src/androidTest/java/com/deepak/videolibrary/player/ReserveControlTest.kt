package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How much of a film is loaded ahead: more away from home (Phase 5D, D-170). */
@OptIn(UnstableApi::class)
class ReserveControlTest {
    private var control = control(64 shl 20)

    private fun control(bytes: Int) = ReserveControl(bytes).also { it.onPrepared(PlayerId.UNSET) }

    /** Whether it goes on loading with [seconds] loaded and not played yet. */
    private fun loadsOnWith(seconds: Int) = control.shouldContinueLoading(
        LoadControl.Parameters(PlayerId.UNSET, Timeline.EMPTY, MediaPeriodId(0), 0, seconds * 1_000_000L, 1f, true, false, C.TIME_UNSET, C.TIME_UNSET),
    )

    @Test fun atHomeAsToday() {
        assertTrue(loadsOnWith(0))
        assertTrue(loadsOnWith(29))
        assertFalse(loadsOnWith(30))
        assertFalse("it starts again below 15 s", loadsOnWith(15))
        assertTrue(loadsOnWith(14))
    }

    @Test fun awayItLoads15sMore() {
        control.away = true
        assertTrue(loadsOnWith(0))
        assertTrue(loadsOnWith(44))
        assertFalse(loadsOnWith(45))
        assertFalse("it starts again below 30 s", loadsOnWith(30))
        assertTrue(loadsOnWith(29))
    }

    @Test fun theLimitInBytesHolds() {
        control = control(1 shl 20)
        control.away = true
        assertTrue(loadsOnWith(20))
        repeat((1 shl 20) / control.allocator.individualAllocationLength) { control.allocator.allocate() }
        assertFalse(loadsOnWith(20))
    }
}
