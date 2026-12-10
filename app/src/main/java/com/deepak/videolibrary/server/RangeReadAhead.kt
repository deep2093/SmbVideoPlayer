package com.deepak.videolibrary.server

import java.io.EOFException

/**
 * Serves small reads from one fetched chunk of a remote file; a read outside the chunk fetches a new one.
 * Not thread-safe: the proxy descriptor calls it from its one reader thread.
 */
class RangeReadAhead(
    size: Long,
    private val fetch: (offset: Long, length: Int) -> ByteArray,
    private val chunk: Int = 1 shl 20,
) {
    private val fileSize = size
    private var start = 0L
    private var block = ByteArray(0)

    /** Copies up to [size] bytes at [offset] into [into]; returns the count, 0 at or past the end. */
    fun read(offset: Long, size: Int, into: ByteArray): Int {
        val wanted = minOf(size.toLong(), into.size.toLong(), (fileSize - offset).coerceAtLeast(0)).toInt()
        var done = 0
        while (done < wanted) {
            val at = offset + done
            if (at < start || at >= start + block.size) {
                val length = minOf(chunk.toLong(), fileSize - at).toInt()
                val fetched = fetch(at, length)
                if (fetched.isEmpty()) throw EOFException("File ended before its size")
                start = at
                block = fetched
            }
            val from = (at - start).toInt()
            val count = minOf(wanted - done, block.size - from)
            block.copyInto(into, done, from, from + count)
            done += count
        }
        return done
    }
}
