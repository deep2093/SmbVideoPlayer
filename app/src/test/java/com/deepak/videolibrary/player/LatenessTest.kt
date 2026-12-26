package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * How late the pictures are, as Media3 judges them. Media3 asks again at every look and names no picture: the numbers of a
 * second are the smallest answer, and for each picture its last one. Times in microseconds, positive = early.
 */
class LatenessTest {
    private val late = Lateness()
    private fun atMs(ms: Long) = ms * 1_000_000L

    @Test fun nothingAskedIsNothingToSay() {
        val second = late.take()
        assertEquals(0, second.looks)
        assertEquals(0, second.pics)
        assertNull(second.lookMinUs)
        assertNull(second.picMinUs)
        assertNull(second.picMedUs)
    }

    /** The same picture, asked about three times while it waits: its number falls as the clock runs. */
    @Test fun onePictureThatWaitsIsOnePicture() {
        late.look(45_000, atMs(0)); late.look(35_000, atMs(10)); late.look(25_000, atMs(20))
        val second = late.take()
        assertEquals(3, second.looks)
        assertEquals(25_000L, second.lookMinUs)
        assertEquals("it is still being judged", 0, second.pics)
    }

    /** The next picture is one beat further from the clock: the answer jumps up, and the one before has had its last. */
    @Test fun aNumberThatJumpsUpIsTheNextPicture() {
        late.look(45_000, atMs(0)); late.look(35_000, atMs(10))
        late.look(51_700, atMs(10))
        val second = late.take()
        assertEquals(1, second.pics)
        assertEquals(35_000L, second.picMinUs)
        assertEquals(35_000L, second.picMedUs)
    }

    /** Media3's thread was held for 20 ms: the next picture's number is lower than the last look, and still it is a new one. */
    @Test fun afterALongGapTheNextPictureIsToldByTheClock() {
        late.look(45_000, atMs(0))
        late.look(41_700, atMs(20)) // the same picture would say 25,000 by now
        assertEquals(1, late.take().pics)
    }

    @Test fun jitterOfTheClockIsNoNewPicture() {
        late.look(45_000, atMs(0))
        late.look(38_000, atMs(10)) // 3 ms more than the clock alone gives
        assertEquals(0, late.take().pics)
    }

    @Test fun latePicturesAreCountedByTheirLastAnswer() {
        var now = 0L
        for (last in listOf(40_000L, -9_000L, -26_000L, 12_000L, -8_000L)) {
            late.look(last + 100_000, atMs(now)); now += 5
            late.look(last, atMs(now)); now += 5
        }
        late.look(200_000, atMs(now)) // the next picture closes the fifth
        val second = late.take()
        assertEquals(5, second.pics)
        assertEquals("more than 8 ms late: -9 and -26", 2, second.late8)
        assertEquals(1, second.late25)
        assertEquals(-26_000L, second.picMinUs)
        assertEquals(-8_000L, second.picMedUs)
        assertEquals(-26_000L, second.lookMinUs)
    }

    @Test fun aSecondStartsAnewButThePictureBeingJudgedGoesOn() {
        late.look(45_000, atMs(0))
        assertEquals(1, late.take().looks)
        late.look(35_000, atMs(10))
        late.look(51_700, atMs(10))
        val second = late.take()
        assertEquals(2, second.looks)
        assertEquals(1, second.pics)
        assertEquals(35_000L, second.picMinUs)
        assertEquals(35_000L, second.lookMinUs)
    }

    /** After a jump the old picture is gone: it must not count as judged with whatever it said last. */
    @Test fun aJumpForgetsThePictureBeingJudged() {
        late.look(-40_000, atMs(0))
        late.reset()
        late.look(45_000, atMs(500))
        late.look(61_700, atMs(500))
        val second = late.take()
        assertEquals(1, second.pics)
        assertEquals(45_000L, second.picMinUs)
        assertEquals(0, second.late8)
    }

    @Test fun picturesShownAllTheSameAreCounted() {
        late.forced(); late.forced()
        assertEquals(2, late.take().forced)
        assertEquals(0, late.take().forced)
    }

    /** Nobody may be reading (smoothing off): what is kept stays small, and the counts stay right. */
    @Test fun withoutAReaderItKeepsCountingAndStaysSmall() {
        var now = 0L
        repeat(100_000) { late.look(40_000, atMs(now)); now += 17 } // each look is a new picture, 17 ms on
        val second = late.take()
        assertEquals(100_000, second.looks)
        assertEquals(99_999, second.pics)
        assertEquals(40_000L, second.picMedUs)
        assertEquals(true, late.kept <= Lateness.KEEP)
    }
}
