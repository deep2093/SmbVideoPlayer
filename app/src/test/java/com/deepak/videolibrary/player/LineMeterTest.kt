package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MS = 1_000_000L
private const val MIB = 1 shl 20

/** How fast the line is, and how fast the loaded part of a film grows (Phase 5D, D-168). */
class LineMeterTest {
    private val meter = LineMeter { nowNs }
    private var nowNs = 0L

    /** [transfer] reads for [seconds] on a line of [mbit] Mbit/s: each read waits for what comes in within 10 ms. */
    private fun comesIn(transfer: LineMeter.Transfer, mbit: Double, seconds: Double) = repeat((seconds * 100).toInt()) {
        transfer.read((mbit * 1_000_000 / 8 / 100).toInt(), nowNs, nowNs + 10 * MS)
        nowNs += 10 * MS
    }

    /** [bytes] that lay ready: no read waits. */
    private fun liesReady(transfer: LineMeter.Transfer, bytes: Int) = repeat(bytes / 65_536) { transfer.read(65_536, nowNs, nowNs) }

    private fun mbit() = meter.bps?.let { it / 1_000_000.0 }

    @Test fun itReadsTheLine() {
        comesIn(meter.Transfer(), 12.5, 10.0)
        assertEquals(12.5, mbit()!!, 0.1)
    }

    /** Between two reads the film is taken apart, or the player has enough: that says nothing about the line. */
    @Test fun onlyTheTimeSpentWaitingCounts() {
        val transfer = meter.Transfer()
        repeat(1_000) {
            comesIn(transfer, 6.0, 0.01)
            nowNs += 30 * MS
        }
        assertEquals(6.0, mbit()!!, 0.1)
    }

    /** A connection starts slowly. */
    @Test fun theFirstMebibyteOfATransferIsLeftOut() {
        repeat(8) {
            val transfer = meter.Transfer()
            comesIn(transfer, 1.0, MIB * 8 / 1_000_000.0)
            comesIn(transfer, 20.0, 1.2)
        }
        assertEquals(20.0, mbit()!!, 0.5)
    }

    @Test fun nothingBeforeThreeReadings() {
        val transfer = meter.Transfer()
        comesIn(transfer, 10.0, 0.9 + 2.0)
        assertNull(meter.bps)
        comesIn(transfer, 10.0, 1.2)
        assertEquals(10.0, mbit()!!, 0.1)
    }

    /** On a very fast line a second of waiting takes minutes of film. */
    @Test fun aVeryFastLineIsKnownSoon() {
        val transfer = meter.Transfer()
        comesIn(transfer, 800.0, 0.2)
        assertEquals(800.0, mbit()!!, 1.0)
    }

    /** While the player had enough, the network took in more by itself; read at once, it would look like a very fast line. */
    @Test fun whatCameInDuringAPauseDoesNotCount() {
        val transfer = meter.Transfer()
        comesIn(transfer, 6.0, 5.0)
        nowNs += 15_000 * MS
        liesReady(transfer, 16 * MIB)
        assertEquals(6.0, mbit()!!, 0.1)
        comesIn(transfer, 6.0, 6.0)
        assertEquals(6.0, mbit()!!, 0.1)
    }

    /**
     * With its memory full the player loads in sips, and the network has the next one ready each time (a film of 40 Mbit/s on a line of
     * 100, seen on the emulator: read as thousands of Mbit/s). When the line drops, that is used up and the reads begin to wait.
     */
    @Test fun sipsOfAPlayerThatIsFullDoNotCount() {
        val transfer = meter.Transfer()
        comesIn(transfer, 60.0, 5.0)
        repeat(40) {
            nowNs += 250 * MS
            liesReady(transfer, MIB)
        }
        assertEquals(60.0, mbit()!!, 0.1)
        // One reading is half from before.
        comesIn(transfer, 12.0, 4.3)
        assertEquals(12.0, mbit()!!, 0.1)
    }

    /** A phone with much to do takes a break now and then: on a slow line next to nothing can lie ready after it. */
    @Test fun aShortBreakOfTheReaderCostsNoReading() {
        val transfer = meter.Transfer()
        repeat(6) {
            comesIn(transfer, 6.0, 1.0)
            nowNs += 60 * MS
        }
        assertEquals(6.0, mbit()!!, 0.1)
    }

    /** The middle one of the last five. */
    @Test fun aBurstDoesNotCount() {
        val transfer = meter.Transfer()
        comesIn(transfer, 6.0, 7.0)
        liesReady(transfer, 4 * MIB)
        assertEquals(6.0, mbit()!!, 0.1)
    }

    @Test fun aNewSpeedIsSeenAfterThreeReadings() {
        val transfer = meter.Transfer()
        comesIn(transfer, 30.0, 20.0)
        comesIn(transfer, 6.0, 4.0)
        assertEquals(6.0, mbit()!!, 0.1)
    }

    @Test fun whatWasKnownBeforeADeadLineIsForgotten() {
        val transfer = meter.Transfer()
        comesIn(transfer, 30.0, 10.0)
        meter.forget()
        assertNull(meter.bps)
        comesIn(transfer, 6.0, 3.1)
        assertEquals(6.0, mbit()!!, 0.1)
    }

    /** As long as the kit keeps a speed: a film paused over night, or the next one, starts with no idea of the line. */
    @Test fun aReadingIsOldAfterTenMinutes() {
        val transfer = meter.Transfer()
        comesIn(transfer, 30.0, 10.0)
        nowNs += 599_000 * MS
        assertEquals(30.0, mbit()!!, 0.1)
        nowNs += 1_000 * MS
        assertNull(meter.bps)
        // The line is judged by what comes in now alone.
        comesIn(transfer, 6.0, 3.3)
        assertEquals(6.0, mbit()!!, 0.1)
    }

    private val growth = Growth()

    /** Looks once a second from [from] to [to]; [grows] is how much film each second brings. */
    private fun watch(from: Int, to: Int, start: Double, grows: Double, speed: Float = 1f, loading: Boolean = true): Float? =
        (from..to).map { growth.look(it * 1_000L, ((start + (it - from) * grows) * 1_000).toLong(), loading, speed) }.last()

    /** A big film has little more than ten seconds loaded, so it can't be watched for as long as that before anything is done. */
    @Test fun growthNeedsFiveSecondsWithoutABreak() {
        assertNull(watch(0, 4, 30.0, 0.5))
        assertEquals(0.5f, watch(5, 5, 32.5, 0.0)!!, 0.01f)
        assertNull("enough for now", watch(6, 6, 33.0, 0.0, loading = false))
        assertNull(watch(7, 11, 33.0, 0.5))
        assertEquals(0.5f, watch(12, 12, 35.5, 0.0)!!, 0.01f)
    }

    /** A finger held down plays the film faster for a moment: the seconds before were played at another speed. */
    @Test fun anotherSpeedIsLookedAtAnew() {
        assertEquals(1.5f, watch(0, 10, 30.0, 1.5)!!, 0.01f)
        assertNull(watch(11, 12, 46.5, 1.5, speed = 2f))
        assertNull("nor right after it", watch(13, 17, 49.5, 1.5))
        assertEquals(1.5f, watch(18, 18, 57.0, 0.0)!!, 0.01f)
    }

    /** At 1.5 times the speed 15 s of film are played in 10 s. */
    @Test fun growthCountsAgainstThePlayingSpeed() = assertEquals(1f, watch(0, 10, 30.0, 1.5, speed = 1.5f)!!, 0.01f)

    @Test fun growthIsThatOfTheLastTenSeconds() {
        watch(0, 20, 30.0, 2.0)
        assertEquals(0.4f, watch(21, 31, 70.4, 0.4)!!, 0.05f)
    }

    /** A change or a jump back: the loaded part is shorter than before. */
    @Test fun aShorterLoadedPartStartsItAnew() {
        watch(0, 15, 30.0, 1.0)
        assertNull(watch(16, 20, 40.0, 0.5))
        assertEquals(0.5f, watch(21, 21, 42.5, 0.0)!!, 0.01f)
    }

    @Test fun aGoodLineIsGoneAfterThreeLooksWithoutAnything() {
        watch(0, 15, 30.0, 1.5)
        watch(16, 17, 52.5, 0.0)
        assertFalse(growth.stoodStill)
        assertNull("a line that is dead has no speed", watch(18, 18, 52.5, 0.0))
        assertTrue(growth.stoodStill)
        assertNull("and is judged anew", watch(19, 22, 53.0, 0.5))
        assertFalse(growth.stoodStill)
    }

    @Test fun aLineThatWasNotKnownYetIsGoneToo() {
        watch(0, 3, 30.0, 0.5)
        assertNull(watch(4, 6, 31.5, 0.0))
        assertTrue(growth.stoodStill)
    }

    /** The first check on a phone: a slow line on which nothing came in for 13 s. It was forgotten, and Auto asked 14 s too late. */
    @Test fun aSlowLineThatHangsStaysASlowLine() {
        watch(0, 11, 30.9, 0.12)
        for (second in 12..24) {
            assertTrue("after $second s", watch(second, second, 32.22, 0.0)!! < 0.13f)
            assertFalse(growth.stoodStill)
        }
        assertEquals("a good line shows within a few seconds", 1.2f, watch(25, 28, 35.22, 3.0)!!, 0.01f)
        assertNull("and when that is gone, it is gone", watch(29, 31, 44.22, 0.0))
        assertTrue(growth.stoodStill)
    }

    @Test fun enoughLoadedIsNoStandstill() {
        watch(0, 15, 30.0, 0.5)
        watch(16, 40, 37.5, 0.0, loading = false)
        assertFalse(growth.stoodStill)
    }
}
