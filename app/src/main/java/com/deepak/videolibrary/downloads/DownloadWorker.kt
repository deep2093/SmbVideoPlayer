package com.deepak.videolibrary.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.server.NotFromServer
import com.deepak.videolibrary.server.PlaySource
import com.deepak.videolibrary.server.ServerDownloadSource
import com.deepak.videolibrary.server.ServerServices
import com.deepak.videolibrary.server.choosePlaySource
import com.deepak.videolibrary.server.safeErrorText
import com.deepak.videolibrary.settings.LibraryIdentity
import com.deepak.videolibrary.smb.SmbConnection
import com.deepak.videolibrary.smb.SmbErrors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.Request
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Copies queued files from the server into the device's Download/SkyWing folder, keeping folder structure.
 * One file at a time by default, up to four at once when the user chooses (each over its own connection); the rest
 * wait in the queue. Progress is saved as it goes, so the Downloads screen shows a live bar and an interrupted file
 * continues where it stopped. Nothing on the server is changed.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val dao = DownloadStore.dao(context)

    override suspend fun doWork(): Result {
        val services = ServiceLocator.get(applicationContext)
        val saved = services.settings.load()
        // Phase 4C (D-132): a server-only library has blank drive settings; its films come from the server.
        val serverOnly = services.server?.serverOnly == true
        val driveSaved = saved.host.isNotBlank() && saved.share.isNotBlank()
        if (!com.deepak.videolibrary.server.downloadsCanRun(driveSaved, serverOnly)) return Result.success()
        // Files of another saved server wait until that server is selected again.
        if (LibraryIdentity.of(saved) != services.libraryId) return Result.retry()
        val libraryId = services.libraryId
        dao.requeueInterrupted(libraryId)
        if (dao.queuedCount(libraryId) == 0) return Result.success()

        runCatching { setForeground(foreground("Preparing downloads", 0, 0)) }
        // Use the WireGuard tunnel when the server is only reachable through it (same rules as the app's own
        // automatic connect), and keep it up until the downloads finish.
        val vpn = com.deepak.videolibrary.vpn.WireGuardManager.get(applicationContext)
        try {
            vpn.autoConnect(respectBackoff = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Carry on: the server may be reachable directly.
        }
        val hold = vpn.beginPlayback()
        val profile = services.settings.toProfile(saved)
        val running = java.util.concurrent.ConcurrentHashMap<Long, LongArray>()
        var retryLater = false
        try {
            kotlinx.coroutines.coroutineScope {
                val finished = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.UNLIMITED)
                val jobs = HashMap<Long, kotlinx.coroutines.Job>()
                var lastNotice = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    jobs.entries.removeAll { !it.value.isActive }
                    // The number of files at a time is read each round, so a new setting applies to the next file.
                    val limit = DownloadPrefs.parallel(applicationContext)
                    while (!retryLater && jobs.size < limit) {
                        val item = dao.nextQueued(libraryId) ?: break
                        if (dao.markRunning(item.id) == 0) continue
                        running[item.id] = longArrayOf(item.bytesDone, item.size)
                        jobs[item.id] = launch {
                            try {
                                if (runOne(profile, item, running, serverOnly) == Outcome.RETRY_LATER) {
                                    retryLater = true
                                }
                            } finally {
                                running.remove(item.id)
                                finished.trySend(Unit)
                            }
                        }
                    }
                    if (jobs.isEmpty()) break
                    val now = System.currentTimeMillis()
                    if (now - lastNotice >= 1_000) {
                        val totals = running.values.toList()
                        val done = totals.sumOf { it[0] }
                        val size = totals.sumOf { it[1] }
                        val title = if (jobs.size == 1) dao.get(jobs.keys.first())?.name ?: "1 file" else "${jobs.size} files"
                        runCatching { setForeground(foreground(title, done, size)) }
                        lastNotice = now
                    }
                    // Wake when a file finishes, or after a moment to pick up new files or a changed setting.
                    kotlinx.coroutines.withTimeoutOrNull(1_000) { finished.receive() }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return if (SmbErrors.isTransient(e) && runAttemptCount < 20) Result.retry() else Result.failure()
        } finally {
            hold.release()
        }
        return if (retryLater) Result.retry() else Result.success()
    }

    private enum class Outcome { DONE, RETRY_LATER }

    /** Copies one file over its own connection, recording the result on the item. */
    private suspend fun runOne(
        profile: com.deepak.videolibrary.smb.SmbProfile,
        item: DownloadItem,
        running: MutableMap<Long, LongArray>,
        serverOnly: Boolean,
    ): Outcome {
        var current = item
        var answered = false
        serverStream(item)?.let { stream ->
            runFromServer(stream, item, running)?.let { return it }
            // The server answered but this file can't come from it: SMB, with the item as the server copy left it.
            current = dao.get(item.id) ?: item
            answered = true
        }
        // Phase 4C (D-132): a server-only library has no drive to take the file from.
        when (val next = com.deepak.videolibrary.server.withoutServer(serverOnly, answered, runAttemptCount, MAX_ATTEMPTS)) {
            com.deepak.videolibrary.server.WithoutServer.OverSmb -> Unit
            com.deepak.videolibrary.server.WithoutServer.Wait -> {
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                    if (dao.status(item.id) == DownloadItem.RUNNING) dao.setStatus(item.id, DownloadItem.QUEUED, null)
                }
                return Outcome.RETRY_LATER
            }
            is com.deepak.videolibrary.server.WithoutServer.Fail -> {
                dao.setStatus(item.id, DownloadItem.FAILED, next.reason)
                discard(dao.get(item.id)?.uri)
                return Outcome.DONE
            }
        }
        val connection = SmbConnection(profile)
        try {
            withContext(Dispatchers.IO) { connection.open() }
        } catch (e: Exception) {
            // Could not reach the server at all: the file waits in the queue.
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                runCatching { connection.close() }
                if (dao.status(item.id) == DownloadItem.RUNNING) dao.setStatus(item.id, DownloadItem.QUEUED, null)
            }
            if (e is CancellationException) throw e
            if (SmbErrors.isTransient(e) && runAttemptCount < MAX_ATTEMPTS) return Outcome.RETRY_LATER
            throw e
        }
        try {
            copy(connection, current) { done, size -> running[item.id] = longArrayOf(done, size) }
        } catch (e: CancellationException) {
            // The whole run was stopped (system or user): leave the item to continue next time.
            withContext(kotlinx.coroutines.NonCancellable) {
                if (dao.status(item.id) == DownloadItem.RUNNING) dao.setStatus(item.id, DownloadItem.QUEUED, null)
            }
            throw e
        } catch (e: StoppedByUser) {
            discard(dao.get(item.id)?.uri)
        } catch (e: DeviceProblem) {
            // Problems on this device (full, not allowed) are not fixed by retrying.
            dao.setStatus(item.id, DownloadItem.FAILED, e.message)
            discard(dao.get(item.id)?.uri)
        } catch (e: Exception) {
            if (SmbErrors.isTransient(e) && runAttemptCount < MAX_ATTEMPTS) {
                // Network dropped: try again later from where it stopped.
                dao.setStatus(item.id, DownloadItem.QUEUED, null)
                return Outcome.RETRY_LATER
            }
            dao.setStatus(item.id, DownloadItem.FAILED, describe(e))
            discard(dao.get(item.id)?.uri)
        } finally {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { runCatching { connection.close() } }
        }
        return Outcome.DONE
    }

    /** A linked video's stream on the server, and its size. */
    private class ServerStream(val server: ServerServices, val url: HttpUrl, val size: Long)

    /**
     * The server's stream for [item] when its video is linked and a fresh check says the server is there (D-083);
     * null downloads over SMB as before. The check runs here: in the background the hub's own timed checks stop.
     */
    private suspend fun serverStream(item: DownloadItem): ServerStream? {
        val services = ServiceLocator.get(applicationContext)
        val server = services.server ?: return null
        // A device the server removed downloads over SMB.
        if (server.status.value.removed) return null
        val video = withContext(Dispatchers.IO) { services.db.dao().findVideo(item.sourcePath) } ?: return null
        val id = video.serverId ?: return null
        val state = try {
            server.hub.checkedState()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        val via = (choosePlaySource(item.sourcePath, id, state) as? PlaySource.Server)?.via ?: return null
        val url = server.streams.url(id, via) ?: return null
        return ServerStream(server, url, video.size)
    }

    /**
     * Like [runOne] over SMB, from the server; null when the server answered but the file can't come from it (a status
     * such as 404, or another size): the device copy starts again and the caller uses SMB. Its failure texts keep only
     * the error's class (they can name the outside address).
     */
    private suspend fun runFromServer(stream: ServerStream, item: DownloadItem, running: MutableMap<Long, LongArray>): Outcome? {
        try {
            copyFromServer(stream, item) { done, size -> running[item.id] = longArrayOf(done, size) }
        } catch (e: NotFromServer) {
            // A 401 or 403 may mean this device was removed: the sync job finds out.
            if (e.status == 401 || e.status == 403) com.deepak.videolibrary.server.ServerSyncWorker.enqueue(applicationContext, stream.server.libraryId)
            withContext(kotlinx.coroutines.NonCancellable) {
                discard(dao.get(item.id)?.uri)
                dao.setTarget(item.id, 0, null)
                dao.setProgress(item.id, 0)
            }
            return null
        } catch (e: CancellationException) {
            withContext(kotlinx.coroutines.NonCancellable) {
                if (dao.status(item.id) == DownloadItem.RUNNING) dao.setStatus(item.id, DownloadItem.QUEUED, null)
            }
            throw e
        } catch (e: StoppedByUser) {
            discard(dao.get(item.id)?.uri)
        } catch (e: DeviceProblem) {
            dao.setStatus(item.id, DownloadItem.FAILED, e.message)
            discard(dao.get(item.id)?.uri)
        } catch (e: Exception) {
            if (e is IOException && runAttemptCount < MAX_ATTEMPTS) {
                // No answer: the watch checks at once, and the next try goes on from where it stopped (over SMB if
                // the server has gone).
                stream.server.hub.reportUnreachable()
                dao.setStatus(item.id, DownloadItem.QUEUED, null)
                return Outcome.RETRY_LATER
            }
            dao.setStatus(item.id, DownloadItem.FAILED, safeErrorText("Download from the server failed", e, fromServer = true))
            discard(dao.get(item.id)?.uri)
        }
        return Outcome.DONE
    }

    private suspend fun copyFromServer(stream: ServerStream, item: DownloadItem, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val resolver = applicationContext.contentResolver
        val size = stream.size
        val resume = resumable(item, size)
        val start = resume?.second ?: 0L
        if (size - start > freeBytes()) throw DeviceProblem("Not enough free space on this device.")
        val target: Uri = resume?.first ?: newDeviceFile(item)
        dao.setTarget(item.id, size, target.toString())
        dao.setProgress(item.id, start)
        val source = ServerDownloadSource { from ->
            val request = Request.Builder().url(stream.url).apply { if (from > 0) header("Range", "bytes=$from-") }.build()
            val response = stream.server.streams.client.newCall(request).execute()
            val body = response.body ?: run {
                response.close()
                throw IOException("No body")
            }
            // The whole file's size on the server must be the one the library knows, or the copy would be cut.
            val total = when (response.code) {
                200 -> body.contentLength()
                206 -> response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: -1L
                else -> -1L
            }
            if (total >= 0 && total != size) {
                response.close()
                throw NotFromServer(response.code, "The file on the server has another size")
            }
            response.code to body.byteStream()
        }
        val written = AtomicLong(start)
        val stopped = AtomicBoolean(false)
        val job = coroutineContext.job
        // The copy blocks this thread; progress is saved beside it, and a cancel from the Downloads screen stops it.
        val saver = launch {
            while (true) {
                delay(SAVE_EVERY_MS)
                val done = written.get()
                dao.setProgress(item.id, done)
                onProgress(done, size)
                if (dao.status(item.id) != DownloadItem.RUNNING) stopped.set(true)
            }
        }
        try {
            source.copyTo(start, size, { offset ->
                DeviceStream(
                    onDevice("Could not open the file in the Download folder.") {
                        resolver.openOutputStream(target, if (offset > 0) "wa" else "w")
                    } ?: throw DeviceProblem("Could not open the file in the Download folder."),
                )
            }) { done, _ ->
                written.set(done)
                job.ensureActive()
                if (stopped.get()) throw StoppedByUser()
            }
        } finally {
            saver.cancel()
            withContext(kotlinx.coroutines.NonCancellable) { dao.setProgress(item.id, written.get()) }
        }
        // Visible to other apps only once complete.
        resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        dao.setStatus(item.id, DownloadItem.DONE, null)
    }

    /** Turns write failures on this device into [DeviceProblem], so they are not retried as network errors. */
    private inner class DeviceStream(private val out: OutputStream) : OutputStream() {
        override fun write(b: Int) = onDevice(WRITE_FAILED) { out.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) = onDevice(WRITE_FAILED) { out.write(b, off, len) }
        override fun flush() = onDevice(WRITE_FAILED) { out.flush() }
        override fun close() = onDevice(WRITE_FAILED) { out.close() }
    }

    /** The device copy to continue and where it stopped, when it matches what was saved; otherwise it is removed. */
    private fun resumable(item: DownloadItem, size: Long): Pair<Uri, Long>? {
        val uri = item.uri?.let(Uri::parse) ?: return null
        val existing = runCatching { applicationContext.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull()
        if (existing != null && existing == item.bytesDone && existing <= size) return uri to existing
        discard(item.uri)
        return null
    }

    /** A new, still hidden file for [item] in Download/SkyWing. */
    private fun newDeviceFile(item: DownloadItem): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, DownloadPaths.cleanSegment(item.name))
            put(MediaStore.MediaColumns.MIME_TYPE, DownloadPaths.mimeType(item.name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, DownloadPaths.relativePath(item.targetFolder))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return onDevice("Could not create the file in the Download folder.") {
            applicationContext.contentResolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        } ?: throw DeviceProblem("Could not create the file in the Download folder.")
    }

    private class StoppedByUser : Exception()

    /** A problem on the device side (not the network), with a message ready to show. */
    private class DeviceProblem(message: String) : Exception(message)

    private fun describe(e: Exception): String = when (e) {
        is SecurityException -> "Android did not allow saving to the Download folder."
        else -> SmbErrors.describe(e)
    }

    /** Runs a device-side step, turning its failures into [DeviceProblem] so they are not retried as network errors. */
    private inline fun <T> onDevice(message: String, block: () -> T): T = try {
        block()
    } catch (e: SecurityException) {
        throw DeviceProblem("Android did not allow saving to the Download folder.")
    } catch (e: IOException) {
        throw DeviceProblem(message)
    } catch (e: IllegalStateException) {
        throw DeviceProblem(message)
    }

    private suspend fun copy(connection: SmbConnection, item: DownloadItem, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val resolver = applicationContext.contentResolver
        connection.openFile(item.sourcePath).use { file ->
            val size = file.fileInformation.standardInformation.endOfFile
            // Continue an interrupted file when the device copy matches what was saved; otherwise start over.
            val resume = resumable(item, size)
            val start = resume?.second ?: 0L
            if (size - start > freeBytes()) throw DeviceProblem("Not enough free space on this device.")
            val target: Uri = resume?.first ?: newDeviceFile(item)
            dao.setTarget(item.id, size, target.toString())
            dao.setProgress(item.id, start)
            val out: OutputStream = onDevice("Could not open the file in the Download folder.") {
                resolver.openOutputStream(target, if (start > 0) "wa" else "w")
            } ?: throw DeviceProblem("Could not open the file in the Download folder.")
            out.use { output ->
                val buffer = ByteArray(CHUNK)
                var position = start
                var lastSave = System.currentTimeMillis()
                while (position < size) {
                    currentCoroutineContext().ensureActive()
                    val n = file.read(buffer, position, 0, minOf(CHUNK.toLong(), size - position).toInt())
                    if (n <= 0) break
                    onDevice("Could not write to this device. It may be full.") { output.write(buffer, 0, n) }
                    position += n
                    val now = System.currentTimeMillis()
                    if (now - lastSave >= SAVE_EVERY_MS) {
                        onDevice("Could not write to this device. It may be full.") { output.flush() }
                        dao.setProgress(item.id, position)
                        onProgress(position, size)
                        lastSave = now
                        // Cancelled from the Downloads screen?
                        if (dao.status(item.id) != DownloadItem.RUNNING) throw StoppedByUser()
                    }
                }
                onDevice("Could not write to this device. It may be full.") { output.flush() }
                if (position < size) throw IOException("The file ended early on the server")
                dao.setProgress(item.id, position)
            }
            // Visible to other apps only once complete.
            resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            dao.setStatus(item.id, DownloadItem.DONE, null)
        }
    }

    /** Deletes an unfinished device copy. */
    private fun discard(uri: String?) {
        if (uri == null) return
        runCatching { applicationContext.contentResolver.delete(Uri.parse(uri), null, null) }
    }

    private fun freeBytes(): Long = runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(Long.MAX_VALUE)

    private fun foreground(title: String, done: Long, total: Long): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        val percent = if (total > 0) (done * 100 / total).toInt() else 0
        val notification = Notification.Builder(applicationContext, CHANNEL)
            .setContentTitle("Downloading")
            .setContentText(title)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, total <= 0)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        private const val UNIQUE = "downloads"
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 7
        private const val CHUNK = 256 * 1024
        private const val SAVE_EVERY_MS = 400L
        private const val MAX_ATTEMPTS = 20
        private const val WRITE_FAILED = "Could not write to this device. It may be full."

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            // A run already going picks up new files itself; this one follows it in case it was finishing.
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
