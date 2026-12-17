package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** Which of a player's reports is a place worth keeping (Phase 4B, rules 1 and 2, D-126). */
class PlaceKeeperTest {
    private val film = "Films/One.mp4"
    private val next = "Films/Two.mp4"
    private val keeper = PlaceKeeper(strict = true)

    private fun offers(path: String, vararg positions: Long) = positions.map { keeper.offer(path, it) }

    /** Review Focus 1: the other device went on meanwhile; closing this one changes nothing. */
    @Test fun aFilmLeftPausedIsNotANewPlace() {
        keeper.open(film, 1_200_000)
        assertEquals(listOf(false, false, false, false), offers(film, 1_200_000, 1_200_000, 1_200_000, 1_200_000))
    }

    @Test fun aFilmThatMovedIsANewPlaceOnce() {
        keeper.open(film, 1_200_000)
        assertEquals(listOf(false, true, false), offers(film, 1_200_400, 1_205_400, 1_205_400))
    }

    /** The second player (`.wmv`) says 0 until it has jumped to the saved place. */
    @Test fun nothingCountsBeforeThePlayerHasJumped() {
        keeper.open(film, 1_200_000)
        assertEquals(listOf(false, false, false, true), offers(film, 0, 0, 1_196_000, 1_201_000))
    }

    @Test fun theNextFilmOfAListStartsAtZeroAndThenJumps() {
        keeper.open(film, 0)
        assertEquals(false, keeper.offer(next, 0))
        keeper.open(next, 600_000)
        assertEquals(listOf(false, false, true), offers(next, 1_500, 600_200, 605_000))
    }

    @Test fun aPlayerThatNeverJumpsCountsOnceTheFilmHasPlayedTwentySeconds() {
        keeper.open(film, 1_200_000)
        assertEquals(listOf(false, false, false, false, true), offers(film, 1_000, 6_000, 11_000, 16_000, 21_000))
    }

    @Test fun aJumpByHandCountsAtOnce() {
        keeper.open(film, 1_200_000)
        assertEquals(true, keeper.offer(film, 3_000_000))
    }

    /** Looking for the spot where one fell asleep: two jumps back within the first seconds. */
    @Test fun twoQuickJumpsBackCountOnceTheFilmHasPlayedTwentySeconds() {
        keeper.open(film, 3_600_000)
        assertEquals(listOf(false, false, false, true, true), offers(film, 3_002_000, 602_000, 607_000, 622_000, 627_000))
    }

    @Test fun aNewFilmCountsAfterItsFirstSeconds() {
        keeper.open(film, 0)
        assertEquals(listOf(false, true), offers(film, 5_000, 10_000))
        keeper.open(next, 0)
        assertEquals(listOf(false, true), offers(next, 5_000, 8_000))
    }

    /** Review Focus 4: resumed 18 s before its end, 100 minutes long, and watched to the end. */
    @Test fun aFilmResumedNearItsEndCountsToTheEnd() {
        keeper.open(film, 5_982_000)
        assertEquals(listOf(false, true, true), offers(film, 5_987_000, 5_992_000, 6_000_000))
    }

    @Test fun theOldFilmsLastReportStillCountsAfterTheNextOneOpened() {
        keeper.open(film, 0)
        assertEquals(listOf(false, true), offers(film, 5_000, 10_000))
        keeper.open(next, 600_000)
        assertEquals(true, keeper.offer(film, 14_000))
    }

    /** Review Focus 6: after an error the player starts again at 0. */
    @Test fun aSecondAttemptAtTheSamePlaceDoesNotCountItsZero() {
        keeper.open(film, 3_000_000)
        assertEquals(listOf(false, true), offers(film, 3_000_200, 3_005_000))
        keeper.open(film, 3_000_000)
        assertEquals(false, keeper.offer(film, 0))
    }

    /** Back to a film of the list: until its place has been read again it plays from 0, and that is no place. */
    @Test fun aFilmComeBackToCountsNothingBeforeItIsOpenedAgain() {
        keeper.open(film, 0)
        assertEquals(listOf(false, true), offers(film, 5_000, 600_000))
        keeper.forget(film)
        assertEquals(false, keeper.offer(film, 300))
        keeper.open(film, 600_000)
        assertEquals(listOf(false, true), offers(film, 600_200, 605_000))
    }

    /** Rule 11: without a server every report is kept, as before. */
    @Test fun withoutAServerEverythingCounts() {
        val asBefore = PlaceKeeper(strict = false)
        assertEquals(true, asBefore.offer(film, 0))
        asBefore.open(film, 1_200_000)
        assertEquals(listOf(true, true), listOf(asBefore.offer(film, 0), asBefore.offer(film, 0)))
    }
}
