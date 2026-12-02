package com.deepak.videolibrary.smb

import org.junit.Assert.assertEquals
import org.junit.Test

class HostFallbackTest {
    @Test fun parsesCommaSpaceAndSmbForms() {
        assertEquals(listOf("192.0.2.249", "nas.local"), HostFallback.parse(" 192.0.2.249,  smb://nas.local/share ; 192.0.2.249"))
        assertEquals(emptyList<String>(), HostFallback.parse("  "))
    }

    @Test fun lastAnsweredGoesFirstThenTheMainAddress() {
        assertEquals(listOf("192.0.2.250", "192.0.2.249"), HostFallback.order("192.0.2.250", listOf("192.0.2.249"), null))
        assertEquals(listOf("192.0.2.249", "192.0.2.250"), HostFallback.order("192.0.2.250", listOf("192.0.2.249"), "192.0.2.249"))
        assertEquals(listOf("192.0.2.250", "192.0.2.249"), HostFallback.order("192.0.2.250", listOf("192.0.2.249"), "192.0.2.248"))
        HostFallback.remember("192.0.2.250", "192.0.2.249")
        assertEquals("192.0.2.249", HostFallback.lastAnswered("192.0.2.250"))
    }
}
