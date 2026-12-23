package com.deepak.videolibrary.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where an interrupted download goes on (D-172). */
class ResumeFromTest {
    @Test fun itGoesOnAtTheSavedPlace() {
        assertEquals(400L, resumeFrom(onDevice = 400, saved = 400, sizeThen = 1_000, sizeNow = 1_000))
        assertEquals("nothing yet", 0L, resumeFrom(onDevice = 0, saved = 0, sizeThen = 1_000, sizeNow = 1_000))
        assertEquals("all of it", 1_000L, resumeFrom(onDevice = 1_000, saved = 1_000, sizeThen = 1_000, sizeNow = 1_000))
    }

    /** The place is saved a few times a second: at a drop there is a little more on the device. */
    @Test fun aLittleMoreOnTheDeviceIsNoReasonToStartAgain() {
        assertEquals(400L, resumeFrom(onDevice = 650, saved = 400, sizeThen = 1_000, sizeNow = 1_000))
        assertEquals(0L, resumeFrom(onDevice = 250, saved = 0, sizeThen = 1_000, sizeNow = 1_000))
    }

    @Test fun lessOnTheDeviceThanWasSavedStartsAgain() {
        assertNull(resumeFrom(onDevice = 399, saved = 400, sizeThen = 1_000, sizeNow = 1_000))
    }

    /** Two films in one file would be worse than starting again. */
    @Test fun aFilmOfAnotherSizeByNowStartsAgain() {
        assertNull(resumeFrom(onDevice = 400, saved = 400, sizeThen = 1_000, sizeNow = 1_200))
        assertNull(resumeFrom(onDevice = 400, saved = 400, sizeThen = 1_000, sizeNow = 900))
    }
}
