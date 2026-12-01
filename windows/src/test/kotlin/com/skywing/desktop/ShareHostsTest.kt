package com.skywing.desktop

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ShareHostsTest {
    private val main = "192.0.2.250"
    private val other = "192.0.2.249"
    private val viaMain = """\\192.0.2.250\USB\a.mp4"""
    private val viaOther = """\\192.0.2.249\USB\a.mp4"""

    @AfterTest
    fun reset() {
        ShareHosts.register("""\\$main\USB""", "")
        ShareHosts.remember(main, main)
    }

    @Test
    fun anOtherAddressIsFiledUnderTheMainOne() {
        ShareHosts.register("""\\$main\USB""", other)
        assertEquals(viaMain, ShareHosts.canonical(viaOther))
    }

    @Test
    fun aPathIsReachedThroughTheAddressThatAnswered() {
        ShareHosts.remember(main, other)
        assertEquals(viaOther, ShareHosts.reachable(viaMain))
    }

    @Test
    fun aPictureKeepsItsNameUnderAnOtherAddress() {
        ShareHosts.register("""\\$main\USB""", other)
        assertEquals(ThumbnailStore.keyOf(viaMain, 5L), ThumbnailStore.keyOf(viaOther, 5L))
    }
}
