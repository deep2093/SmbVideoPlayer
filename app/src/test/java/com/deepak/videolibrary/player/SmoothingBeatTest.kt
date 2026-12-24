package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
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

    @Test fun withoutARateFromTheFileTheFirstGapDecides() {
        assertEquals(25L to 1L, rate(40_000))
        assertEquals(50L to 1L, rate(20_000))
    }

    @Test fun aRateTheEngineCannotTakeIsRefused() {
        assertThrows(IllegalStateException::class.java) { rate(120_000) } // 8.3 a second
        assertThrows(IllegalStateException::class.java) { rate(8_000) } // 125 a second
    }

    // ---- the grid ----

    private fun film(fpsNum: Long, fpsDen: Long): SmoothingBeat {
        val gap = 1_000_000L * fpsDen / fpsNum
        return SmoothingBeat().apply { first(0); settle(fpsNum.toDouble() / fpsDen, gap) }
    }

    @Test fun eachPictureOfAnEvenFilmFallsOnItsOwnBeat() {
        val film = film(25, 1)
        for (n in 1..100) assertEquals(1, film.pushes(n * 40_000L, count = n))
    }

    /** A phone's camera: a picture that comes a little early or late still falls on the nearest beat. */
    @Test fun aPictureBesideItsBeatIsSnappedToIt() {
        val film = film(30, 1)
        assertEquals(1, film.pushes(31_000, count = 1))
        assertEquals(1, film.pushes(70_000, count = 2))
    }

    @Test fun aPictureOnABeatThatIsFilledAlreadyIsLeftOut() {
        val film = film(30, 1)
        assertEquals(0, film.pushes(40_000, count = 2)) // beat 1 again, and beats 0 and 1 are filled
    }

    @Test fun missedBeatsAreFilledByPushingThePictureMoreOften() {
        val film = film(25, 1)
        assertEquals(3, film.pushes(120_000, count = 1)) // beats 1 and 2 were missed: three times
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

/**
 * Today's rules where they are known to be wrong (review points F-14 to F-17), pinned as they are before they change:
 * each of these is turned round by the change that mends it.
 */
class SmoothingBeatAsItWasTest {
    private fun rate(gapUs: Long, fileRate: Double = 0.0): Pair<Long, Long> = SmoothingBeat().run {
        first(0); settle(fileRate, gapUs)
        fpsNum to fpsDen
    }

    @Test fun aFirstGapOf41MsIsTakenForItsOwnRate() = assertEquals(1_000_000L to 41_000L, rate(41_000))
    @Test fun aFirstGapOf42MsIsTakenFor23976() = assertEquals(24000L to 1001L, rate(42_000))
    @Test fun aFirstGapOf33MsIsTakenForItsOwnRate() = assertEquals(1_000_000L to 33_000L, rate(33_000))
    @Test fun aFirstGapOf34MsIsTakenForItsOwnRate() = assertEquals(1_000_000L to 34_000L, rate(34_000))
    @Test fun aFirstGapOf21MsIsTakenForItsOwnRate() = assertEquals(1_000_000L to 21_000L, rate(21_000))
    @Test fun aFirstGapOf17MsIsTakenForItsOwnRate() = assertEquals(1_000_000L to 17_000L, rate(17_000))
    @Test fun aFirstGapOf16MsIsRefused() { assertThrows(IllegalStateException::class.java) { rate(16_000) } }

    /** The file's own average of an uneven film is thrown away for the first gap. */
    @Test fun anAverageOf27AndAHalfIsThrownAwayForTheFirstGap() = assertEquals(1_000_000L to 33_000L, rate(33_000, fileRate = 27.5))

    /** A hole is filled with the picture after it, up to 30 beats; a longer one moves the grid. */
    @Test fun aHoleOf29BeatsIsFilledWithThePictureAfterIt() {
        val film = SmoothingBeat().apply { first(0); settle(25.0, 40_000) }
        assertEquals(30, film.pushes(31 * 40_000L, count = 2))
    }

    @Test fun aHoleOfMoreThan30BeatsMovesTheGridForAllOutputs() {
        val film = SmoothingBeat().apply { first(0); settle(25.0, 40_000) }
        assertEquals(1, film.pushes(40 * 40_000L, count = 2))
        assertEquals(40 * 40_000L - 2 * 40_000L, film.firstUs) // the picture now stands on beat 2
        assertEquals(film.firstUs, film.outputUs(0)) // and outputs still waiting in the engine moved with it
    }
}
