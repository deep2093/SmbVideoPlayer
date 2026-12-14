package com.deepak.videolibrary.server

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Seek-bar stills that reach the app while a video is open still show (owner, 2026-12-14). */
class StillsSourceTest {
    @Test fun stillsThatArriveAfterOpeningShowWhenDragging() = runBlocking {
        var version: Long? = null
        val asked = mutableListOf<Triple<String, Long, Long>>()
        val source = stillsSource("item-1", { version }) { item, v, at -> asked += Triple(item, v, at); "still" }!!
        assertNull(source(5_000))
        version = 7
        assertEquals("still", source(12_000))
        assertEquals(listOf(Triple("item-1", 7L, 12_000L)), asked)
    }

    @Test fun aVideoTheServerDoesNotKnowHasNoStills() {
        assertNull(stillsSource<String>(null, { 7 }) { _, _, _ -> "still" })
    }
}
