package com.deepak.videolibrary.server

import org.junit.Assert.assertEquals
import org.junit.Test

/** The link's speed is kept per network (Phase 5B, D-152): one measured on Wi-Fi is not used on mobile data. */
class PerNetworkTest {
    private var made = 0
    private val kept = PerNetwork { ++made }

    @Test fun theFirstNetworkIsOnlyNoted() {
        assertEquals(1, kept.current)
        kept.on(7)
        assertEquals(1, kept.current)
    }

    @Test fun theSameNetworkKeepsIt() {
        kept.on(7)
        kept.on(7)
        assertEquals(1, kept.current)
    }

    @Test fun anotherNetworkStartsAgain() {
        kept.on(7)
        kept.on(8)
        assertEquals(2, kept.current)
        kept.on(7)
        assertEquals(3, kept.current)
    }
}
