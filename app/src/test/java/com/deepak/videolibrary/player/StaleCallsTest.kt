package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Counts what the smoothing's worker does towards Media3 between the moment Media3 begins a jump and the smoothing's
 * own flush. Media3 empties its stages one by one in that time, and a picture handed over then is a stale one. This
 * only counts and holds nothing back.
 */
class StaleCallsTest {
    private var nowNs = 0L
    private val stale = StaleCalls { nowNs }
    private fun atMs(ms: Double) { nowNs = (ms * 1_000_000).toLong() }

    @Test fun withoutAJumpNothingIsCounted() {
        stale.handing(); stale.asking()
        assertNull(stale.close(run = 7, flushStartNs = 0))
    }

    /** Every jump gets its line, so that no line can't be taken for a count of nought. */
    @Test fun aJumpInWhichTheWorkerDidNothingIsWrittenWithNoughts() {
        stale.jumpComes()
        assertEquals("Smooth60 stale v=1 run=7 handed=0 handedAgoMs=- asked=0 askedAgoMs=-", stale.close(run = 7, flushStartNs = 5_000_000))
    }

    @Test fun aJumpIsWrittenOnce() {
        stale.jumpComes()
        stale.close(run = 7, flushStartNs = 0)
        assertNull(stale.close(run = 0, flushStartNs = 0)) // the renderer's own closing, after the smoothing's flush
    }

    /** The line says how many pictures were handed over, and how long before the smoothing's flush began the last one was. */
    @Test fun aPictureHandedOverDuringAJumpIsWrittenDown() {
        atMs(100.0); stale.jumpComes()
        atMs(104.6); stale.handing()
        assertEquals("Smooth60 stale v=1 run=7 handed=1 handedAgoMs=0.4 asked=0 askedAgoMs=-", stale.close(run = 7, flushStartNs = 105_000_000))
    }

    @Test fun askingForAFilmPictureIsCountedByItself() {
        atMs(100.0); stale.jumpComes()
        atMs(101.0); stale.asking()
        atMs(103.0); stale.asking()
        assertEquals("Smooth60 stale v=1 run=7 handed=0 handedAgoMs=- asked=2 askedAgoMs=2.0", stale.close(run = 7, flushStartNs = 105_000_000))
    }

    /** The worker runs on until the flush has stopped it: what it hands over after the flush began counts, with a time below nought. */
    @Test fun aPictureHandedOverAfterTheFlushBeganHasATimeBelowNought() {
        atMs(100.0); stale.jumpComes()
        atMs(107.5); stale.handing()
        assertEquals("Smooth60 stale v=1 run=7 handed=1 handedAgoMs=-2.5 asked=0 askedAgoMs=-", stale.close(run = 7, flushStartNs = 105_000_000))
    }

    @Test fun theFlushEndsTheCounting() {
        stale.jumpComes(); stale.handing()
        stale.close(run = 7, flushStartNs = 0)
        stale.handing(); stale.asking() // the new stream's pictures: not stale
        assertNull(stale.close(run = 8, flushStartNs = 0))
    }

    @Test fun theNextJumpStartsFromNought() {
        stale.jumpComes(); stale.handing(); stale.handing()
        stale.close(run = 7, flushStartNs = 0)
        atMs(500.0); stale.jumpComes()
        atMs(501.0); stale.handing()
        assertEquals("Smooth60 stale v=1 run=8 handed=1 handedAgoMs=1.0 asked=0 askedAgoMs=-", stale.close(run = 8, flushStartNs = 502_000_000))
    }

    @Test fun jumpsAreCounted() {
        assertEquals(0, stale.jumps)
        stale.jumpComes(); stale.jumpComes()
        assertEquals(2, stale.jumps)
    }
}
