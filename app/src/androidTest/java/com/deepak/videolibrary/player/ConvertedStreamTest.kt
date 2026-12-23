package com.deepak.videolibrary.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** A smaller copy as the server sends it: a playlist of 6 s pieces, some of them not made yet (Phase 5B). A colour pattern and a tone. */
@OptIn(UnstableApi::class)
class ConvertedStreamTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var playlist = """
        #EXTM3U
        #EXT-X-VERSION:3
        #EXT-X-TARGETDURATION:6
        #EXT-X-MEDIA-SEQUENCE:0
        #EXT-X-PLAYLIST-TYPE:VOD
        #EXT-X-INDEPENDENT-SEGMENTS
        #EXTINF:6.000,
        0.ts
        #EXTINF:6.000,
        1.ts
        #EXT-X-ENDLIST
    """.trimIndent() + "\n"

    private val asked = CopyOnWriteArrayList<String>()

    /** How often each piece is answered with "not ready" or "busy" first, and the seconds that answer names. */
    private val refusals = ConcurrentHashMap<String, Pair<Int, String>>()

    /** How often only the front door answers first. */
    private val restarts = ConcurrentHashMap<String, Int>()

    @Volatile private var error: PlaybackException? = null
    private var player: ExoPlayer? = null

    @After fun release() = instrumentation.runOnMainSync { player?.release() }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun open(startMs: Long): ExoPlayer = onMain {
        ExoPlayer.Builder(instrumentation.targetContext).build().also {
            player = it
            it.addListener(object : Player.Listener { override fun onPlayerError(e: PlaybackException) { error = e } })
            it.setMediaSource(convertedSource({ FakeServer() }, "https://server.test/film/720p/index.m3u8"), startMs)
            it.prepare()
        }
    }

    private fun until(what: String, ms: Long = 15_000, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!done()) {
            check(System.currentTimeMillis() < end) { "Not in time: $what (asked $asked, error $error)" }
            Thread.sleep(20)
        }
    }

    private fun ready() = onMain { player!!.playbackState } == Player.STATE_READY

    @Test fun aConvertedFilmStartsInTheMiddle() {
        val player = open(7_000)
        until("ready") { ready() }
        assertEquals(7_000L, onMain { player.currentPosition })
        assertEquals(12_000L, onMain { player.duration })
        assertFalse("the first piece isn't needed", "0.ts" in asked)
        assertNull(error)
    }

    /** A copy has no subtitles, and none may be offered: Media3 makes up a caption track for such streams by default. */
    @Test fun noSubtitlesAreOffered() {
        val player = open(0)
        until("ready") { ready() }
        val kinds = onMain { player.currentTracks.groups.map { it.type } }
        assertTrue("$kinds", C.TRACK_TYPE_VIDEO in kinds && C.TRACK_TYPE_AUDIO in kinds)
        assertFalse("$kinds", C.TRACK_TYPE_TEXT in kinds)
    }

    @Test fun notReadyYetIsAskedAgain() {
        refusals["0.ts"] = 1 to "2"
        val began = System.currentTimeMillis()
        open(0)
        until("ready") { ready() }
        assertNull(error)
        assertEquals(2, asked.count { it == "0.ts" })
        assertTrue("it waited as asked", System.currentTimeMillis() - began >= 2_000)
    }

    /** A last piece without anything in it: the sound of the film outlasts the picture just past a 6-second mark. */
    @Test fun anEmptyLastPieceEndsTheFilm() {
        playlist = playlist.replace("#EXT-X-ENDLIST", "#EXTINF:0.040,\n2.ts\n#EXT-X-ENDLIST")
        val player = open(9_000)
        until("ready") { ready() }
        onMain { player.play() }
        until("the end") { error != null || onMain { player.playbackState } == Player.STATE_ENDED }
        assertNull(error)
        assertTrue("$asked", "2.ts" in asked)
        assertTrue("it played to the end", onMain { player.currentPosition } >= 11_900)
    }

    /** The server starts again behind its front door (D-173): the list and the piece are asked for until it is back. */
    @Test fun theFrontDoorAloneIsNoAnswer() {
        restarts["index.m3u8"] = 1
        restarts["0.ts"] = 2
        open(0)
        until("ready") { ready() }
        assertNull(error)
        assertEquals("$asked", 3, asked.count { it == "0.ts" })
    }

    @Test fun busyIsAnErrorAtOnce() {
        refusals["0.ts"] = 99 to "15"
        open(0)
        until("the error", 5_000) { error != null }
        assertEquals(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, error!!.errorCode)
        assertEquals(1, asked.count { it == "0.ts" })
    }

    private inner class FakeServer : DataSource {
        private var data = ByteArray(0)
        private var at = 0
        private var uri: Uri? = null

        override fun open(dataSpec: DataSpec): Long {
            uri = dataSpec.uri
            val name = dataSpec.uri.lastPathSegment!!
            asked += name
            val restarting = restarts[name] ?: 0
            if (restarting > 0) {
                restarts[name] = restarting - 1
                throw HttpDataSource.InvalidResponseCodeException(502, null, null, emptyMap(), dataSpec, ByteArray(0))
            }
            refusals[name]?.let { (left, seconds) ->
                if (left > 0) {
                    refusals[name] = left - 1 to seconds
                    throw HttpDataSource.InvalidResponseCodeException(
                        503, null, null, mapOf("retry-after" to listOf(seconds), "content-type" to listOf("application/problem+json")), dataSpec,
                        """{"title":"Sample","status":503,"code":"unavailable"}""".toByteArray(),
                    )
                }
            }
            data = if (name.endsWith(".m3u8")) playlist.toByteArray() else if (name == "2.ts") ByteArray(0) else instrumentation.context.assets.open("converted/$name").use { it.readBytes() }
            at = dataSpec.position.toInt()
            return (data.size - at).toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (at >= data.size) return C.RESULT_END_OF_INPUT
            val count = minOf(length, data.size - at)
            data.copyInto(buffer, offset, at, at + count)
            at += count
            return count
        }

        override fun getUri() = uri
        override fun close() = Unit
        override fun addTransferListener(transferListener: TransferListener) = Unit
    }
}
