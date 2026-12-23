package com.deepak.videolibrary.downloads

import android.content.ContentResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the Downloads page does to its list (D-172). A file that isn't finished goes with its entry; a finished one stays on the device. */
class DownloadQueue(private val dao: DownloadDao, resolver: ContentResolver) {
    private val files = DownloadFiles(resolver)

    suspend fun cancel(id: Long) {
        dao.cancel(listOf(id))
        dropCancelled()
    }

    suspend fun cancelAll() {
        dao.cancelAll()
        dropCancelled()
    }

    /** From the beginning. False when there is nothing to try again. */
    suspend fun retry(id: Long): Boolean {
        dropUnfinished(id)
        return dao.retry(id) > 0
    }

    suspend fun remove(id: Long) {
        dropUnfinished(id)
        dao.remove(id)
    }

    /** One that is being copied takes its file along itself ([DownloadWorker]); for those that waited nobody else does. */
    private suspend fun dropCancelled() = withContext(Dispatchers.IO) {
        dao.cancelledWithFiles().forEach {
            files.deleteUnfinished(it.uri)
            dao.forgetFile(it.id)
        }
    }

    private suspend fun dropUnfinished(id: Long) = withContext(Dispatchers.IO) {
        val item = dao.get(id)
        if (item?.status == DownloadItem.FAILED || item?.status == DownloadItem.CANCELLED) files.deleteUnfinished(item.uri)
    }
}
