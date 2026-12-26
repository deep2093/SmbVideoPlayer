package com.deepak.videolibrary.player

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The line a second about what "60" does: what is written is what a reader gets back. The film test reads the same line. */
class SmoothSecondTest {
    private val second = SmoothSecond(
        ms = 1001, run = 7, state = 3, playing = true, speed = 1f, posS = 1288.4,
        shown = 60, engineOut = 60, newPictures = 48, inputs = 24, dropped = 0, waiting = 3,
        level = 3, cap = 3, width = 2560, height = 1280, backend = "OpenCL",
        late = LateSecond(looks = 97, lookMinUs = 38_200, pics = 60, picMinUs = -1_500, picMedUs = 46_000, late8 = 2, late25 = 1, forced = 1),
        steps = StepSecond(listOf(StepTime(4_200, 98_000), StepTime(1_100, 24_000), StepTime(11_000, 610_500), StepTime(5_100, 290_000), StepTime(300, 2_000))),
        engineMsgs = 1, otherMsgs = 4,
        heat = 1, headroom = 0.62f, rssMb = 612, nativeMb = 410,
        availMb = 5120, cpuMhz = "1800,1800,2850,3200", gpuMhz = "-", asks = true, newInputs = 23, skipped = 7, lateWithout = 31, wantSame = 2, wantGaps = 3, aimMs = "7.9",
        fences = FenceSecond(late = 59, waitedUs = 301_200),
    )
    private val written = "Smooth60 sec v=1 ms=1001 run=7 state=3 playing=1 speed=1.00 pos=1288.4 shown=60 engineOut=60 newPictures=48 " +
        "inputs=24 dropped=0 waiting=3 level=3 cap=3 size=2560x1280 backend=OpenCL " +
        "looks=97 lookMin=38.2 pics=60 picMin=-1.5 picMed=46.0 late8=2 late25=1 forced=1 " +
        "readMax=4.2 readSum=98.0 pushMax=1.1 pushSum=24.0 renderMax=11.0 renderSum=610.5 drawMax=5.1 drawSum=290.0 waitMax=0.3 waitSum=2.0 " +
        "engineMsgs=1 otherMsgs=4 heat=1 headroom=0.62 rssMb=612 nativeMb=410 availMb=5120 cpuMhz=1800,1800,2850,3200 gpuMhz=- asks=1 newInputs=23 skipped=7 lateWithout=31 wantSame=2 wantGaps=3 aim=7.9 fenceLate=59 fenceWait=301.2"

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

    /** At a pause Media3 judges nothing: the line says so with a dash, not with a nought that would read as "on time". */
    @Test fun nothingJudgedIsADash() {
        val quiet = second.copy(late = LateSecond())
        assertEquals(true, " looks=0 lookMin=- pics=0 picMin=- picMed=- late8=0 late25=0 forced=0 " in quiet.line())
        assertEquals(quiet, SmoothSecond.parse(quiet.line()))
    }

    /** A line of the first row's kind, without the lateness: nothing judged. */
    @Test fun aLineWithoutLatenessIsReadAsNothingJudged() =
        assertEquals(
            second.copy(late = LateSecond(), steps = StepSecond(), engineMsgs = 0, otherMsgs = 0, heat = 0, headroom = null, rssMb = 0, nativeMb = 0, availMb = 0, cpuMhz = "-", gpuMhz = "-", asks = false, newInputs = 0, skipped = 0, lateWithout = 0, wantSame = 0, wantGaps = 0, aimMs = "-", fences = FenceSecond()),
            SmoothSecond.parse(written.substringBefore(" looks=")),
        )

    /** Not every device gives a heat forecast, and Android gives none when asked too often: a dash, not a nought. */
    @Test fun noHeatForecastIsADash() {
        val without = second.copy(headroom = null)
        assertEquals(true, " headroom=- " in without.line())
        assertEquals(without, SmoothSecond.parse(without.line()))
        assertNull(SmoothLog.forecast(Float.NaN))
        assertEquals(0.62f, SmoothLog.forecast(0.62f))
    }

    /** Whether the smoothing has asked Media3 for a film picture and none has come yet: after a jump that tells on which side a wait lies. */
    @Test fun aLineSaysWhetherTheSmoothingWaitsForAFilmPicture() {
        assertEquals(true, " asks=1 " in second.line())
        assertEquals(true, " asks=0 " in second.copy(asks = false).line())
        assertEquals(second.copy(asks = false), SmoothSecond.parse(second.copy(asks = false).line()))
    }

    /** How many of the film's own pictures differed from the one before: tells a film that stands still from smoothing that repeats. */
    @Test fun aLineSaysHowManyOfTheFilmsOwnPicturesWereNew() {
        assertEquals(true, " newInputs=23 " in second.line())
        assertEquals(second, SmoothSecond.parse(second.line()))
        assertEquals(0, SmoothSecond.parse(second.line().substringBefore(" newInputs="))?.newInputs)
    }

    /** The outputs the worker left out in this second because their time had passed: no work was done for them. */
    @Test fun aLineSaysHowManyOutputsWereLeftOut() {
        assertEquals(true, " skipped=7 lateWithout=31" in second.line())
        assertEquals(second, SmoothSecond.parse(second.line()))
        // A line of a build that left nothing out has no such word: none were.
        assertEquals(0, SmoothSecond.parse(second.line().substringBefore(" skipped="))?.skipped)
    }

    /** How fast each processor core runs now, as Linux tells an app: a number in kHz for each core; a core it won't tell is a dash. */
    @Test fun theProcessorsClocksAreWrittenInMhz() {
        assertEquals("1800,2850,-,3200", SmoothLog.mhz(listOf("1800000\n", "2850000", null, " 3200000 ")))
        assertEquals("-", SmoothLog.mhz(emptyList()))
        assertEquals("-", SmoothLog.mhz(listOf(null, "not a number")))
    }

    /** The graphics chip's clock comes in Hz on some devices and in kHz or MHz on others. */
    @Test fun aClockInAnyUnitIsMhz() {
        assertEquals("850", SmoothLog.mhz(listOf("850000000")))
        assertEquals("850", SmoothLog.mhz(listOf("850000")))
        assertEquals("850", SmoothLog.mhz(listOf("850")))
    }

    /** The device's free memory, from Linux's own table. */
    @Test fun theDevicesFreeMemoryIsReadFromLinuxsTable() {
        assertEquals(5120, SmoothLog.availMb("MemTotal:       11534336 kB\nMemFree:          204800 kB\nMemAvailable:    5242880 kB\nBuffers: 1 kB\n"))
        assertEquals(0, SmoothLog.availMb("MemTotal: 1 kB\n"))
        assertEquals(0, SmoothLog.availMb(""))
    }

    /** The app's memory as Linux counts it: the second number of the process's own line, in pages of the device's size. */
    @Test fun theAppsMemoryIsReadFromLinuxsLine() {
        assertEquals(612, SmoothLog.rssMb("1234567 156672 4321 1 0 99999 0", pageBytes = 4096))
        assertEquals(612, SmoothLog.rssMb("1234567 39168 4321 1 0 99999 0\n", pageBytes = 16384))
        assertEquals(0, SmoothLog.rssMb("", pageBytes = 4096))
        assertEquals(0, SmoothLog.rssMb("no numbers here", pageBytes = 4096))
    }

    @Test fun aLineWithoutStepTimesIsReadAsNought() =
        assertEquals(second.copy(steps = StepSecond(), fences = FenceSecond()), SmoothSecond.parse(written.substringBefore(" readMax=") + " engineMsgs=1 otherMsgs=4 heat=1 headroom=0.62 rssMb=612 nativeMb=410 availMb=5120 cpuMhz=1800,1800,2850,3200 gpuMhz=- asks=1 newInputs=23 skipped=7 lateWithout=31 wantSame=2 wantGaps=3 aim=7.9"))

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
