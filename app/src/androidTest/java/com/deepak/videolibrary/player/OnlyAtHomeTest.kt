package com.deepak.videolibrary.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Away from home, a film that only the drive has (D-174): the drive is asked when the player opens the film, and nothing is tried over it when it isn't in reach. */
@OptIn(UnstableApi::class)
class OnlyAtHomeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** How often the drive was asked whether it is there, and how often the film was tried over it. */
    private val asked = AtomicInteger()
    private val tried = AtomicInteger()
    @Volatile private var inReach = false
    private lateinit var player: ExoPlayer
    private val errors = CopyOnWriteArrayList<Pair<Int, PlaybackException>>()

    @After fun release() = instrumentation.runOnMainSync { player.release() }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun until(what: String, ms: Long = 15_000, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!done()) {
            check(System.currentTimeMillis() < end) { "Not in time: $what (asked $asked, tried $tried, errors $errors)" }
            Thread.sleep(20)
        }
    }

    private fun silent(ms: Long): MediaSource = SilenceMediaSource(ms * 1_000)

    /** A film on a drive that isn't there: each try over it fails, as away from home. */
    private fun onTheDrive(): MediaSource = driveSourceFactory {
        object : BaseDataSource(true) {
            override fun open(dataSpec: DataSpec): Long {
                tried.incrementAndGet()
                throw IOException("No route to the drive")
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int) = error("It isn't open")
            override fun getUri(): Uri? = null
            override fun close() = Unit
        }
    }.createMediaSource(MediaItem.fromUri("smbvideo://library/One.mkv"))

    private fun asked(film: MediaSource) = unlessOnlyAtHome(film) { asked.incrementAndGet(); !inReach }

    private fun plays(vararg films: MediaSource) = onMain {
        player = ExoPlayer.Builder(instrumentation.targetContext).build()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { errors += player.currentMediaItemIndex to error }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) { if (player.pickedAfterAnError(reason)) player.openAgain() }
        })
        player.setMediaSources(films.toList())
        player.prepare()
        player.play()
    }

    private fun untilReady(index: Int = 0) = until("film $index plays") { onMain { player.playbackState == Player.STATE_READY && player.currentMediaItemIndex == index } }

    @Test fun outOfReachItIsSaidAtOnce() {
        plays(asked(onTheDrive()))
        until("the error") { errors.isNotEmpty() }
        assertTrue(errors.single().second.saysOnlyAtHome())
        assertEquals("the drive is asked once", 1, asked.get())
        assertEquals("nothing is tried over it", 0, tried.get())
    }

    @Test fun otherErrorsAreNotThisOne() {
        plays(onTheDrive())
        until("the error") { errors.isNotEmpty() }
        assertFalse(errors.single().second.saysOnlyAtHome())
    }

    @Test fun inReachItPlaysFromTheDrive() {
        inReach = true
        plays(asked(silent(60_000)))
        untilReady()
        assertEquals(1, asked.get())
    }

    /** Back at home, or the VPN is on: Retry prepares the film again. */
    @Test fun eachNewTryAsksTheDriveAgain() {
        plays(asked(silent(60_000)))
        until("the error") { errors.isNotEmpty() }
        inReach = true
        onMain { player.prepare() }
        untilReady()
        assertEquals(2, asked.get())
    }

    /** Without an answer whether it is there the film is tried, as at home. */
    @Test fun aQuestionThatFailsLeavesItToTheDrive() {
        plays(unlessOnlyAtHome(silent(60_000)) { throw IllegalStateException("No network service") })
        untilReady()
    }

    /** In a list it is said when it is that film's turn, about that film, and the one after it plays. */
    @Test fun inAListTheOthersPlay() {
        plays(silent(2_000), asked(onTheDrive()), silent(60_000))
        until("the error") { errors.isNotEmpty() }
        assertEquals("the film on the screen", 1, errors.single().first)
        assertTrue(errors.single().second.saysOnlyAtHome())
        assertEquals(0, tried.get())
        onMain { player.seekToNextMediaItem() }
        untilReady(index = 2)
        assertEquals("no more errors", 1, errors.size)
    }
}
