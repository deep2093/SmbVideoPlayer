package com.deepak.videolibrary.server

import com.skywing.client.connect.Address
import com.skywing.client.skywing.ChoiceReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AwayNoteTest {
    @Test
    fun homeNeverShowsIt() {
        assertFalse(mayPauseAway(3_125_000_000L, 1_000_000L, Address.HOME))
    }

    @Test
    fun twentyFiveMbitAwayShowsIt() {
        assertTrue(mayPauseAway(3_125_000_000L, 1_000_000L, Address.OUTSIDE))
    }

    @Test
    fun eightMbitAwayDoesNot() {
        assertFalse(mayPauseAway(3_089_588_495L, 2_952_000L, Address.OUTSIDE))
    }

    /** Phase 5B: the link was measured and has room for it. */
    @Test
    fun anOriginalThatFitsShowsNoNote() {
        assertFalse(mayPauseAway(3_125_000_000L, 1_000_000L, Address.OUTSIDE, ChoiceReason.FITS))
        assertTrue(mayPauseAway(3_125_000_000L, 1_000_000L, Address.OUTSIDE, ChoiceReason.ONLY_ORIGINAL))
    }

    @Test
    fun theNoteSaysFullSize() = assertEquals("This video may pause away from home: it plays at full size", AWAY_NOTE_TEXT)

    @Test
    fun noDurationNoNote() {
        assertFalse(mayPauseAway(3_125_000_000L, null, Address.OUTSIDE))
        assertFalse(mayPauseAway(3_125_000_000L, 0L, Address.OUTSIDE))
    }

    @Test
    fun eachServerIdShowsOnce() {
        val first = awayNoteKept(emptyList(), "id-1")
        assertEquals(listOf("id-1"), first)
        assertNull(awayNoteKept(first!!, "id-1"))
        assertEquals(listOf("id-1", "id-2"), awayNoteKept(first, "id-2"))
    }

    @Test
    fun onlyTheLast500AreKept() {
        val full = (1..500).map { "id-$it" }
        val next = awayNoteKept(full, "id-501")
        assertNotNull(next)
        assertEquals(500, next!!.size)
        assertEquals("id-2", next.first())
        assertEquals("id-501", next.last())
        assertNotNull(awayNoteKept(next, "id-1"))
    }
}
