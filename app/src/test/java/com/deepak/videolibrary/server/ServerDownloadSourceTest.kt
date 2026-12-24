package com.deepak.videolibrary.server

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

class ServerDownloadSourceTest {
    private val data = ByteArray(1_000_000) { (it * 13 + 5).toByte() }
    private val asked = mutableListOf<Long>()
    private val openedAt = mutableListOf<Long>()
    private var disk = ByteArrayOutputStream()
    private var lastProgress = -1L

    /** A server that answers a range request with 206 (or always 200 when [ranges] is false), cut at [cut] bytes. */
    private fun server(ranges: Boolean = true, cut: Int = data.size) = ServerDownloadSource { from ->
        asked += from
        if (ranges && from > 0) 206 to ByteArrayInputStream(data.copyOfRange(from.toInt(), cut))
        else 200 to ByteArrayInputStream(data.copyOfRange(0, cut))
    }

    /** The device file: opened at 0 it starts empty; opened further on it appends. */
    private fun out(offset: Long): OutputStream {
        openedAt += offset
        if (offset == 0L) disk = ByteArrayOutputStream()
        assertEquals(offset, disk.size().toLong())
        return disk
    }

    private fun alreadyOnDisk(bytes: Int) {
        disk.write(data, 0, bytes)
    }

    @Test
    fun freshDownloadCopiesEverything() {
        val done = server().copyTo(0, data.size.toLong(), ::out) { position, _ -> lastProgress = position }
        assertEquals(data.size.toLong(), done)
        assertEquals(listOf(0L), asked)
        assertEquals(listOf(0L), openedAt)
        assertArrayEquals(data, disk.toByteArray())
        assertEquals(data.size.toLong(), lastProgress)
    }

    @Test
    fun resumeAsksFromTheExistingSize() {
        alreadyOnDisk(300_000)
        val done = server().copyTo(300_000, data.size.toLong(), ::out) { position, _ -> lastProgress = position }
        assertEquals(data.size.toLong(), done)
        assertEquals(listOf(300_000L), asked)
        assertEquals(listOf(300_000L), openedAt)
        assertArrayEquals(data, disk.toByteArray())
    }

    @Test
    fun aWholeFileReplyStartsAgain() {
        alreadyOnDisk(300_000)
        val done = server(ranges = false).copyTo(300_000, data.size.toLong(), ::out) { position, _ -> lastProgress = position }
        assertEquals(data.size.toLong(), done)
        assertEquals(listOf(0L), openedAt)
        assertArrayEquals(data, disk.toByteArray())
    }

    @Test
    fun shortBodyIsAnError() {
        val source = server(cut = 600_000)
        assertThrows(IOException::class.java) {
            source.copyTo(0, data.size.toLong(), ::out) { position, _ -> lastProgress = position }
        }
        assertArrayEquals(data.copyOfRange(0, 600_000), disk.toByteArray())
        assertEquals(600_000L, lastProgress)
    }

    @Test
    fun anotherStatusIsNotFromTheServer() {
        val source = ServerDownloadSource { 404 to ByteArrayInputStream(ByteArray(0)) }
        val error = assertThrows(NotFromServer::class.java) { source.copyTo(0, 10, ::out) { _, _ -> } }
        assertEquals(404, error.status)
        assertEquals(emptyList<Long>(), openedAt)
    }

    @Test
    fun completeFileNeedsNoRequest() {
        alreadyOnDisk(data.size)
        assertEquals(data.size.toLong(), server().copyTo(data.size.toLong(), data.size.toLong(), ::out) { _, _ -> })
        assertEquals(emptyList<Long>(), asked)
        assertEquals(emptyList<Long>(), openedAt)
    }

    /** The library knows a film with 0 bytes, listed while it was still being put on the drive: the server is asked all the same. */
    @Test
    fun aFilmWithoutASizeIsAskedForToo() {
        assertThrows(NotFromServer::class.java) { server().copyTo(0, 0, ::out) { _, _ -> } }
        assertEquals(listOf(0L), asked)
        assertEquals("a film that is empty stays empty", 0L, server(cut = 0).copyTo(0, 0, ::out) { _, _ -> })
        assertEquals(0, disk.size())
    }

    @Test
    fun aLongerFileIsNotCutShort() {
        val longer = ServerDownloadSource { 200 to ByteArrayInputStream(data + ByteArray(10)) }
        assertThrows(NotFromServer::class.java) { longer.copyTo(0, data.size.toLong(), ::out) { _, _ -> } }
    }
}
