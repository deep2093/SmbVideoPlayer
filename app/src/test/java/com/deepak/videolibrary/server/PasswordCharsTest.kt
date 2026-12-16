package com.deepak.videolibrary.server

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PasswordCharsTest {
    @Test fun roundTripsUnicode() {
        for (sample in listOf("", "sample", "pässwörd€", "日本 🎬")) {
            val bytes = utf8Bytes(sample.toCharArray())
            assertArrayEquals(sample, sample.toByteArray(Charsets.UTF_8), bytes)
            assertEquals(sample, String(utf8Chars(bytes)))
        }
    }

    @Test fun leavesTheCallersArrayAsItIs() {
        val chars = "sample".toCharArray()
        val bytes = utf8Bytes(chars)
        utf8Chars(bytes)
        assertEquals("sample", String(chars))
        assertArrayEquals("sample".toByteArray(), bytes)
    }
}
