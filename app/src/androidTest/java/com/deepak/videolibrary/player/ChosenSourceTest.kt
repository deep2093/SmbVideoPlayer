package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/** A film's stream is chosen when the player opens that film, not when the list is built (Phase 5B, D-152). */
@OptIn(UnstableApi::class)
class ChosenSourceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val players = mutableListOf<ExoPlayer>()

    /** The films asked for, in the order they were. */
    private val asked = CopyOnWriteArrayList<Int>()

    @After fun release() = instrumentation.runOnMainSync { players.forEach { it.release() } }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun silent(ms: Long = 90_000): MediaSource = SilenceMediaSource(ms * 1_000)

    private fun film(index: Int, choose: suspend () -> MediaSource = { silent() }): MediaSource =
        ChosenSource(MediaItem.fromUri("test://film/$index")) { asked += index; choose() }

    private fun playerWith(vararg films: MediaSource): ExoPlayer = onMain {
        ExoPlayer.Builder(instrumentation.targetContext).build().also { players += it; it.setMediaSources(films.toList()) }
    }

    private fun until(what: String, ms: Long = 15_000, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!done()) {
            check(System.currentTimeMillis() < end) { "Not in time: $what (asked $asked)" }
            Thread.sleep(20)
        }
    }

    private fun ExoPlayer.untilReady() = until("ready") { onMain { playbackState } == Player.STATE_READY }

    @Test fun nothingElseIsChosenBeforeTheFilmOnScreen() {
        val player = playerWith(film(0) { delay(1_000); silent() }, film(1), film(2))
        onMain { player.prepare() }
        until("film 0 asked") { asked.isNotEmpty() }
        Thread.sleep(600)
        assertEquals(listOf(0), asked.toList())
        until("film 1 asked once film 0 is loaded") { 1 in asked }
        assertEquals(listOf(0, 1), asked.take(2))
    }

    @Test fun theFilmStartedOnIsAskedFirst() {
        val player = playerWith(film(0), film(1), film(2))
        onMain { player.seekTo(2, 0); player.prepare() }
        player.untilReady()
        Thread.sleep(300)
        assertEquals(listOf(2), asked.toList())
    }

    @Test fun itsPlaceIsKept() {
        val changes = CopyOnWriteArrayList<Int>()
        val player = playerWith(film(0), film(1) { delay(500); silent() })
        onMain {
            player.seekTo(1, 20_000)
            player.addListener(object : Player.Listener {
                override fun onMediaItemTransition(item: MediaItem?, reason: Int) { changes += reason }
            })
            player.prepare()
        }
        player.untilReady()
        assertEquals(1 to 20_000L, onMain { player.currentMediaItemIndex to player.currentPosition })
        assertEquals(90_000L, onMain { player.duration })
        assertEquals("the choice is no change of film", emptyList<Int>(), changes.toList())
    }

    /** The next film is opened early; if its stream fails, that is not said while the film before it plays. */
    @Test fun theNextFilmsErrorComesOnItsTurn() {
        val failedAt = CopyOnWriteArrayList<Int>()
        val player = playerWith(film(0) { silent(3_000) }, film(1) { ProgressiveMediaSource.Factory { Broken() }.createMediaSource(MediaItem.fromUri("test://broken")) })
        onMain {
            player.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) { failedAt += player.currentMediaItemIndex }
            })
            player.prepare()
            player.play()
        }
        until("the error", 25_000) { failedAt.isNotEmpty() }
        assertEquals(listOf(1), failedAt.toList())
    }

    @Test fun preparedAgainItChoosesAgain() {
        val player = playerWith(film(0))
        onMain { player.prepare() }
        player.untilReady()
        onMain { player.stop(); player.prepare() }
        player.untilReady()
        assertEquals(listOf(0, 0), asked.toList())
    }

    @Test fun leavingStopsTheChoice() {
        val stopped = AtomicBoolean()
        val player = playerWith(film(0) { try { awaitCancellation() } finally { stopped.set(true) } })
        onMain { player.prepare() }
        until("film 0 asked") { asked.isNotEmpty() }
        onMain { players.remove(player); player.release() }
        until("the choice stopped", 1_000) { stopped.get() }
        assertTrue(stopped.get())
    }

    private class Broken : DataSource {
        override fun open(dataSpec: DataSpec): Long = throw IOException("broken")
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = C.RESULT_END_OF_INPUT
        override fun getUri() = null
        override fun close() = Unit
        override fun addTransferListener(transferListener: TransferListener) = Unit
    }
}
