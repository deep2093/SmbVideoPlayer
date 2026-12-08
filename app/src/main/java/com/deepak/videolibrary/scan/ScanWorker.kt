package com.deepak.videolibrary.scan

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.deepak.videolibrary.ServiceLocator
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

class ScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val requested = inputData
            .getString(KEY_MODE)
            ?.let { runCatching { ScanMode.valueOf(it) }.getOrNull() }
            ?: return Result.failure()

        val services = ServiceLocator.get(applicationContext)
        // Attached to SkyWing Server: the server scans this library; the app never scans the drive itself (doc 06 section 4).
        if (services.server != null) return Result.success()
        val saved = services.settings.load()
        if (saved.host.isBlank() || saved.share.isBlank()) return Result.failure()
        if (com.deepak.videolibrary.settings.LibraryIdentity.of(saved) != services.libraryId) {
            return if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        }
        val profile = services.settings.toProfile(saved)
        val expected = inputData.getString("libraryId")
        if (expected != null && expected != services.libraryId) return Result.failure()
        // Remote access (VPN up): scans start only when you ask (Refresh, adding folders); the 12-hour refresh waits
        // until you are home. Thumbnails and length reading (which open the video files) wait too.
        val remote = com.deepak.videolibrary.metadata.RemoteAccess.active(applicationContext)
        if (remote && !inputData.getBoolean("manual", false)) return Result.success()

        try {
            setForeground(WorkNotifications.info(applicationContext, 1, "Scanning your video library"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not allowed to run as a foreground service right now; carry on as a normal worker.
        }

        // The repository binds retry ownership to the exact persisted scan session.
        val completed = coroutineScope {
            val scan = async { services.scanRepository.run(requested, profile, id.toString()) }
            // Thumbnails are made while the scan is still running, so artwork appears progressively.
            val thumbs = async { if (remote) true else services.thumbnails.run(profile) { scan.isCompleted } }
            val ok = scan.await()
            if (!thumbs.await()) com.deepak.videolibrary.thumbs.ThumbnailWorker.enqueue(applicationContext, services.libraryId)
            ok
        }
        // Lengths for videos that have none saved yet: read once, then never again.
        if (completed && !remote) runCatching { services.lengthBackfill.run(profile) }.onFailure { if (it is CancellationException) throw it }
        // After every finished scan, look up what is new or still missing and apply it.
        val finished = completed || services.db.dao().pendingCountNow() == 0
        if (finished) com.deepak.videolibrary.metadata.MissingArtworkLookup.start(applicationContext, services, recheck = false)
        // An unfinished scan is tried again at most twice. After that it waits until you press Refresh, so a drive that
        // is asleep or unreachable is not woken again and again in the background.
        return if (finished) Result.success() else if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
    }

    companion object {
        const val UNIQUE_NAME = "library_scan"
        fun name(id: String) = "$UNIQUE_NAME:$id"
        private const val KEY_MODE = "mode"
        private const val MAX_RETRIES = 2

        /** [manual]: you asked for it (Refresh, adding folders), so it also runs over remote access (VPN). */
        fun enqueue(context: Context, mode: ScanMode, afterCurrent: Boolean = false, libraryId: String = ServiceLocator.get(context).libraryId, manual: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<ScanWorker>()
                .setInputData(androidx.work.workDataOf("libraryId" to libraryId, "mode" to mode.name, "manual" to manual))
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                ).build()
            WorkManager
                .getInstance(context)
                .enqueueUniqueWork(name(libraryId), if(afterCurrent) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(name(ServiceLocator.get(context).libraryId))
        }
    }
}
