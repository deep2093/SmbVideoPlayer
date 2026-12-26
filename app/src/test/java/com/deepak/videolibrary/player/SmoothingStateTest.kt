package com.deepak.videolibrary.player

import com.deepak.videolibrary.SavedSettings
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

    // ---- What was picked before phones started at 900p ----

    private val prefs = SavedSettings()
    private fun pickedBefore(size: Int) { prefs.values["native_quality"] = size }

    /** 1080p was the size every device started at then, and a phone holds it for minutes only: it is set back, once. */
    @Test fun aLargerSizePickedBeforeIsSetBackOnAPhone() {
        for (size in 2..3) { pickedBefore(size); assertEquals(1, SmoothingState.size(prefs, phone)) }
    }

    @Test fun aSmallerSizePickedBeforeStaysOnAPhone() {
        for (size in 0..1) { pickedBefore(size); assertEquals(size, SmoothingState.size(prefs, phone)) }
    }

    @Test fun onATabletWhatWasPickedBeforeStays() {
        for (size in 0..3) { pickedBefore(size); assertEquals(size, SmoothingState.size(prefs, tablet)) }
    }

    /** Whoever picks a size from now on gets it, whatever was picked before, and after every update. */
    @Test fun whatIsPickedFromNowOnStays() {
        for (before in listOf(null, 0, 3)) for (size in 0..3) {
            prefs.values.clear()
            before?.let(::pickedBefore)
            SmoothingState.pick(prefs, size)
            assertEquals("$size after $before", size, SmoothingState.size(prefs, phone))
            assertEquals("$size after $before", size, SmoothingState.size(prefs, tablet))
        }
    }

    @Test fun aSavedSizeThatDoesNotExistIsTheNearestOne() {
        assertEquals(3, SmoothingState.startSize(picked = 9, shortSideDp = phone))
        assertEquals(0, SmoothingState.startSize(picked = -1, shortSideDp = tablet))
    }
}
