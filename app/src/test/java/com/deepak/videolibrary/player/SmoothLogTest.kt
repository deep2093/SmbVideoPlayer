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

    @Test fun theSustainedModesLineSaysWhatTheDeviceHasWhatIsAskedAndWhatIsOn() {
        assertEquals("Smooth60 sustain v=1 can=1 asked=1 on=1", SmoothLog.sustain(can = true, asked = true, on = true))
        assertEquals("Smooth60 sustain v=1 can=0 asked=1 on=0", SmoothLog.sustain(can = false, asked = true, on = false))
        assertEquals("Smooth60 sustain v=1 can=1 asked=0 on=0", SmoothLog.sustain(can = true, asked = false, on = false))
    }

    /** The engine's own words are no pairs: they follow the kind as they are. */
    @Test fun whatTheEngineSaysIsALineOfItsOwnKind() {
        val line = SmoothLog.engineLine("open-svpflow: GPU render failed, using the CPU render")
        assertEquals("Smooth60 engine open-svpflow: GPU render failed, using the CPU render", line)
        assertEquals("open-svpflow: GPU render failed, using the CPU render", SmoothLog.engineWords("12-24 23:10:01.123 I NativeSvp: $line"))
        assertNull(SmoothLog.engineWords("Smooth60 sec v=1 ms=1000"))
    }

    private val level = LevelNote()

    @Test fun theFirstLevelSeenIsNoChange() = assertNull(level.seen(3))

    @Test fun aLevelThatStaysIsNoLine() {
        level.seen(3)
        assertNull(level.seen(3))
    }

    @Test fun aChangeOfLevelIsALineWithItsReason() {
        level.seen(3)
        level.because("slow")
        assertEquals("Smooth60 level v=1 from=3 to=2 why=slow", level.seen(2))
        assertNull(level.seen(2))
    }

    /** A limit that changed without the level in use changing says nothing, and its reason isn't kept for a later change. */
    @Test fun aReasonWithoutAChangeIsForgotten() {
        level.seen(1)
        level.because("heat")
        assertNull(level.seen(1))
        assertEquals("Smooth60 level v=1 from=1 to=2 why=other", level.seen(2))
    }

    /** Why smoothing stopped for a film, as one word: the error's own text could hold anything, so it is never written. */
    @Test fun aFailureIsNamedByItsKind() {
        assertEquals("rate", SmoothLog.failureKind("VideoFrameProcessingException | Unsupported source frame rate"))
        assertEquals("oneframe", SmoothLog.failureKind("Native smoothing requires two decoded frames"))
        assertEquals("stuck", SmoothLog.failureKind(STUCK_MESSAGE))
        assertEquals("textures", SmoothLog.failureKind("x | Textures are all in use. Please release in-use textures before calling getNextTexture"))
        assertEquals("sdr", SmoothLog.failureKind("Native interpolation currently supports SDR only"))
        assertEquals("nolibs", SmoothLog.failureKind("Native interpolation libraries are unavailable"))
        assertEquals("error", SmoothLog.failureKind("something about /a/film name.mkv"))
        assertEquals("error", SmoothLog.failureKind(""))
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
