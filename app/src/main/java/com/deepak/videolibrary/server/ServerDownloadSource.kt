package com.deepak.videolibrary.server

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * The server answered, but not with this file as the library knows it (a status, or another size): use SMB. [forNow]: only at the
 * moment, as the server is stopping or its own drive isn't ready.
 */
class NotFromServer(val status: Int, message: String, val forNow: Boolean = false) : IOException(message)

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
        // Every byte is already on the device (stopped just before it was marked done): nothing to ask for. The library may know a
        // film with 0 bytes, listed while it was still being put on the drive: then the server says what it has by now.
        if (size > 0 && existing >= size) return existing
        val (status, body) = open(existing)
        body.use { input ->
            val start = when (status) {
                206 -> existing
                200 -> 0L
                else -> throw NotFromServer(status, "The server replied $status")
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
            // More bytes than the library knows of: the file changed on the drive; never keep a cut copy.
            if (input.read() != -1) throw NotFromServer(status, "The file on the server has another size")
            return position
        }
    }

    private companion object {
        const val CHUNK = 256 * 1024
    }
}
