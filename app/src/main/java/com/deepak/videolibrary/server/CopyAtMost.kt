package com.deepak.videolibrary.server

import java.io.InputStream
import java.io.OutputStream

/** Copies [input] to [output]; false when it holds more than [limit] bytes: what was written then isn't the whole. */
internal fun copyAtMost(input: InputStream, output: OutputStream, limit: Long): Boolean {
    val buffer = ByteArray(BUFFER)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read == -1) return true
        total += read
        if (total > limit) return false
        output.write(buffer, 0, read)
    }
}

private const val BUFFER = 64 * 1024
