package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiFit
import com.skywing.client.connect.KIT_API_VERSION
import com.skywing.client.connect.apiFit
import com.skywing.client.skywing.ArtworkApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** The kit 0.5.2 is on the app's classpath and is the API version the app is built for (Phase 3B, D-105). */
class KitLinkTest {
    @Test fun kitApiIsOneFour() {
        assertEquals("1.4", KIT_API_VERSION)
    }

    @Test fun serverOfTheSameApiFits() {
        assertEquals(ApiFit.FITS, apiFit("1.4"))
    }

    @Test fun kitHasTheNameMove() {
        assertNotNull(ArtworkApi::moveName)
    }
}
