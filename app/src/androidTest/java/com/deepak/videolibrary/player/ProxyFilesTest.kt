package com.deepak.videolibrary.player

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.server.ServerProxyFile
import com.deepak.videolibrary.smb.Drive
import com.deepak.videolibrary.smb.DriveFilm
import com.deepak.videolibrary.ui.VLC_OPTIONS
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import java.io.Closeable
import java.io.EOFException
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random

/** The files VLC reads a WMV film from, over a line that drops (D-175): real descriptors, with a made-up drive and server behind them. */
class ProxyFilesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val bytes = Random(3).nextBytes(3 * 1024 * 1024 + 123)
    private val opened = mutableListOf<Closeable>()

    @After fun close() = opened.forEach { it.close() }

    private fun everything(file: ParcelFileDescriptor): ByteArray = FileInputStream(file.fileDescriptor).readBytes()

    /** Gives at most [atOnce] bytes for one read; [fails] says why a read fails, by its number from 1. */
    private class MadeUpDrive(private val film: ByteArray, private val atOnce: Int = Int.MAX_VALUE, private val fails: (read: Int) -> Exception?) : Drive {
        val connections = AtomicInteger()
        val reads = AtomicInteger()
        val size = film.size.toLong()
        override fun open() { connections.incrementAndGet() }
        override fun film(path: String) = object : DriveFilm {
            private val connection = connections.get()
            override val size = this@MadeUpDrive.size
            override fun read(buffer: ByteArray, position: Long, count: Int): Int {
                check(connection == connections.get()) { "Read over an old connection" }
                fails(reads.incrementAndGet())?.let { throw it }
                val n = minOf(count, atOnce, film.size - position.toInt())
                film.copyInto(buffer, 0, position.toInt(), position.toInt() + n)
                return n
            }
            override fun close() = Unit
        }
        override fun close() = Unit
    }

    private fun fromTheDrive(drive: MadeUpDrive) = SmbProxyFile.open(context, drive, "Films/One.wmv", drive.size).also { opened += it }

    private fun gone() = SMBApiException(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND.value, SMB2MessageCommandCode.SMB2_READ, null)

    private fun <T> tookMs(block: () -> T): Long {
        val began = System.nanoTime()
        block()
        return (System.nanoTime() - began) / 1_000_000
    }

    @Test fun fromTheDriveItGoesOnAfterADrop() {
        val drive = MadeUpDrive(bytes) { if (it == 2) IOException("The line dropped") else if (it == 3) EOFException("The connection ended") else null }
        val file = fromTheDrive(drive)
        assertArrayEquals(bytes, everything(file.descriptor))
        assertNull(file.failure)
        assertEquals("one at the start, and one after each drop", 3, drive.connections.get())
    }

    @Test fun aFilmThatIsGoneIsSaidAtOnce() {
        val drive = MadeUpDrive(bytes) { if (it >= 2) gone() else null }
        val file = fromTheDrive(drive)
        val tookMs = tookMs { assertThrows(IOException::class.java) { everything(file.descriptor) } }
        assertEquals("This video is no longer on the drive. Refresh the library.", file.failure)
        assertEquals(1, drive.connections.get())
        assertTrue("without a wait: $tookMs ms", tookMs < 900)
    }

    /** Android itself may ask again for a piece that failed. When it comes then, nothing is wrong with the film. */
    @Test fun aReadThatWorksAfterAllLeavesNoFailure() {
        val file = fromTheDrive(MadeUpDrive(bytes) { if (it == 2) gone() else null })
        assertArrayEquals(bytes, everything(file.descriptor))
        assertNull(file.failure)
    }

    /** Another film is tapped, or the player closed, while a read waits for the line. */
    @Test fun leavingDoesNotWaitForTheLine() {
        val dropped = CountDownLatch(1)
        val drive = MadeUpDrive(bytes) { dropped.countDown(); IOException("The line dropped") }
        val file = fromTheDrive(drive)
        val over = CountDownLatch(1)
        thread(isDaemon = true) {
            runCatching { everything(file.descriptor) }
            over.countDown()
        }
        assertTrue(dropped.await(5, TimeUnit.SECONDS))
        Thread.sleep(100)
        assertEquals("the read waits for the line", 1L, over.count)
        file.giveUp()
        assertTrue(over.await(900, TimeUnit.MILLISECONDS))
        assertEquals("asked for once", 1, drive.reads.get())
    }

    /** The first piece comes; then the line drops, then only the front door answers, then the server is back. */
    @Test fun fromTheServerItGoesOnAfterADropAndARestart() {
        val asked = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            when (asked.incrementAndGet()) {
                2 -> throw EOFException("The connection ended")
                3 -> answer(chain.request(), 502, "", null)
                else -> {
                    val (from, to) = chain.request().header("Range")!!.removePrefix("bytes=").split("-").map { it.toInt() }
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(206).message("")
                        .body(bytes.copyOfRange(from, to + 1).toResponseBody()).build()
                }
            }
        }.build()
        val file = ServerProxyFile.open(context, client, "https://server.test/film".toHttpUrl(), bytes.size.toLong()).also { opened += it }
        assertArrayEquals(bytes, everything(file.descriptor))
        assertNull(file.failure)
    }

    @Test fun aRefusalOfTheServerIsSaidAtOnce() {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            answer(chain.request(), 404, """{"title":"Sample","status":404,"code":"not_found"}""", "application/problem+json")
        }.build()
        val file = ServerProxyFile.open(context, client, "https://server.test/film".toHttpUrl(), bytes.size.toLong()).also { opened += it }
        val tookMs = tookMs { assertThrows(IOException::class.java) { everything(file.descriptor) } }
        assertNotNull(file.failure)
        assertTrue("without a wait: $tookMs ms", tookMs < 900)
    }

    /** The real player for WMV films, with a film of 6 s: the place it is at after it has said that the film is over. */
    private fun playedToMs(file: SmbProxyFile): Long {
        val vlc = LibVLC(context, ArrayList(VLC_OPTIONS))
        val player = MediaPlayer(vlc)
        val over = CountDownLatch(1)
        try {
            player.setEventListener { event ->
                if (event.type == MediaPlayer.Event.EndReached || event.type == MediaPlayer.Event.EncounteredError) over.countDown()
            }
            Media(vlc, file.descriptor.fileDescriptor).apply { player.media = this; release() }
            player.play()
            assertTrue("it says that it is over", over.await(40, TimeUnit.SECONDS))
            Thread.sleep(500)
            return player.time
        } finally {
            player.setEventListener(null)
            file.giveUp()
            player.stop()
            player.release()
            vlc.release()
        }
    }

    private val wmv by lazy { InstrumentationRegistry.getInstrumentation().context.assets.open("sounds/Sample-three-sounds.wmv").use { it.readBytes() } }

    @Test fun aWmvFilmPlaysToItsEndOverADrop() {
        val file = fromTheDrive(MadeUpDrive(wmv, atOnce = 32 * 1024) { if (it == 4 || it == 5) IOException("The line dropped") else null })
        val end = playedToMs(file)
        assertTrue("nearly 6 s: $end", end > 5_000)
        assertNull(file.failure)
    }

    /**
     * VLC takes a read that failed for the end of the film: only the file knows better. It stays at the place where it stopped, which is
     * the one that is kept.
     */
    @Test fun aWmvFilmThatIsCutShortSaysWhy() {
        val began = System.nanoTime()
        val file = fromTheDrive(
            MadeUpDrive(wmv, atOnce = 32 * 1024) {
                if (it < 7) return@MadeUpDrive null
                Thread.sleep((3_000 - (System.nanoTime() - began) / 1_000_000).coerceAtLeast(0))
                gone()
            },
        )
        val end = playedToMs(file)
        assertTrue("in the middle: $end", end in 1_000..5_000)
        assertEquals("This video is no longer on the drive. Refresh the library.", file.failure)
    }

    private fun answer(request: okhttp3.Request, status: Int, body: String, type: String?): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("")
            .apply { if (type != null) header("Content-Type", type) }.body(body.toResponseBody(type?.toMediaType())).build()
}
