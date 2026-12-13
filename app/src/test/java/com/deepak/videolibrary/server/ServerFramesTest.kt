package com.deepak.videolibrary.server

import com.deepak.videolibrary.thumbs.FrameGrabber
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** The frame picker and "Make a moving cover" read frames from SkyWing Server while attached (Phase 3B, D-110). */
class ServerFramesTest {
    private val asked = mutableListOf<Triple<String, Long, Boolean>>()
    private var reply: ApiResult<ByteArray> = ApiResult.Ok(byteArrayOf(1))
    private val info = FrameGrabber.Info(durationMs = 90_000, width = 1920, height = 1080)
    private val frames = ServerFrames(
        calls = { id, at, exact -> asked += Triple(id, at, exact); reply },
        itemId = "itm_1",
        info = info,
        decode = { _, _ -> null },
    )

    @Test fun exactAndNotExactPassThrough() = runBlocking {
        assertEquals(info, frames.open())
        // A JVM test cannot build a picture, so each reply reads as unreadable; only what was asked is checked here.
        runCatching { frames.frame(1_000, exact = true, maxWidth = 640) }
        runCatching { frames.frame(2_000, exact = false, maxWidth = 640) }
        assertEquals(listOf(Triple("itm_1", 1_000L, true), Triple("itm_1", 2_000L, false)), asked)
    }

    @Test fun timeoutGivesThePickersText() {
        reply = ApiResult.ServerError(504, null)
        val slow = assertThrows(FrameGrabber.FrameException::class.java) { runBlocking { frames.frame(1_000, true, 640) } }
        assertEquals("The server took too long to send this part of the video. Try again or pick another moment.", slow.message)
        reply = ApiResult.Unreachable
        val gone = assertThrows(FrameGrabber.FrameException::class.java) { runBlocking { frames.frame(1_000, true, 640) } }
        assertEquals("The connection to the server was interrupted. Try again.", gone.message)
    }

    @Test fun supersededIsNotAnError() = runBlocking {
        reply = ApiResult.Refused("superseded")
        assertNull(frames.frame(1_000, exact = true, maxWidth = 640))
    }

    @Test fun movingCoverAsksEightSpreadFrames() {
        assertEquals((1..8).map { 90_000L * it / 9 }, movingFrameTimes(90_000))
    }
}
