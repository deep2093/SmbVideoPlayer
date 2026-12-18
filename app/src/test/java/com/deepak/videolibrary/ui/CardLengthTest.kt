package com.deepak.videolibrary.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Phase 4C (D-132): a card shows the server's length when watch history has none, as the banner already does. */
class CardLengthTest {
    @Test fun watchHistoryComesFirst() {
        assertEquals(90_000L, cardLengthMs(historyMs = 90_000L, serverMs = 125_000L, savedMs = 60_000L))
    }

    @Test fun theServersLengthComesBeforeThePhones() {
        assertEquals(125_000L, cardLengthMs(historyMs = null, serverMs = 125_000L, savedMs = 60_000L))
        assertEquals(125_000L, cardLengthMs(historyMs = 0L, serverMs = 125_000L, savedMs = null))
    }

    @Test fun thePhonesSavedLengthWhenNothingElse() {
        assertEquals(60_000L, cardLengthMs(historyMs = 0L, serverMs = null, savedMs = 60_000L))
    }

    @Test fun noLengthIsZero() {
        assertEquals(0L, cardLengthMs(historyMs = null, serverMs = 0L, savedMs = null))
    }
}
