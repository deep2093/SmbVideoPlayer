package com.deepak.videolibrary.downloads

import android.content.ContentResolver
import android.net.Uri
import android.provider.MediaStore
import android.system.Os

/**
 * Where an interrupted download goes on: at the place that was saved last. A little more is often on the device by then, and is
 * written again. Null is from the beginning: there is less than was saved, or the film has another size by now.
 */
internal fun resumeFrom(onDevice: Long, saved: Long, sizeThen: Long, sizeNow: Long): Long? = saved.takeIf { it <= onDevice && sizeThen == sizeNow }

/**
 * The files of the downloads on this device (D-172). Until one is whole it is hidden from other apps, and that is how a finished one
 * is told apart: the address of an old entry may be that of another file by now, as Android can give a number twice.
 */
internal class DownloadFiles(private val resolver: ContentResolver) {
    /** The file of [item], cut back to the place it goes on at, and that place. Null: it starts again, and what there was is gone. */
    fun resume(item: DownloadItem, sizeNow: Long): Pair<Uri, Long>? {
        val uri = item.uri?.let(Uri::parse) ?: return null
        val place = runCatching {
            resolver.openFileDescriptor(uri, "rw")?.use { file ->
                val length = file.statSize
                resumeFrom(length, item.bytesDone, item.size, sizeNow)?.takeIf { it == length || isUnfinished(uri) }?.also {
                    if (it < length) Os.ftruncate(file.fileDescriptor, it)
                }
            }
        }.getOrNull()
        if (place == null) deleteUnfinished(item.uri)
        return place?.let { uri to it }
    }

    private fun isUnfinished(uri: Uri): Boolean =
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.IS_PENDING), null, null, null)?.use { it.moveToFirst() && it.getInt(0) == 1 } == true

    /** A file that was written just now, whole or not. */
    fun delete(uri: Uri) {
        runCatching { resolver.delete(uri, null, null) }
    }

    /** The file of an entry, unless it is finished: those stay on the device. */
    fun deleteUnfinished(uri: String?) {
        if (uri != null) runCatching { resolver.delete(Uri.parse(uri), "${MediaStore.MediaColumns.IS_PENDING} = 1", null) }
    }
}
