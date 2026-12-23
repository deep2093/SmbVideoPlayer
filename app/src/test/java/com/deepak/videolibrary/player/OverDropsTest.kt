package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Reads that go on after a drop (D-175). A second is a millisecond here, unless the test waits on purpose. */
class OverDropsTest {
    private var reads = 0
    private var connections = 0

    private fun drops(secondMs: Long = 1, reconnect: () -> Unit = {}) =
        OverDrops({ it is FileNotFoundException }, { connections++; reconnect() }, secondMs)

    /** Fails [times] times, then gives the bytes. */
    private fun failsFirst(times: Int, why: () -> Exception = { IOException("The line dropped") }): () -> String = {
        reads++
        if (reads <= times) throw why()
        "bytes"
    }

    @Test fun withoutADropNothingIsNew() {
        assertEquals("bytes", drops().read(failsFirst(0)))
        assertEquals(1, reads)
        assertEquals(0, connections)
    }

    @Test fun theSameBytesAreReadOverANewConnection() {
        assertEquals("bytes", drops().read(failsFirst(3)))
        assertEquals(4, reads)
        assertEquals("a new one each time", 3, connections)
    }

    @Test fun afterFourMoreTriesItIsOver() {
        val drops = drops()
        assertThrows(IOException::class.java) { drops.read(failsFirst(99)) }
        assertEquals(5, reads)
        reads = 0
        assertEquals("the next read has its own four", "bytes", drops.read(failsFirst(4)))
    }

    @Test fun aReasonThatStaysEndsItAtOnce() {
        assertThrows(FileNotFoundException::class.java) { drops(secondMs = 60_000).read(failsFirst(1) { FileNotFoundException() }) }
        assertEquals(1, reads)
    }

    @Test fun aConnectionThatFailsCountsAsATry() {
        assertEquals("bytes", drops { if (connections <= 2) throw IOException("Not back yet") }.read(failsFirst(1)))
        assertEquals(3, connections)
        assertEquals("only over a connection", 2, reads)
        assertThrows(FileNotFoundException::class.java) {
            reads = 0
            drops { throw FileNotFoundException() }.read(failsFirst(1))
        }
        assertEquals("the film is gone: no more tries", 4, connections)
    }

    @Test fun theWaitsGrow() {
        val began = System.nanoTime()
        assertThrows(IOException::class.java) { drops(secondMs = 20).read(failsFirst(99)) }
        val tookMs = (System.nanoTime() - began) / 1_000_000
        assertTrue("1, 2, 3 and 4 of 20 ms: $tookMs", tookMs in 200..2_000)
    }

    @Test fun givingUpEndsAWaitAtOnce() {
        val drops = drops(secondMs = 60_000)
        val failed = CountDownLatch(1)
        val over = CountDownLatch(1)
        thread(isDaemon = true) {
            runCatching { drops.read { failed.countDown(); throw IOException("The line dropped") } }
            over.countDown()
        }
        assertTrue(failed.await(5, TimeUnit.SECONDS))
        Thread.sleep(50)
        assertEquals("it waits for the line", 1, over.count)
        drops.giveUp()
        assertTrue("the wait is over", over.await(5, TimeUnit.SECONDS))
        assertThrows(IOException::class.java) { drops.read(failsFirst(0)) }
        assertEquals("nothing is asked for any more: it could wait for the line again", 0, reads)
        assertEquals(0, connections)
    }
}
