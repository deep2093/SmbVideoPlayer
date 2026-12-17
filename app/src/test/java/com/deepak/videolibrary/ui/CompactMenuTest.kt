package com.deepak.videolibrary.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The long-press menu rule (design phase, owner 2026-12-14): at most five lines, the rest behind "More…". */
class CompactMenuTest {
    @Test fun fiveOrFewerShowWhole() {
        assertEquals(listOf("a", "b", "c", "d", "e") to emptyList<String>(), menuLines(listOf("a", "b", "c", "d", "e")))
        assertEquals(listOf("a") to emptyList<String>(), menuLines(listOf("a")))
    }

    @Test fun moreThanFiveShowFourThenMore() {
        assertEquals(listOf("a", "b", "c", "d") to listOf("e", "f"), menuLines(listOf("a", "b", "c", "d", "e", "f")))
    }
}
