package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the smoothing starts from on a device: the size that was picked, or the one that suits the kind of device. */
class SmoothingStateTest {
    private val phone = 411f
    private val tablet = 753f

    @Test fun aPhoneStartsAt900pWhereNobodyPickedASize() = assertEquals(1, SmoothingState.startSize(picked = null, shortSideDp = phone))

    @Test fun aTabletStartsAt1080pWhereNobodyPickedASize() = assertEquals(2, SmoothingState.startSize(picked = null, shortSideDp = tablet))

    /** Android's own line between the two: 600 points at the short side. */
    @Test fun aTabletBeginsAt600Points() {
        assertEquals(1, SmoothingState.startSize(picked = null, shortSideDp = 599.9f))
        assertEquals(2, SmoothingState.startSize(picked = null, shortSideDp = 600f))
    }

    @Test fun aPickedSizeStaysOnEveryDevice() {
        for (picked in 0..3) for (side in listOf(phone, tablet)) assertEquals(picked, SmoothingState.startSize(picked, side))
    }

    @Test fun aSavedSizeThatDoesNotExistIsTheNearestOne() {
        assertEquals(3, SmoothingState.startSize(picked = 9, shortSideDp = phone))
        assertEquals(0, SmoothingState.startSize(picked = -1, shortSideDp = tablet))
    }
}
