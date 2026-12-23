package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiFit
import com.skywing.client.connect.KIT_API_VERSION
import com.skywing.client.connect.apiFit
import com.skywing.client.skywing.ArtworkApi
import com.skywing.client.skywing.PlaybackApi
import com.skywing.client.skywing.chooseQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** The kit 0.10.0 is on the app's classpath and is the API version the app is built for (Phase 6C). */
class KitLinkTest {
    @Test fun kitApiIsOneEight() {
        assertEquals("1.8", KIT_API_VERSION)
    }

    @Test fun serverOfTheSameApiFits() {
        assertEquals(ApiFit.FITS, apiFit("1.8"))
    }

    /** The app decides what that means: such a server goes on working (D-149). */
    @Test fun theKitCallsTheServerBeforeTooOld() {
        assertEquals(ApiFit.SERVER_TOO_OLD, apiFit("1.7"))
    }

    @Test fun kitHasTheNameMove() {
        assertNotNull(ArtworkApi::moveName)
    }

    @Test fun kitHasPlayback() {
        assertNotNull(PlaybackApi::choices)
        assertNotNull(::chooseQuality)
    }
}
