package com.deepak.videolibrary.thumbs

import android.graphics.Bitmap

/**
 * What the frame picker and "Make a moving cover" use to read a video's frames: the drive ([FrameGrabber]) or, while
 * attached, SkyWing Server (Phase 3B, D-110).
 */
interface FrameSource {
    suspend fun open(): FrameGrabber.Info

    /** The frame at [timeMs], at most [maxWidth] wide; null when a newer request took its place. Throws [FrameGrabber.FrameException] with the text to show. */
    suspend fun frame(timeMs: Long, exact: Boolean, maxWidth: Int): Bitmap?

    suspend fun close()

    fun closeAsync()
}
