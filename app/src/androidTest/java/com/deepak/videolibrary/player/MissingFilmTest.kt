package com.deepak.videolibrary.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger

/** The player and a film that the drive doesn't open (D-175). */
@OptIn(UnstableApi::class)
class MissingFilmTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val asked = AtomicInteger()
    private lateinit var player: ExoPlayer

    @After fun release() = instrumentation.runOnMainSync { player.release() }

    /** The error the player ends with when every try to open the film fails with [why]. */
    private fun endsWith(why: Exception): PlaybackException {
        val drive = object : BaseDataSource(true) {
            override fun open(dataSpec: DataSpec): Long {
                asked.incrementAndGet()
                throw cantOpen(why)
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int) = error("It isn't open")
            override fun getUri(): Uri? = null
            override fun close() = Unit
        }
        instrumentation.runOnMainSync {
            player = ExoPlayer.Builder(instrumentation.targetContext).build()
            player.setMediaSource(driveSourceFactory { drive }.createMediaSource(MediaItem.fromUri("smbvideo://library/One.mkv")))
            player.prepare()
        }
        val end = System.currentTimeMillis() + 15_000
        while (true) {
            var error: PlaybackException? = null
            instrumentation.runOnMainSync { error = player.playerError }
            error?.let { return it }
            check(System.currentTimeMillis() < end) { "No error (asked $asked times)" }
            Thread.sleep(20)
        }
    }

    @Test fun aFilmThatIsGoneIsSaidAtOnce() {
        val error = endsWith(SMBApiException(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND.value, SMB2MessageCommandCode.SMB2_CREATE, null))
        assertEquals(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, error.errorCode)
        assertEquals("asked for once", 1, asked.get())
    }

    @Test fun aDropIsTriedAgainAsBefore() {
        val error = endsWith(SocketTimeoutException())
        assertEquals(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, error.errorCode)
        assertEquals(4, asked.get())
    }
}
