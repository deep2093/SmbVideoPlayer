package com.deepak.videolibrary.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * The library's folders as they were before all devices shared them (Phase 6C, D-206): the app's own backup, which holds
 * both kinds of folders, in [first]. Settings > Backup can bring them back. Who stops using the server and attaches again
 * later has a second one beside it, from right before the last time; the first always stays.
 */
class FoldersCopy(private val first: File, private val write: suspend () -> String) {
    private val again = File(first.parentFile, first.nameWithoutExtension + "-again.json")

    /** Makes the copy for the library attached at [attachedAt], once, or fails. */
    suspend fun keep(attachedAt: Long) {
        if (madeAt().any { it >= attachedAt }) return
        val file = if (first.isFile) again else first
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

    /** When each copy was made, the first one first. */
    fun madeAt(): List<Long> = listOf(first, again).filter { it.isFile }.map { it.lastModified() }

    /** The copy that was made at [madeAt]. */
    fun text(madeAt: Long): String = listOf(first, again).first { it.isFile && it.lastModified() == madeAt }.readText(Charsets.UTF_8)
}
