package com.deepak.videolibrary.ui

import com.deepak.videolibrary.data.MatchFolderEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** "Add drive folders" (Phase 6C): the ticks are from its opening, and another device can change the cards meanwhile. */
class DriveChoiceTest {
    private fun card(path: String?) = MatchFolderEntity(connectionKey = "k", name = path ?: "Rule", term = "", sourcePath = path)
    private val one = card("Films/One")
    private val two = card("Films/Two")
    private val rule = card(null)

    @Test fun tickedAndUnticked() {
        val cards = listOf(one, two, rule)
        assertEquals(setOf("Films/New") to listOf(two), driveChoice(cards, cards, setOf("Films/One", "Films/New")))
        assertEquals("a card inside a ticked folder stays", setOf("Films") to emptyList<MatchFolderEntity>(), driveChoice(cards, cards, setOf("Films")))
    }

    @Test fun aCardThatCameIsNeitherTakenOffNorNew() {
        assertEquals(emptySet<String>() to emptyList<MatchFolderEntity>(), driveChoice(listOf(one), listOf(one, two), setOf("Films/One")))
        assertEquals("ticked too: it has its card", emptySet<String>() to emptyList<MatchFolderEntity>(), driveChoice(listOf(one), listOf(one, two), setOf("Films/One", "Films/Two")))
    }

    @Test fun aCardThatWentIsNotMadeAgain() {
        assertEquals(emptySet<String>() to emptyList<MatchFolderEntity>(), driveChoice(listOf(one, two), listOf(one), setOf("Films/One", "Films/Two")))
    }
}
