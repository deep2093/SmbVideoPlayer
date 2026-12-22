package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator

/** Away from home so much more: a smaller size takes up to 18 s to come in on a slow line (D-168, D-170). */
private const val MORE_AWAY_US = 15_000_000L

/** After a real stall the player waits for this much, so it does not stall again at once. */
const val AFTER_A_STALL_MS = 5_000

/** With less than this left the player calls a full buffer an emergency. */
private const val NEARLY_NOTHING_US = 500_000L

/**
 * How much of a film is loaded ahead: 15 to 30 s, [away] from home 30 to 45 s, and never more than [bytes].
 * Playback starts (and carries on after a jump) once 1.5 s is ready instead of 2.5 s, so opening a video and seeking feel
 * quicker; after a real stall it still waits for [AFTER_A_STALL_MS].
 */
@OptIn(UnstableApi::class)
class ReserveControl(bytes: Int) : DefaultLoadControl(
    DefaultAllocator(/* trimOnReset = */ true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    /* minBufferMs = */ 15_000, /* maxBufferMs = */ 30_000, /* bufferForPlaybackMs = */ 1_500, /* bufferForPlaybackAfterRebufferMs = */ AFTER_A_STALL_MS,
    /* targetBufferBytes = */ bytes, /* prioritizeTimeOverSizeThresholds = */ false,
    DEFAULT_BACK_BUFFER_DURATION_MS, DEFAULT_RETAIN_BACK_BUFFER_FROM_KEYFRAME,
) {
    @Volatile var away = false

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
        super.shouldContinueLoading(if (away) parameters.withLess() else parameters)

    private fun LoadControl.Parameters.withLess(): LoadControl.Parameters {
        val counted = maxOf(bufferedDurationUs - MORE_AWAY_US, minOf(bufferedDurationUs, NEARLY_NOTHING_US))
        return LoadControl.Parameters(
            playerId, timeline, mediaPeriodId, playbackPositionUs, counted, playbackSpeed, playWhenReady, rebuffering, targetLiveOffsetUs, lastRebufferRealtimeMs,
        )
    }
}
