package com.deepak.videolibrary.server

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.thumbs.ThumbnailWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * The attached library's sync job (D-082, D-083): hides out, then the library and hides in, when the server is there.
 * Unique per library and appended, so a tap while one runs is never lost; a burst of taps does the work once.
 */
class ServerSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val libraryId = inputData.getString(KEY_LIBRARY) ?: return Result.failure()
        val services = ServiceLocator.get(applicationContext)
        if (services.libraryId != libraryId) return Result.failure()
        val server = services.server ?: return Result.success()
        val others = withContext(Dispatchers.IO) {
            WorkManager.getInstance(applicationContext).getWorkInfosForUniqueWork(name(libraryId)).get()
        }.map { it.id to it.state }
        if (stepAside(id, others)) return Result.success()

        if (!server.hub.checkedState().isUsableServer()) {
            val action = awayOutcome(queueEmpty = server.nothingWaiting(), attempt = runAttemptCount + 1)
            return if (action == SyncAction.RETRY) Result.retry() else Result.success()
        }
        server.session.renewIfDue()
        val started = System.currentTimeMillis()
        val run = server.syncAll()
        if (server.librarySink.takeNewRows() > 0 && server.smbAnswers.answers()) ThumbnailWorker.enqueue(applicationContext, libraryId)
        val action = syncOutcome(run, queueEmpty = server.nothingWaiting(started), attempt = runAttemptCount + 1)
        run.foldersStopped?.let { Log.w(TAG, "Folders step stopped: $it") }
        run.artworkStopped?.let { Log.w(TAG, "Artwork step stopped: $it") }
        server.record(SyncStatus(System.currentTimeMillis(), action, removed = action == SyncAction.REMOVED, stopped = run.stopped, folders = foldersProblem(run)))
        run.stopped?.let { Log.w(TAG, it) }
        return if (action == SyncAction.RETRY) Result.retry() else Result.success()
    }

    companion object {
        private const val TAG = "ServerSync"
        private const val KEY_LIBRARY = "libraryId"

        fun name(libraryId: String): String = "server_sync:$libraryId"

        fun enqueue(context: Context, libraryId: String) {
            val request = OneTimeWorkRequestBuilder<ServerSyncWorker>()
                .setInputData(workDataOf(KEY_LIBRARY to libraryId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(name(libraryId), ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        /** Another job of the same name already waits: it does the work, so this one ends at once. */
        fun stepAside(own: UUID, jobs: List<Pair<UUID, WorkInfo.State>>): Boolean =
            jobs.any { (id, state) -> id != own && (state == WorkInfo.State.ENQUEUED || state == WorkInfo.State.BLOCKED) }
    }
}
