package com.deepak.videolibrary.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * The library's folders as they were before all devices shared them (Phase 6C, D-206): the app's own backup, which holds
 * both kinds of folders, in [file]. Settings > Backup can bring them back.
 */
class FoldersCopy(private val file: File, private val write: suspend () -> String) {
    /** Makes the copy, or fails. One that is there stays: who attaches again because something looks wrong keeps the first. */
    suspend fun keep() {
        if (file.isFile) return
        val text = write()
        val temporary = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(temporary).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (!temporary.renameTo(file)) {
            temporary.delete()
            throw IOException("The copy of the folders could not be saved")
        }
    }

    /** When it was made, or null when there is none. */
    fun madeAt(): Long? = file.lastModified().takeIf { it > 0 && file.isFile }

    fun text(): String = file.readText(Charsets.UTF_8)
}
