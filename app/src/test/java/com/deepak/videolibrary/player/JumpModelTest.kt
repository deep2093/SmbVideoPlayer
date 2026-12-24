package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A jump in a film with smoothing on, in every order of the threads' steps ([JumpModel]). With the hold around Media3's
 * reset of the place every order plays on: each film picture of the new place is shown, once and in order, none of the
 * old one, and the stream comes to its end. That it is the hold that does it is shown by the same model without it.
 */
class JumpModelTest {
    private fun found(
        hold: Hold, early: Int, late: Int = 1, again: Boolean = false, flush: Boolean = true, endsTwice: Boolean = false, skip: Boolean = false,
        leavesOut: LeavesOut = LeavesOut.NEVER,
    ) = JumpModel(hold, early, late, again, flush, endsTwice, skip, leavesOut).tryEveryOrder()

    private fun JumpModel.Found.told(what: String) = "$what: $endings in $worlds states\n" +
        Ending.values().filter { it != Ending.PLAYS && it in endings }.joinToString("\n") { "${it.name.lowercase()}${if (it == Ending.WRONG) " $wrongs" else ""}:\n${way(it)}" }

    @Test fun withTheHoldEveryOrderPlaysOn() {
        for (early in 0..2) for (late in 1..2) {
            val found = found(Hold.FULL, early, late)
            assertEquals(found.told("early=$early late=$late"), setOf(Ending.PLAYS), found.endings.keys)
            assertFalse("early=$early late=$late: a picture of the old place at the last stage", found.lateAtTheLastStage)
            assertFalse("early=$early late=$late: a film picture of the old place at the engine", found.oldAtTheEngine)
        }
    }

    /**
     * The second jump comes at any moment after Media3 has begun the stream anew: while it ends, while the worker waits,
     * while it finishes. Every order plays on in which Media3's own keeping of a stream's end doesn't go astray
     * ([Ending.LOST], [Ending.STRAY]): no picture and no film picture of an older place arrives late.
     */
    @Test fun withTheHoldASecondJumpAtAnyMomentPlaysOn() {
        for (early in 0..2) for (late in 1..2) {
            val found = found(Hold.FULL, early, late, again = true)
            assertEquals(found.told("early=$early late=$late"), setOf(Ending.PLAYS), found.endings.keys - Ending.LOST - Ending.STRAY)
            assertFalse("early=$early late=$late: a picture of an older place at the last stage", found.lateAtTheLastStage)
            assertFalse("early=$early late=$late: a film picture of an older place at the engine", found.oldAtTheEngine)
        }
    }

    /** Media3's own skip to a key picture flushes the picture chain and doesn't begin the stream anew: the hold is around it as well. */
    @Test fun withTheHoldASkipToAKeyPicturePlaysOn() {
        for (early in 0..2) for (late in 1..2) {
            val found = found(Hold.FULL, early, late, skip = true)
            assertEquals(found.told("early=$early late=$late"), setOf(Ending.PLAYS), found.endings.keys)
            assertFalse("early=$early late=$late: a picture of the old place at the last stage", found.lateAtTheLastStage)
            assertFalse("early=$early late=$late: a film picture of the old place at the engine", found.oldAtTheEngine)
        }
    }

    @Test fun withoutTheHoldThePictureMayStandAfterASkip() {
        val found = found(Hold.NONE, early = 1, skip = true)
        assertTrue(found.told("a skip"), Ending.STANDS in found.endings)
    }

    /** A stream that ends with no film picture since the end before it: the engine passes that end on as well, and the film goes on. */
    @Test fun aStreamWithoutAPictureIsEndedToo() {
        for (hold in listOf(Hold.FULL, Hold.NONE)) for (early in 0..2) {
            val playing = found(hold, early, flush = false, endsTwice = true)
            assertEquals(playing.told("$hold early=$early, no jump"), setOf(Ending.PLAYS), playing.endings.keys)
        }
        for (early in 0..2) {
            val jumped = found(Hold.FULL, early, endsTwice = true)
            assertEquals(jumped.told("early=$early, after a jump"), setOf(Ending.PLAYS), jumped.endings.keys)
        }
    }

    /** The two endings counted apart at a second jump are there without the hold as well: they aren't its doing. */
    @Test fun whatGoesAstrayAtASecondJumpDoesSoWithoutTheHoldToo() {
        for (hold in listOf(Hold.NONE, Hold.FULL)) {
            val endings = (0..2).flatMap { early -> (1..2).flatMap { late -> found(hold, early, late, again = true).endings.keys } }.toSet()
            assertTrue("$hold: $endings", Ending.LOST in endings && Ending.STRAY in endings)
        }
    }

    /** Media3 resets its place and leaves the picture chain alone: the worker waits for the reset and then goes on with every picture. */
    @Test fun aHoldWithoutAFlushLosesNoPicture() {
        for (hold in listOf(Hold.FULL, Hold.NONE)) for (early in 0..2) {
            val found = found(hold, early, flush = false)
            assertEquals(found.told("$hold early=$early"), setOf(Ending.PLAYS), found.endings.keys)
        }
    }

    /**
     * The worker may leave an output out at any moment before it is made, as it does for one whose time has passed.
     * Every order still plays on: the pictures shown are some of the new place's, in their order, the first of each
     * run and the film's last among them, none of the old place, and the stream comes to its end.
     */
    @Test fun withTheHoldAWorkerThatLeavesOutputsOutPlaysOn() {
        var left = false
        for (early in 0..2) for (late in 1..3) {
            val found = found(Hold.FULL, early, late, leavesOut = LeavesOut.LATE_ONES)
            assertEquals(found.told("early=$early late=$late"), setOf(Ending.PLAYS), found.endings.keys)
            assertFalse("early=$early late=$late: a picture of the old place at the last stage", found.lateAtTheLastStage)
            assertFalse("early=$early late=$late: a film picture of the old place at the engine", found.oldAtTheEngine)
            left = left || found.leftOut
        }
        assertTrue("in no order an output was left out: the model did not try it", left)
    }

    /** The same through a second jump at any moment, through Media3's own skip, and when Media3 leaves the picture chain alone. */
    @Test fun leavingOutputsOutPlaysOnThroughASecondJumpASkipAndAResetWithoutAFlush() {
        for (early in 0..2) {
            val again = found(Hold.FULL, early, late = 2, again = true, leavesOut = LeavesOut.LATE_ONES)
            assertEquals(again.told("again early=$early"), setOf(Ending.PLAYS), again.endings.keys - Ending.LOST - Ending.STRAY)
            val skip = found(Hold.FULL, early, late = 2, skip = true, leavesOut = LeavesOut.LATE_ONES)
            assertEquals(skip.told("skip early=$early"), setOf(Ending.PLAYS), skip.endings.keys)
            val noFlush = found(Hold.FULL, early, flush = false, leavesOut = LeavesOut.LATE_ONES)
            assertEquals(noFlush.told("no flush early=$early"), setOf(Ending.PLAYS), noFlush.endings.keys)
            assertTrue("no flush early=$early: no output was left out", noFlush.leftOut)
        }
    }

    /** That the check has teeth: a worker that left out the first output of a run as well is found out. */
    @Test fun aWorkerThatLeftOutTheFirstOutputOfARunWouldBeFoundOut() {
        val found = found(Hold.FULL, early = 1, late = 2, leavesOut = LeavesOut.THE_FIRST_TOO)
        assertTrue(found.told("the first too"), Ending.WRONG in found.endings.keys)
        assertTrue("${found.wrongs}", found.wrongs.any { "began with its picture" in it })
    }

    /** And one that left out the film's last output: the film would come to its end with a picture missing. */
    @Test fun aWorkerThatLeftOutTheFilmsLastOutputWouldBeFoundOut() {
        val found = found(Hold.FULL, early = 1, late = 2, leavesOut = LeavesOut.THE_LAST_TOO)
        assertTrue(found.told("the last too"), Ending.WRONG in found.endings.keys)
    }

    /**
     * What the model finds when Media3 is asked for film pictures without the gate after an output was left out: no
     * order goes wrong, since the gate is there for the pictures handed over and an ask only lets a film picture in.
     * So the model cannot tell whether that ask is behind the gate. In the app it is, like all the worker's calls.
     */
    @Test fun theModelFindsNoOrderInWhichAnAskWithoutTheGateGoesWrong() {
        val all = (0..2).flatMap { early -> (1..3).map { late -> found(Hold.FULL, early, late, leavesOut = LeavesOut.WITHOUT_THE_GATE) } }
        val endings = all.flatMap { it.endings.keys }.toSet()
        assertEquals(all.joinToString("\n") { it.told("without the gate") }, setOf(Ending.PLAYS), endings)
        assertTrue("no output was left out", all.any { it.leftOut })
    }

    /** The orders are really tried: a jump has thousands of them, and they end in more than one state. */
    @Test fun theModelTriesManyOrders() {
        val found = found(Hold.FULL, early = 1)
        assertTrue("${found.worlds} states", found.worlds > 1_000)
    }

    @Test fun aHoldThatDoesNotWaitForACallUnderWayIsNotEnough() {
        val found = found(Hold.WITHOUT_WAITING, early = 0)
        assertTrue(found.told("without waiting"), found.lateAtTheLastStage)
        assertTrue(found.told("without waiting"), Ending.LOADS in found.endings)
    }

    // ---- What the hold is for: the same rules without it ----

    @Test fun withoutTheHoldAPictureOfTheOldPlaceCanReachTheLastStageAfterItWasEmptied() {
        assertTrue(found(Hold.NONE, early = 0).lateAtTheLastStage)
    }

    /** Media3 begins the stream anew at once: it waits for the last stage to be empty, and takes no film picture until then. */
    @Test fun withoutTheHoldNoPictureOfTheNewPlaceMayEverBeShown() {
        val found = found(Hold.NONE, early = 0)
        assertTrue(found.told("early=0"), Ending.LOADS in found.endings)
    }

    /** Film pictures come first: each is shown one late, the old one first, and the last never comes back to the engine. */
    @Test fun withoutTheHoldThePictureMayStandAfterAFewPictures() {
        for (early in 1..2) {
            val found = found(Hold.NONE, early)
            assertTrue(found.told("early=$early"), Ending.STANDS in found.endings)
        }
    }

    @Test fun withoutTheHoldAFilmPictureOfTheOldPlaceCanReachTheEngineAfterItsFlush() {
        assertTrue(found(Hold.NONE, early = 1).oldAtTheEngine)
    }

    /** The model isn't simply broken: without the hold, too, most orders play on. */
    @Test fun withoutTheHoldOtherOrdersPlayOn() {
        for (early in 0..2) {
            val found = found(Hold.NONE, early)
            assertTrue(found.told("early=$early"), (found.endings[Ending.PLAYS] ?: 0) > 0)
        }
    }
}
