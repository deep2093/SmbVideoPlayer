package com.deepak.videolibrary.server

import com.skywing.client.android.ByteStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Bytes in one file, written whole or not at all (a temporary file, synced, then renamed over the old one). Holds the
 * token the kit has already sealed with a Keystore key (D-080), so a crash mid-write never leaves half a token.
 */
class FileByteStore(private val file: File) : ByteStore {
    private val temporary get() = File(file.parentFile, file.name + ".tmp")

    @Synchronized
    override fun read(): ByteArray? = if (file.isFile) file.readBytes() else null

    @Synchronized
    override fun write(bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val next = temporary
        FileOutputStream(next).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (!next.renameTo(file)) {
            next.delete()
            throw IOException("Could not save ${file.name}")
        }
    }

    @Synchronized
    override fun clear() {
        temporary.delete()
        if (file.exists() && !file.delete()) throw IOException("Could not delete ${file.name}")
    }

    override fun toString(): String = "FileByteStore(${file.name})"
}
