package com.deepak.videolibrary.server

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.deepak.videolibrary.thumbs.FrameGrabber
import com.deepak.videolibrary.thumbs.FrameSource
import com.skywing.client.connect.ApiResult

/** The kit's frame call (`ArtworkApi.frame`), so a test can stand in for the server. */
fun interface FrameCalls {
    suspend fun frame(itemId: String, atMs: Long, exact: Boolean): ApiResult<ByteArray>
}

/** "Make a moving cover": 8 frames spread over the film, at length × i / 9 (D-108). */
fun movingFrameTimes(lengthMs: Long): List<Long> = (1..STRIP_FRAMES).map { lengthMs * it / (STRIP_FRAMES + 1) }

/**
 * A film's frames from SkyWing Server (D-110), for the frame picker and "Make a moving cover" while attached; [info]
 * comes from the server's length and the row's size. A newer request from this device takes the place of an older
 * one: the older one gives null, quietly.
 */
class ServerFrames(
    private val calls: FrameCalls,
    private val itemId: String,
    private val info: FrameGrabber.Info,
    private val decode: (ByteArray, Int) -> Bitmap? = ::decodeScaled,
) : FrameSource {
    override suspend fun open(): FrameGrabber.Info = info

    override suspend fun frame(timeMs: Long, exact: Boolean, maxWidth: Int): Bitmap? =
        when (val reply = calls.frame(itemId, timeMs, exact)) {
            is ApiResult.Ok -> decode(reply.value, maxWidth) ?: throw FrameGrabber.FrameException(UNREADABLE)
            is ApiResult.Refused -> if (reply.code == SUPERSEDED) null else throw FrameGrabber.FrameException(UNREADABLE)
            is ApiResult.ServerError -> throw FrameGrabber.FrameException(if (reply.httpStatus in SLOW) TOO_SLOW else UNREADABLE)
            ApiResult.Unreachable -> throw FrameGrabber.FrameException(INTERRUPTED)
            else -> throw FrameGrabber.FrameException(UNREADABLE)
        }

    override suspend fun close() = Unit

    override fun closeAsync() = Unit

    private companion object {
        const val SUPERSEDED = "superseded"
        val SLOW = setOf(503, 504)
        const val TOO_SLOW = "The server took too long to send this part of the video. Try again or pick another moment."
        const val INTERRUPTED = "The connection to the server was interrupted. Try again."
        const val UNREADABLE = "The server could not read this part of the video. Try another moment."
    }
}

/** [bytes] as a picture at most [maxWidth] wide, read at a lower sample size when it is much larger. */
internal fun decodeScaled(bytes: ByteArray, maxWidth: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    if (decoded.width <= maxWidth) return decoded
    val scaled = Bitmap.createScaledBitmap(decoded, maxWidth, (decoded.height.toLong() * maxWidth / decoded.width).toInt().coerceAtLeast(1), true)
    if (scaled !== decoded) decoded.recycle()
    return scaled
}
