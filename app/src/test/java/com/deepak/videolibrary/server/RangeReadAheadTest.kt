package com.deepak.videolibrary.server

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class RangeReadAheadTest {
    private val data = ByteArray(5 shl 20) { (it * 31 + 7).toByte() }
    private var fetches = 0
    private val reader = RangeReadAhead(data.size.toLong(), { offset, length ->
        fetches++
        data.copyOfRange(offset.toInt(), offset.toInt() + length)
    })

    @Test
    fun readsTheRightBytes() {
        val into = ByteArray(4096)
        assertEquals(4096, reader.read(1000, 4096, into))
        assertArrayEquals(data.copyOfRange(1000, 5096), into)
        val across = ByteArray(8192)
        val start = (1 shl 20) - 100L
        assertEquals(8192, reader.read(start, 8192, across))
        assertArrayEquals(data.copyOfRange(start.toInt(), start.toInt() + 8192), across)
    }

    @Test
    fun oneFetchServesManySmallReads() {
        val into = ByteArray(4096)
        for (i in 0 until 100) reader.read(i * 4096L, 4096, into)
        assertEquals(1, fetches)
    }

    @Test
    fun readPastTheEndReturnsWhatIsLeft() {
        val into = ByteArray(4096)
        assertEquals(100, reader.read(data.size - 100L, 4096, into))
        assertArrayEquals(data.copyOfRange(data.size - 100, data.size), into.copyOf(100))
        assertEquals(0, reader.read(data.size.toLong(), 10, into))
    }

    @Test
    fun seekBackFetchesAgain() {
        val into = ByteArray(4096)
        reader.read(3L shl 20, 4096, into)
        reader.read(0, 4096, into)
        assertEquals(2, fetches)
        assertArrayEquals(data.copyOfRange(0, 4096), into)
    }

    @Test
    fun fetchErrorReachesTheCaller() {
        val broken = RangeReadAhead(data.size.toLong(), { _, _ -> throw IOException("gone") })
        assertThrows(IOException::class.java) { broken.read(0, 4096, ByteArray(4096)) }
    }
}
