package com.deepak.videolibrary.player

import com.deepak.videolibrary.SavedSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sizes that were too much for a device, kept from one film to the next. */
class KeptSizesTest {
    private val prefs = SavedSettings()
    private fun kept(appVersion: Long = 1800) = KeptSizes(prefs, appVersion)
    private val at900 = 1600L * 900
    private val at1080 = 1920L * 1080

    @Test fun aSizeThatFailedIsKeptAcrossAppUpdates() {
        assertTrue(kept(1800).keep(hdr = false, pixels = at1080))
        assertEquals(at1080, kept(1801).failed(hdr = false))
    }

    /** Settled, not tried any more: that ends with the next app version, so the size is tried once again then. */
    @Test fun thatASizeIsNotTriedAnyMoreHoldsForOneAppVersion() {
        kept(1800).keep(hdr = false, pixels = at1080)
        kept(1800).settle(hdr = false)
        assertTrue(kept(1800).settled(hdr = false))
        assertFalse(kept(1801).settled(hdr = false))
    }

    @Test fun onlyASmallerSizeTakesThePlaceOfOneThatIsKept() {
        assertTrue(kept().keep(hdr = false, pixels = at1080))
        assertFalse(kept().keep(hdr = false, pixels = at1080))
        assertFalse(kept().keep(hdr = false, pixels = 2560L * 1440))
        assertTrue(kept().keep(hdr = false, pixels = at900))
        assertFalse("not known, or not the engine's doing", kept().keep(hdr = false, pixels = 0))
    }

    @Test fun hdrFilmsAndTheOthersAreKeptApart() {
        kept().keep(hdr = true, pixels = at900)
        assertEquals(0L, kept().failed(hdr = false))
        assertEquals(at900, kept().failed(hdr = true))
    }

    @Test fun aSizeThatHoldsNowIsForgotten() {
        kept().keep(hdr = false, pixels = at900)
        kept().settle(hdr = false)
        kept().forget(hdr = false)
        assertTrue(prefs.values.isEmpty())
    }
}
