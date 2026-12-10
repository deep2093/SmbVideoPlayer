package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiFit
import com.skywing.client.connect.KIT_API_VERSION
import com.skywing.client.connect.apiFit
import org.junit.Assert.assertEquals
import org.junit.Test

/** The kit 0.4.0 is on the app's classpath and is the API version the app is built for. */
class KitLinkTest {
    @Test fun kitApiIsOneThree() {
        assertEquals("1.3", KIT_API_VERSION)
    }

    @Test fun serverOfTheSameApiFits() {
        assertEquals(ApiFit.FITS, apiFit("1.3"))
    }
}
