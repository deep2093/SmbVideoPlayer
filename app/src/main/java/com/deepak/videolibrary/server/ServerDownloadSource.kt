package com.deepak.videolibrary.server

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Copies one file from the server to the device. [open] asks the server from a byte on (a `Range` request past 0)
 * and gives the HTTP status and body.
 */
class ServerDownloadSource(private val open: (fromByte: Long) -> Pair<Int, InputStream>) {
    /**
     * Copies from [existing] on; a 200 to a range request starts again from 0; returns the bytes now on disk.
     * [out] opens the device file at an offset (0 starts it again); [onProgress] gets the bytes written so far
     * after each write. A body shorter than [size] is an [IOException], with the bytes so far kept on disk.
     */
    fun copyTo(existing: Long, size: Long, out: (offset: Long) -> OutputStream, onProgress: (Long, Long) -> Unit): Long {
        val (status, body) = open(existing)
        body.use { input ->
            val start = when (status) {
                206 -> existing
                200 -> 0L
                else -> throw IOException("The server replied $status")
            }
            var position = start
            out(start).use { output ->
                val buffer = ByteArray(CHUNK)
                while (position < size) {
                    val n = input.read(buffer, 0, minOf(CHUNK.toLong(), size - position).toInt())
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    position += n
                    onProgress(position, size)
                }
            }
            if (position < size) throw IOException("The file ended early on the server")
            return position
        }
    }

    private companion object {
        const val CHUNK = 256 * 1024
    }
}
