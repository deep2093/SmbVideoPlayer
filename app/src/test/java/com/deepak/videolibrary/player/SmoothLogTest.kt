package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The lines the smoothing writes when something happens once: the engine opens, gives its first picture, closes. */
class SmoothLogTest {
    @Test fun aLineIsItsKindAndItsPairs() = assertEquals(
        "Smooth60 open v=1 ms=412.5 size=2560x1280 backend=OpenCL threads=4 hdr=1",
        SmoothLog.line("open", "ms" to SmoothLog.msOf(412_500_000), "size" to "2560x1280", "backend" to "OpenCL", "threads" to 4, "hdr" to 1),
    )

    @Test fun itIsReadBackIntoItsPairs() {
        val line = SmoothLog.line("close", "ms" to SmoothLog.msOf(97_000_000), "stuck" to 0, "why" to "flush")
        assertEquals(mapOf("v" to "1", "ms" to "97.0", "stuck" to "0", "why" to "flush"), SmoothLog.pairs("12-24 23:10:01.123 I NativeSvp: $line", "close"))
        assertNull(SmoothLog.pairs(line, "open"))
    }

    /** A value never holds a space, or the reader would cut it in two. */
    @Test fun aSpaceInsideAValueBecomesALine() =
        assertEquals("Smooth60 open v=1 chip=Mali-G715_r1p2", SmoothLog.line("open", "chip" to "Mali-G715 r1p2"))

    @Test fun nanosecondsAreWrittenAsMillisecondsWithOneDecimal() {
        assertEquals("0.0", SmoothLog.msOf(0))
        assertEquals("16.7", SmoothLog.msOf(16_700_000))
        assertEquals("1500.0", SmoothLog.msOf(1_500_000_000))
    }

    /** The engine's own words are no pairs: they follow the kind as they are. */
    @Test fun whatTheEngineSaysIsALineOfItsOwnKind() {
        val line = SmoothLog.engineLine("open-svpflow: GPU render failed, using the CPU render")
        assertEquals("Smooth60 engine open-svpflow: GPU render failed, using the CPU render", line)
        assertEquals("open-svpflow: GPU render failed, using the CPU render", SmoothLog.engineWords("12-24 23:10:01.123 I NativeSvp: $line"))
        assertNull(SmoothLog.engineWords("Smooth60 sec v=1 ms=1000"))
    }

    private val notes = SmoothNotes(keep = 3)

    @Test fun whatWasNotedIsTakenOnceInItsOrder() {
        notes.add("one"); notes.add("two")
        assertEquals(listOf("one", "two"), notes.take())
        assertEquals(emptyList<String>(), notes.take())
    }

    /** Nobody may be reading: the newest are kept, and how many were said at all is still known. */
    @Test fun withoutAReaderOnlyTheNewestAreKept() {
        for (n in 1..10) notes.add("note $n")
        assertEquals(10, notes.said)
        assertEquals(listOf("note 8", "note 9", "note 10"), notes.take())
        assertEquals(10, notes.said)
    }
}
