package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Films whose file names an odd rate: which rate the smoothing takes from the second picture on, with even pictures
 * of the film's true rate. A file's exact gap is in millionths of a second (as MP4 has it); an MKV file has its
 * pictures' times in whole thousandths.
 */
class OddRatesTest {
    private class Taken(val settled: Settled, val perSecond: Double)

    /** The file names [named]; its pictures come [gapUs] apart. */
    private fun taken(named: Double, gapUs: Long): Taken {
        val beat = SmoothingBeat().apply { first(0) }
        val settled = beat.settle(named, gapUs)
        return Taken(settled, beat.fpsNum.toDouble() / beat.fpsDen)
    }

    private fun gapOf(num: Long, den: Long) = Math.round(1_000_000.0 * den / num)

    private fun assertRate(expected: Double, named: Double, gapUs: Long) {
        val taken = taken(named, gapUs)
        assertEquals("named $named, gap $gapUs", Settled.ENGINE, taken.settled)
        assertEquals("named $named, gap $gapUs", expected, taken.perSecond, 0.005)
    }

    /** "23" is 23.976 with what stands behind the point left off: the pictures' own gap says so, in MP4 and in MKV. */
    @Test fun aFileThatSays23IsTakenAt23976() {
        assertRate(23.976, 23.0, gapOf(24000, 1001))
        assertRate(23.976, 23.0, 41_000)
        assertRate(23.976, 23.0, 42_000)
    }

    @Test fun aFileThatSays29IsTakenAt2997() {
        assertRate(29.97, 29.0, gapOf(30000, 1001))
        assertRate(29.97, 29.0, 33_000)
        assertRate(29.97, 29.0, 34_000)
    }

    @Test fun aFileThatSays2397IsTakenAt23976() = assertRate(23.976, 23.97, gapOf(24000, 1001))

    /** A rate beside every known one, with pictures that really come at it: that rate. */
    @Test fun aFilmWithEvenPicturesAtAnOddRateIsTakenAtThatRate() {
        assertRate(22.0, 22.0, gapOf(22, 1))
        assertRate(23.061, 23.061, gapOf(23061, 1000))
        assertRate(26.385, 26.385, gapOf(26385, 1000))
        assertRate(34.801, 34.801, gapOf(34801, 1000))
        assertRate(36.409, 36.409, gapOf(36409, 1000))
    }

    /** The same names on films whose pictures come at a known rate: the pictures count. */
    @Test fun anOddNameOnAFilmOfAKnownRateFollowsThePictures() {
        assertRate(23.976, 22.0, gapOf(24000, 1001))
        assertRate(23.976, 23.061, gapOf(24000, 1001))
        assertRate(29.97, 26.385, gapOf(30000, 1001))
    }

    /** From 59 on a film fits a screen of 60 already and steps aside. */
    @Test fun aFileThatSays59OrALittleMoreStepsAside() {
        for (named in listOf(59.0, 59.71, 59.75, 59.94, 60.0)) {
            assertEquals("named $named", Settled.SMOOTH_ALREADY, taken(named, Math.round(1_000_000.0 / named)).settled)
        }
    }

    /** A film of 29.97 that calls itself 29.7 is 29.97: its pictures say so. */
    @Test fun aFilmOf2997ThatSays297IsTakenAt2997() {
        assertRate(29.97, 29.7, gapOf(30000, 1001))
        assertRate(29.97, 29.69, gapOf(30000, 1001))
    }

    /**
     * A film that says 29.7 and whose pictures come exactly 29.7 a second apart is one of 29.7: an exact gap that fits
     * the name and not the known rate beside it lets the name count.
     */
    @Test fun aFilmWithEvenPicturesAt297ThatSaysSoIsTakenAt297() {
        assertRate(29.7, 29.7, gapOf(297, 10))
        assertRate(29.69, 29.69, gapOf(2969, 100))
        assertRate(24.2, 24.2, gapOf(242, 10))
    }

    /** A name so close to a known rate that an exact gap fits both stays the known rate. */
    @Test fun aNameAHairBesideAKnownRateStaysTheKnownRate() {
        assertRate(23.976, 23.97, gapOf(2397, 100))
        assertRate(29.97, 29.98, gapOf(2998, 100))
    }

    /** Where the gap is in whole thousandths it can't tell 29.7 from 29.97: the known rate, as most films have it. */
    @Test fun aFileThatSays297WithGapsInWholeThousandthsIsTakenAt2997() {
        assertRate(29.97, 29.7, 33_000)
        assertRate(29.97, 29.7, 34_000)
    }
}
