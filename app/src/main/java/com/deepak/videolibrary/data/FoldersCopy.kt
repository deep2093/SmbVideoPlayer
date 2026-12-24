package com.deepak.videolibrary.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * The library's folders as they were before all devices shared them (Phase 6C, D-206): the app's own backup, which holds
 * both kinds of folders, beside [file]. Settings > Backup can bring them back. Who stops using the server and attaches
 * again later has a second one, from right before the last time; the first always stays.
 *
 * When a copy was made, and for which attachment, is in its name: Android 10 gives a file's time in whole seconds only.
 */
class FoldersCopy(private val file: File, private val clock: () -> Long = System::currentTimeMillis, private val write: suspend () -> String) {
    private val base = file.nameWithoutExtension
    private val named = Regex(Regex.escape(base) + "(-again)?(?:-(\\d+)-(\\d+))?\\.json")

    /** [attachedAt] is null for one from before the times were in the name; then [madeAt] is the file's own. */
    private class Copy(val file: File, val again: Boolean, val madeAt: Long, val attachedAt: Long?) {
        fun isFor(attached: Long) = if (attachedAt != null) attachedAt == attached else madeAt / SECOND >= attached / SECOND
    }

    /** The first one first. */
    private fun copies(): List<Copy> = file.parentFile?.listFiles().orEmpty().mapNotNull { found ->
        val (again, made, attached) = named.matchEntire(found.name)?.destructured ?: return@mapNotNull null
        Copy(found, again.isNotEmpty(), made.toLongOrNull() ?: found.lastModified(), attached.toLongOrNull())
    }.sortedWith(compareBy({ it.again }, { it.madeAt }))

    /** Makes the copy for the library attached at [attachedAt], once, or fails. */
    suspend fun keep(attachedAt: Long) {
        val there = copies()
        if (there.any { it.isFor(attachedAt) }) return
        val text = write()
        var madeAt = clock()
        while (there.any { it.madeAt == madeAt }) madeAt++
        val temporary = File(file.parentFile, "$base.tmp")
        FileOutputStream(temporary).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        val again = there.any { !it.again }
        if (!temporary.renameTo(File(file.parentFile, "$base${if (again) "-again" else ""}-$madeAt-$attachedAt.json"))) {
            temporary.delete()
            throw IOException("The copy of the folders could not be saved")
        }
        // Only now, so there is always one: the second one of the time before.
        if (again) there.filter { it.again }.forEach { it.file.delete() }
    }

    /** When each copy was made, the first one first. */
    fun madeAt(): List<Long> = copies().map { it.madeAt }

    /** The copy that was made at [madeAt]. */
    fun text(madeAt: Long): String = copies().first { it.madeAt == madeAt }.file.readText(Charsets.UTF_8)

    private companion object {
        const val SECOND = 1_000L
    }
}
