package com.deepak.videolibrary.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** A film's download that can be ended at once, and goes on later where it was (Phase 5D). Made-up bytes, sent slowly, no network. */
@OptIn(UnstableApi::class)
class StretchLineTest {
    private var size = 400_000L
    private var waitMs = 5L
    @Volatile private var broken = false

    /** What comes instead of an answer; null: the file. */
    @Volatile private var instead: (() -> Response.Builder)? = null

    /** From which byte the file was asked for, each time; how many bytes were sent in all. */
    private val asked = CopyOnWriteArrayList<Long>()
    private val sent = AtomicLong()

    private fun byteAt(place: Long) = (place * 31 + place / 256).toByte()

    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val from = chain.request().header("Range")?.removePrefix("bytes=")?.substringBefore('-')?.toLong() ?: 0L
        asked += from
        instead?.let { return@addInterceptor it().request(chain.request()).protocol(Protocol.HTTP_1_1).message("").body(ByteArray(0).toResponseBody()).build() }
        val slow = object : Source {
            private var at = from
            override fun read(sink: Buffer, byteCount: Long): Long {
                if (at >= size) return -1
                if (waitMs > 0) Thread.sleep(waitMs)
                if (chain.call().isCanceled()) throw IOException("Canceled")
                if (broken) throw IOException("The line is gone")
                val count = minOf(8_192L, byteCount, size - at)
                sink.write(ByteArray(count.toInt()) { byteAt(at + it) })
                at += count
                sent.addAndGet(count)
                return count
            }
            override fun timeout() = Timeout.NONE
            override fun close() = Unit
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (from > 0) 206 else 200).message("OK")
            .body(slow.buffer().asResponseBody(null, size - from)).build()
    }.build()

    private val meter = LineMeter()
    private val cuts = AtomicInteger()
    private var patienceMs = 30_000L
    private val line by lazy { StretchLine(client, meter, { cuts.incrementAndGet() }, patienceMs) }
    private val got = ByteArrayOutputStream()
    @Volatile private var ended: Throwable? = null

    /** Reads the whole file as the player's loader does, on a thread of its own. */
    private val reader = Thread {
        ended = runCatching {
            val data = line.createDataSource()
            data.open(DataSpec.Builder().setUri("https://server.test/film").build())
            val buffer = ByteArray(16_384)
            while (true) {
                val count = data.read(buffer, 0, buffer.size)
                if (count == C.RESULT_END_OF_INPUT) break
                synchronized(got) { got.write(buffer, 0, count) }
            }
            data.close()
        }.exceptionOrNull()
    }

    @After fun end() = reader.interrupt()

    private fun gotSoFar() = synchronized(got) { got.size() }
    private fun until(what: String, ms: Long = 5_000, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!done()) {
            check(System.currentTimeMillis() < end) { "Not in time: $what (got ${gotSoFar()}, asked $asked, ended $ended)" }
            Thread.sleep(5)
        }
    }

    private fun isWhole() {
        until("the end") { !reader.isAlive }
        assertEquals(null, ended)
        assertArrayEquals(ByteArray(size.toInt()) { byteAt(it.toLong()) }, got.toByteArray())
    }

    @Test fun holdingEndsTheTransfer() {
        reader.start()
        until("some of it") { gotSoFar() > 100_000 }
        line.hold()
        Thread.sleep(100)
        val then = sent.get()
        Thread.sleep(300)
        assertEquals("not one byte more", then, sent.get())
        assertTrue("and it doesn't fail", reader.isAlive)
    }

    @Test fun aHeldReadWaitsAndGoesOnWhereItWas() {
        reader.start()
        until("some of it") { gotSoFar() > 100_000 }
        line.hold()
        Thread.sleep(300)
        val then = gotSoFar()
        line.letGo()
        isWhole()
        assertEquals(listOf(0L, then.toLong()), asked)
    }

    @Test fun heldAndLetGoAtOnceIsNoError() {
        reader.start()
        until("some of it") { gotSoFar() > 50_000 }
        repeat(3) { line.hold(); line.letGo(); Thread.sleep(40) }
        isWhole()
    }

    /** What the server has sent ahead would come in all the same, and on a slow line all else would wait behind it. */
    @Test fun aHeldDownloadGivesUpItsConnection() {
        reader.start()
        until("some of it") { gotSoFar() > 100_000 }
        assertEquals(0, cuts.get())
        line.hold()
        until("its connection is closed") { cuts.get() == 1 }
        line.letGo()
        isWhole()
        assertEquals("not at its end", 1, cuts.get())
    }

    /** A jump, or the film's end: what is asked for next has no new connection to wait for, which a device's key takes its time to sign. */
    @Test fun aDownloadThatIsLeftKeepsItsConnection() {
        size = 8L shl 20
        waitMs = 0
        val data = line.createDataSource()
        data.open(DataSpec.Builder().setUri("https://server.test/film").build())
        val buffer = ByteArray(16_384)
        var read = 0
        while (read < 3_000_000) read += data.read(buffer, 0, buffer.size)
        data.close()
        reader.start()
        isWhole()
        assertEquals(0, cuts.get())
    }

    @Test fun aHeldOpenWaitsToo() {
        line.hold()
        reader.start()
        Thread.sleep(300)
        assertEquals("nothing is asked for", 0, asked.size)
        line.letGo()
        isWhole()
    }

    /** The player leaves the film: it interrupts its loader. */
    @Test fun leavingEndsAHeldRead() {
        reader.start()
        until("some of it") { gotSoFar() > 50_000 }
        line.hold()
        Thread.sleep(100)
        reader.interrupt()
        until("the end", 1_000) { !reader.isAlive }
        assertTrue("$ended", ended is InterruptedIOException)
    }

    /** The same in the very moment of the hold, before the server has answered: the interruption is not taken for the end that [StretchLine.hold] gave. */
    @Test fun leavingWhileItIsBeingHeldEndsTheLoader() {
        val isAsked = CountDownLatch(1)
        val silent = Call.Factory { request ->
            object : Call by client.newCall(request) {
                override fun enqueue(responseCallback: Callback) = isAsked.countDown()
                override fun cancel() = Unit
            }
        }
        val line = StretchLine(silent, meter)
        val loader = Thread { ended = runCatching { line.createDataSource().open(DataSpec.Builder().setUri("https://server.test/film").build()) }.exceptionOrNull() }
        loader.start()
        isAsked.await()
        line.hold()
        loader.interrupt()
        loader.join(1_000)
        val waitsForEver = loader.isAlive
        loader.interrupt()
        assertFalse(waitsForEver)
        assertNotNull(ended)
    }

    /**
     * A tunnel: Auto has ended a download that hung, and got no answer. Left alone it would have hung on for up to 30 s before the player counted
     * a failure, and at the fourth of them there is an error on the screen.
     */
    @Test fun aDownloadThatWasEndedWaitsForTheLine() {
        reader.start()
        until("some of it") { gotSoFar() > 100_000 }
        line.hold()
        instead = { throw SocketTimeoutException("no connection") }
        line.letGo()
        until("it has tried more than once") { asked.size >= 4 }
        assertTrue("$ended", reader.isAlive)
        instead = null
        isWhole()
    }

    @Test fun butNotForEver() {
        patienceMs = 1_500
        reader.start()
        until("some of it") { gotSoFar() > 100_000 }
        line.hold()
        instead = { throw SocketTimeoutException("no connection") }
        Thread.sleep(2_000)
        val letGoAt = System.currentTimeMillis()
        line.letGo()
        until("the end") { !reader.isAlive }
        val ms = System.currentTimeMillis() - letGoAt
        assertTrue("from when it was let go: $ms ms", ms in 1_500..3_500)
        assertTrue("$ended", ended is IOException)
    }

    /** The server is there, and says no. */
    @Test fun anAnswerAfterAHoldIsAnErrorAtOnce() {
        reader.start()
        until("some of it") { gotSoFar() > 100_000 }
        line.hold()
        instead = { Response.Builder().code(404) }
        line.letGo()
        until("the end", 1_000) { !reader.isAlive }
        assertTrue("$ended", ended is HttpDataSource.InvalidResponseCodeException)
    }

    @Test fun leavingEndsTheWaitForTheLine() {
        reader.start()
        until("some of it") { gotSoFar() > 100_000 }
        line.hold()
        instead = { throw SocketTimeoutException("no connection") }
        line.letGo()
        until("it waits") { asked.size >= 2 }
        Thread.sleep(100)
        reader.interrupt()
        until("the end", 500) { !reader.isAlive }
        assertTrue("$ended", ended is InterruptedIOException)
    }

    @Test fun anErrorWithoutAHoldStaysAnError() {
        reader.start()
        until("some of it") { gotSoFar() > 50_000 }
        broken = true
        until("the end") { !reader.isAlive }
        assertTrue("$ended", ended is IOException && ended !is InterruptedIOException)
    }

    @Test fun theLineIsMeasured() {
        size = 14L shl 20
        waitMs = 0
        reader.start()
        until("the end", 15_000) { !reader.isAlive }
        assertNotNull(meter.bps)
    }
}
