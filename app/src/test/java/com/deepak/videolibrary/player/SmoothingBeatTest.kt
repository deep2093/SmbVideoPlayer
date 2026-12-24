package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * The beat of a film for the smoothing engine: which rate it has, and on which beat each of its pictures falls.
 * Times in microseconds. A film in an MKV file names no rate, and its times are whole milliseconds.
 */
class SmoothingBeatTest {
    private val beat = SmoothingBeat()

    /** The rate after two pictures, [gapUs] apart, of a file that names [fileRate] (0: none). */
    private fun rate(gapUs: Long, fileRate: Double = 0.0): Pair<Long, Long> {
        beat.first(1_000_000)
        beat.settle(fileRate, 1_000_000 + gapUs)
        return beat.fpsNum to beat.fpsDen
    }

    // ---- the rate ----

    @Test fun aRateTheFileNamesIsTakenForTheKnownRateBesideIt() {
        assertEquals(24000L to 1001L, rate(42_000, fileRate = 23.976))
        assertEquals(25L to 1L, rate(40_000, fileRate = 25.0))
        assertEquals(30000L to 1001L, rate(33_000, fileRate = 29.97))
        assertEquals(60L to 1L, rate(17_000, fileRate = 60.0))
    }

    /**
     * Without a rate from the file the first gap decides: the known rate whose picture is as long as the gap, to a
     * millisecond. An MKV file's times are whole milliseconds, so 41 and 42 ms are both a film of 23.976.
     */
    @Test fun aGapInWholeMillisecondsIsTakenForTheKnownRateItFits() {
        val table = listOf(
            41_000L to (24000L to 1001L), 42_000L to (24000L to 1001L),
            33_000L to (30000L to 1001L), 34_000L to (30000L to 1001L),
            40_000L to (25L to 1L),
            20_000L to (50L to 1L), 21_000L to (48000L to 1001L),
            16_000L to (60000L to 1001L), 17_000L to (60000L to 1001L),
            36_000L to (28L to 1L),
        )
        for ((gap, expected) in table) assertEquals("a first gap of $gap", expected, rate(gap))
    }

    /**
     * 24 and 23.976 (30 and 29.97, 48 and 47.952, 60 and 59.94) lie 0.1 % apart: whole milliseconds can't tell them
     * apart, and most films have 1001 below the line, so that one is taken. Times finer than a millisecond can tell.
     */
    @Test fun aGapFinerThanAMillisecondTellsTheTwoSistersApart() {
        val table = listOf(
            41_667L to (24L to 1L), 41_708L to (24000L to 1001L),
            33_333L to (30L to 1L), 33_367L to (30000L to 1001L),
            20_833L to (48L to 1L), 20_854L to (48000L to 1001L),
            16_667L to (60L to 1L), 16_683L to (60000L to 1001L),
        )
        for ((gap, expected) in table) assertEquals("a first gap of $gap", expected, rate(gap))
    }

    @Test fun aGapThatFitsNoKnownRateIsItsOwnRate() {
        assertEquals(1_000_000L to 66_000L, rate(66_000)) // 15 a second
        assertEquals(1_000_000L to 19_000L, rate(19_000)) // a millisecond from 50, and not nearer
        assertEquals(1_000_000L to 38_000L, rate(38_000))
    }

    // ---- the rate measured while the film plays ----

    /** Plays [seconds] of a film with [num]/[den] pictures a second whose times are whole milliseconds, as in an MKV file. */
    private fun plays(num: Long, den: Long, seconds: Int, from: Int = 0, startUs: Long = 0): SmoothingBeat {
        fun at(n: Int) = startUs + Math.round(n * 1000.0 * den / num) * 1000
        if (from == 0) { beat.first(at(0)); beat.settle(0.0, at(1)) }
        val last = (seconds * num / den).toInt()
        for (n in maxOf(from, 1)..last) beat.pushes(at(n), count = n)
        return beat
    }

    @Test fun twoSecondsOfPicturesAreTooFewToTellTheSistersApart() = assertNull(plays(24, 1, seconds = 2).measured)

    @Test fun someSecondsOfPicturesTellTheSistersApart() {
        assertEquals(Rate(24, 1), SmoothingBeatTest().plays(24, 1, seconds = 5).measured)
        assertEquals(Rate(24000, 1001), SmoothingBeatTest().plays(24000, 1001, seconds = 5).measured)
        assertEquals(Rate(30, 1), SmoothingBeatTest().plays(30, 1, seconds = 5).measured)
        assertEquals(Rate(30000, 1001), SmoothingBeatTest().plays(30000, 1001, seconds = 5).measured)
        assertEquals(Rate(25, 1), SmoothingBeatTest().plays(25, 1, seconds = 5).measured)
        assertEquals(Rate(60, 1), SmoothingBeatTest().plays(60, 1, seconds = 5).measured)
        assertEquals(Rate(60000, 1001), SmoothingBeatTest().plays(60000, 1001, seconds = 5).measured)
    }

    /** A true 24 in an MKV: taken for 23.976 by its first gap, and known better after some seconds. */
    @Test fun aTrue24IsTakenFor23976AtFirstAndMeasuredRight() {
        val film = plays(24, 1, seconds = 5)
        assertEquals(24000L to 1001L, film.fpsNum to film.fpsDen)
        assertEquals(Rate(24, 1), film.measured)
    }

    /** Whoever keeps the measured rate for the film's next opening takes it once. */
    @Test fun aMeasuredRateIsTakenOnce() {
        val film = plays(24, 1, seconds = 5)
        assertEquals(Rate(24, 1), film.takeMeasured())
        assertNull(film.takeMeasured())
    }

    /** What was measured is used at the film's next opening (a jump is one), before the first gap is asked. */
    @Test fun aMeasuredRateIsUsedAtTheNextOpening() {
        beat.first(500_000_000)
        beat.settle(0.0, 500_041_000, remembered = Rate(24, 1))
        assertEquals(24L to 1L, beat.fpsNum to beat.fpsDen)
    }

    @Test fun theFilesOwnRateCountsBeforeAMeasuredOne() {
        beat.first(0)
        beat.settle(25.0, 40_000, remembered = Rate(24, 1))
        assertEquals(25L to 1L, beat.fpsNum to beat.fpsDen)
    }

    /** A missing picture makes the average too long: the measuring begins anew behind it. */
    @Test fun aHoleStartsTheMeasuringAnew() {
        val film = plays(24, 1, seconds = 3)
        val behindTheHole = 3 * 24 + 3
        for (n in behindTheHole..behindTheHole + 2 * 24) film.pushes(Math.round(n * 1000.0 / 24) * 1000, count = n)
        assertNull("three seconds, a hole, two seconds", film.measured)
        for (n in behindTheHole + 2 * 24 + 1..behindTheHole + 5 * 24) film.pushes(Math.round(n * 1000.0 / 24) * 1000, count = n)
        assertEquals(Rate(24, 1), film.measured)
    }

    /** A phone's camera with gaps of 30 and 36 ms in turn: no known rate, so nothing is said. */
    @Test fun anUnevenFilmHasNoMeasuredRate() {
        beat.first(0); beat.settle(0.0, 30_000)
        var time = 30_000L
        for (n in 2..300) { time += if (n % 2 == 0) 36_000 else 30_000; beat.pushes(time, count = n) }
        assertNull(beat.measured)
    }

    // ---- films the smoothing leaves alone ----

    private fun settled(gapUs: Long, fileRate: Double = 0.0, remembered: Rate? = null): Settled {
        beat.first(0)
        return beat.settle(fileRate, gapUs, remembered)
    }

    /** A rate the engine can't take is no error: the film plays without smoothing. */
    @Test fun aRateTheEngineCannotTakeIsSaidNotThrown() {
        assertEquals(Settled.UNSUPPORTED, settled(120_000)) // 8.3 a second
        assertEquals(Settled.UNSUPPORTED, settled(8_000)) // 125 a second
        assertEquals(Settled.UNSUPPORTED, settled(8_333, fileRate = 120.0))
    }

    /** A film that fits a screen of 60 already has nothing to win from the engine. */
    @Test fun aFilmWhoseFileNamesAboutSixtyIsSmoothAlready() {
        assertEquals(Settled.SMOOTH_ALREADY, settled(16_683, fileRate = 59.94))
        assertEquals(Settled.SMOOTH_ALREADY, settled(16_667, fileRate = 60.0))
    }

    /**
     * A film of 50 stays with the engine: on a screen of 60 it would double a picture ten times a second without it.
     * So does one of 48.
     */
    @Test fun aFilmOfFiftyStaysWithTheEngine() {
        assertEquals(Settled.ENGINE, settled(20_000, fileRate = 50.0))
        assertEquals(Settled.ENGINE, settled(20_833, fileRate = 48.0))
        assertEquals(Settled.ENGINE, settled(20_000, remembered = Rate(50, 1)))
    }

    @Test fun slowerFilmsGoToTheEngine() {
        assertEquals(Settled.ENGINE, settled(41_708, fileRate = 23.976))
        assertEquals(Settled.ENGINE, settled(33_367, fileRate = 29.97))
        assertEquals(Settled.ENGINE, settled(42_000))
    }

    /** One gap in whole milliseconds is 6 % wide at 60: it could be a film of 56 as well. It doesn't decide. */
    @Test fun oneGapAloneNeverSaysSmoothAlready() {
        assertEquals(Settled.ENGINE, settled(20_000))
        assertEquals(Settled.ENGINE, settled(21_000))
        assertEquals(Settled.ENGINE, settled(16_000))
        assertEquals(Settled.ENGINE, settled(17_000))
    }

    @Test fun aRateMeasuredBeforeDecidesAtOnce() {
        assertEquals(Settled.SMOOTH_ALREADY, settled(17_000, remembered = Rate(60000, 1001)))
        assertEquals(Settled.SMOOTH_ALREADY, settled(16_000, remembered = Rate(60, 1)))
        assertEquals(Settled.ENGINE, settled(21_000, remembered = Rate(48000, 1001)))
    }

    /** Two seconds of even pictures show the rate well enough for this. */
    @Test fun twoSecondsOfPicturesSayWhetherAFilmIsSmoothAlready() {
        assertEquals(true, SmoothingBeatTest().plays(60, 1, seconds = 3).alreadySmooth)
        assertEquals(true, SmoothingBeatTest().plays(60000, 1001, seconds = 3).alreadySmooth)
        assertEquals(false, SmoothingBeatTest().plays(50, 1, seconds = 3).alreadySmooth)
        assertEquals(false, SmoothingBeatTest().plays(48000, 1001, seconds = 3).alreadySmooth)
        assertEquals(false, SmoothingBeatTest().plays(25, 1, seconds = 3).alreadySmooth)
        assertEquals(false, SmoothingBeatTest().plays(24000, 1001, seconds = 3).alreadySmooth)
    }

    @Test fun beforeTwoSecondsNothingIsSaid() = assertEquals(false, plays(60, 1, seconds = 1).alreadySmooth)

    /** A film of 50 whose first gap after a jump looked like 60 (17 ms between two of its pictures can't be, but 16 of a 56 could) stays with the engine. */
    @Test fun aFilmTakenForSixtyByItsFirstGapIsNotLeftAloneWrongly() {
        beat.first(0); beat.settle(0.0, 17_000)
        assertEquals(60000L to 1001L, beat.fpsNum to beat.fpsDen)
        fun at(n: Int) = 17_000 + (n - 1) * 18_000L // the second picture 17 ms after the first, then about 55.6 a second
        var n = 1
        while (at(n) < 3_000_000) { beat.pushes(at(n), count = n); n++ }
        assertEquals(false, beat.alreadySmooth)
    }

    // ---- the grid ----

    private fun film(fpsNum: Long, fpsDen: Long): SmoothingBeat {
        val gap = 1_000_000L * fpsDen / fpsNum
        return SmoothingBeat().apply { first(0); settle(fpsNum.toDouble() / fpsDen, gap) }
    }

    @Test fun eachPictureOfAnEvenFilmFallsOnItsOwnBeat() {
        val film = film(25, 1)
        for (n in 1..100) assertEquals(Push.ONCE, film.pushes(n * 40_000L, count = n))
    }

    /** A phone's camera: a picture that comes a little early or late still falls on the nearest beat. */
    @Test fun aPictureBesideItsBeatIsSnappedToIt() {
        val film = film(30, 1)
        assertEquals(Push.ONCE, film.pushes(31_000, count = 1))
        assertEquals(Push.ONCE, film.pushes(70_000, count = 2))
    }

    @Test fun aPictureOnABeatThatIsFilledAlreadyIsLeftOut() {
        val film = film(30, 1)
        assertEquals(Push.NONE, film.pushes(40_000, count = 2)) // beat 1 again, and beats 0 and 1 are filled
    }

    /** The picture before the gap stays on screen until the next one's time: the missed beats are filled with it, not with the later one. */
    @Test fun missedBeatsAreFilledWithThePictureBeforeThem() {
        val film = film(25, 1)
        assertEquals(Push(before = 2, now = 1), film.pushes(120_000, count = 1)) // beats 1 and 2 were missed
    }

    /** The engine's ring holds 32 pictures and up to 12 wait in it: more than 16 at once could push out one it still needs. */
    @Test fun neverMorePicturesAtOnceThanTheRingHasRoomFor() {
        val film = film(25, 1)
        val most = film.pushes((2 + SmoothingBeat.MAX_FILL) * 40_000L, count = 2)
        assertEquals(Push(before = SmoothingBeat.MAX_FILL, now = 1), most)
        assertEquals(true, most.before + most.now <= 16)
    }

    /** A longer hole is a jump nobody flushed: nothing is filled, the grid goes on from this picture. */
    @Test fun aHoleOf29BeatsMovesTheGridInsteadOfFillingIt() {
        val film = film(25, 1)
        assertEquals(Push.ONCE, film.pushes(31 * 40_000L, count = 2))
        assertEquals(31 * 40_000L - 2 * 40_000L, film.firstUs) // the picture now stands on beat 2
    }

    /** Outputs of the pictures before the hole still wait in the engine: they keep their own times. */
    @Test fun aMovedGridDoesNotShiftThePicturesBeforeIt() {
        val film = film(25, 1) // 2.4 outputs for each film picture
        film.pushes(40 * 40_000L, count = 2)
        assertEquals(0L, film.outputUs(0))
        assertEquals(66_666L, film.outputUs(4)) // between film pictures 1 and 2: still the old grid
        assertEquals(1_520_000L + 5 * 1_000_000L / 60, film.outputUs(5)) // the first output from film picture 2 on: the new grid
        assertEquals(1_520_000L + 600 * 1_000_000L / 60, film.outputUs(600))
    }

    @Test fun afterAMoveTheEndIsCountedOnTheNewGrid() {
        val film = film(25, 1)
        film.pushes(40 * 40_000L, count = 2) // the grid now begins at 1.52 s
        assertEquals(false, film.pastEnd(index = 60, lastUs = 2_520_000))
        assertEquals(true, film.pastEnd(index = 61, lastUs = 2_520_000))
    }

    /** A jump or a new opening starts one grid again. */
    @Test fun aNewFirstPictureForgetsEarlierGrids() {
        val film = film(25, 1)
        film.pushes(40 * 40_000L, count = 2)
        film.first(9_000_000)
        assertEquals(9_000_000L, film.outputUs(0))
    }

    @Test fun manyMovesKeepFewGrids() {
        val film = film(25, 1)
        var time = 40_000L
        for (count in 2..2_000) { time += 2_000_000; film.pushes(time, count) }
        assertEquals(true, film.grids <= SmoothingBeat.GRIDS)
        assertEquals(time - 2_000 * 40_000L, film.firstUs)
    }

    /** The file's own average of an uneven film is the grid, not its first gap. */
    @Test fun anAverageTheFileNamesIsTheGrid() {
        assertEquals(27_500L to 1_000L, rate(33_000, fileRate = 27.5))
        assertEquals(Settled.ENGINE, settled(33_000, fileRate = 27.5))
        assertEquals(15_000L to 1_000L, rate(70_000, fileRate = 15.0))
    }

    // ---- what comes out ----

    @Test fun outputsAreSixtyASecondFromTheFirstPicture() {
        val film = SmoothingBeat().apply { first(5_000_000); settle(24.0, 5_041_667) }
        assertEquals(5_000_000L, film.outputUs(0))
        assertEquals(5_016_666L, film.outputUs(1))
        assertEquals(6_000_000L, film.outputUs(60))
    }

    @Test fun theFilmPicturesBehindAnOutputAreItsShareOfTheRate() {
        val film = film(24, 1)
        assertEquals(0, film.consumed(index = 0, count = 10))
        assertEquals(2, film.consumed(index = 5, count = 10)) // 5 outputs are two film pictures
        assertEquals(10, film.consumed(index = 600, count = 10)) // never more than went in
    }

    @Test fun anOutputPastTheLastPictureIsPastTheEnd() {
        val film = film(24, 1) // the last picture at 1 s is output 60
        assertEquals(false, film.pastEnd(index = 60, lastUs = 1_000_000))
        assertEquals(true, film.pastEnd(index = 61, lastUs = 1_000_000))
    }
}
