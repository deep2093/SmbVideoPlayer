package com.deepak.videolibrary.server

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** A picture from the server is kept whole or not at all. */
class CopyAtMostTest {
    private val data = ByteArray(200_000) { (it * 7 + 3).toByte() }
    private val kept = ByteArrayOutputStream()

    private fun copy(limit: Int) = copyAtMost(ByteArrayInputStream(data), kept, limit.toLong())

    @Test fun aPictureOfTheLimitIsWhole() {
        assertTrue(copy(data.size))
        assertArrayEquals(data, kept.toByteArray())
    }

    @Test fun oneByteMoreIsRefused() = assertFalse(copy(data.size - 1))

    @Test fun nothingAtAllIsWholeToo() {
        assertTrue(copyAtMost(ByteArrayInputStream(ByteArray(0)), kept, 10))
        assertEquals(0, kept.size())
    }
}
