package com.deepak.videolibrary.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pictures at the joint of two of the server's conversions (D-136): the picture may repeat there, and "60" has to stand it. */
class NativeSvpJoinTest {
    private val lastUs = 786_018_567L

    @Test fun theSamePictureOnceMoreIsLeftOut() = assertTrue(isAgain(lastUs, lastUs))

    @Test fun onePictureBackIsLeftOut() {
        assertTrue(isAgain(lastUs - 33_367, lastUs)) // 30000/1001 a second
        assertTrue(isAgain(lastUs - 41_708, lastUs)) // 24000/1001
    }

    @Test fun theNextPictureIsNot() = assertFalse(isAgain(lastUs + 1, lastUs))

    /** That is no joint but a jump without a flush: an error, as before. */
    @Test fun aJumpBackIsNot() = assertFalse(isAgain(lastUs - 1_000_000, lastUs))
}
