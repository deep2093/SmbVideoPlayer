package com.deepak.videolibrary.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Two clocks a few seconds apart: the later act gets the later time (D-125, rule 12). */
class PlaceTimeTest {
    private val now = 1_000_000L

    @Test fun anOlderRowLeavesTheTimeAlone() = assertEquals(1_000_000L, placeTime(now, 900_000))

    @Test fun theSameMomentIsOneLater() = assertEquals(1_000_001L, placeTime(now, 1_000_000))

    @Test fun aRowAFewSecondsAheadIsPassed() = assertEquals(1_003_001L, placeTime(now, 1_003_000))

    @Test fun tenSecondsAheadIsStillPassed() = assertEquals(1_010_001L, placeTime(now, 1_010_000))

    @Test fun furtherAheadIsAWrongClockAndLeftToTheKit() = assertEquals(1_000_000L, placeTime(now, 1_010_001))

    @Test fun theNewestOfTheRowsTimesCounts() = assertEquals(1_002_001L, placeTime(now, 0, 1_002_000))

    @Test fun withoutARowItIsNow() = assertEquals(1_000_000L, placeTime(now))
}
