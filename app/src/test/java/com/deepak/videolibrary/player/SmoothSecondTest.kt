package com.deepak.videolibrary.player

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The line a second about what "60" does: what is written is what a reader gets back. The film test reads the same line. */
class SmoothSecondTest {
    private val second = SmoothSecond(
        ms = 1001, state = 3, playing = true, speed = 1f, posS = 1288.4,
        shown = 60, engineOut = 60, newPictures = 48, inputs = 24, dropped = 0, waiting = 3, slowestMs = 11.5,
        level = 3, cap = 3, width = 2560, height = 1280, backend = "OpenCL",
    )
    private val written = "Smooth60 sec v=1 ms=1001 state=3 playing=1 speed=1.00 pos=1288.4 shown=60 engineOut=60 newPictures=48 " +
        "inputs=24 dropped=0 waiting=3 slowest=11.5 level=3 cap=3 size=2560x1280 backend=OpenCL"

    @Test fun theLineIsWrittenAsAgreed() = assertEquals(written, second.line())

    @Test fun aWrittenLineIsReadBackIntoItsNumbers() = assertEquals(second, SmoothSecond.parse(second.line()))

    @Test fun itIsFoundInsideALineOfAndroidsLog() =
        assertEquals(second, SmoothSecond.parse("      1766581234.123  4711  4790 I NativeSvp: $written"))

    /** Later rows add keys, and an older reader has to live with them. */
    @Test fun aKeyItDoesNotKnowIsSkipped() = assertEquals(second, SmoothSecond.parse("$written someday=7 other=x"))

    @Test fun aMissingKeyIsNoError() =
        assertEquals(second.copy(waiting = 0, cap = 0), SmoothSecond.parse(written.replace(" waiting=3", "").replace(" cap=3", "")))

    @Test fun aPausedFilmWithoutAnEngineIsWrittenToo() {
        val idle = second.copy(playing = false, speed = 0.5f, width = 0, height = 0, backend = "-")
        assertEquals(idle, SmoothSecond.parse(idle.line()))
    }

    @Test fun otherLinesAreNoSecond() {
        assertNull(SmoothSecond.parse("Stream 2560x1280 source=24000/1001 output=60 analysis=half backend=OpenCL threads=4 ahead=2 outputs=3"))
        assertNull(SmoothSecond.parse("Smooth60 open v=1 ms=412 size=2560x1280"))
        assertNull(SmoothSecond.parse(""))
    }

    /** A device set to a language that writes 1,5 must not change the line. */
    @Test fun aDecimalPointIsAlwaysADot() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try { assertEquals(written, second.line()) } finally { Locale.setDefault(before) }
    }

    /** Media3 starts its counters anew with a new decoder: the count since then is what was thrown away. */
    @Test fun aCounterThatStartedAnewCountsFromNought() {
        assertEquals(4, SmoothLog.since(before = 10, now = 14))
        assertEquals(0, SmoothLog.since(before = 10, now = 10))
        assertEquals(3, SmoothLog.since(before = 10, now = 3))
    }
}
