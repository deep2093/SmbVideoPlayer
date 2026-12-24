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
import android.os.SystemClock
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.artwork.online.NetworkPolicy
import com.deepak.videolibrary.server.NotFromServer
import com.deepak.videolibrary.server.PlaySource
import com.deepak.videolibrary.server.ServerDownloadSource
import com.deepak.videolibrary.server.choosePlaySource
import com.deepak.videolibrary.server.notServed
import com.deepak.videolibrary.server.safeErrorText
import com.deepak.videolibrary.settings.LibraryIdentity
import com.deepak.videolibrary.smb.Drive
import com.deepak.videolibrary.smb.SmbDrive
import com.deepak.videolibrary.smb.SmbErrors
import com.deepak.videolibrary.smb.SmbProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** A film as the server sends it: its [size] there, and its bytes [from] a place on. [noAnswer] is told when none came. */
internal class ServerFilm(val size: Long, val noAnswer: () -> Unit = {}, val from: (Long) -> Response)

/**
 * The server's film for [item] when its video is linked and a fresh check says the server is there (D-083); null downloads over SMB as
 * before. The check runs here: in the background the hub's own timed checks stop.
 */
internal suspend fun serverFilm(services: ServiceLocator, item: DownloadItem): ServerFilm? {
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
    return ServerFilm(video.size, server.hub::reportUnreachable) { from ->
        server.streams.client.newCall(Request.Builder().url(url).apply { if (from > 0) header("Range", "bytes=$from-") }.build()).execute()
    }
}

/**
 * Copies queued files from the server into the device's Download/SkyWing folder, keeping folder structure.
 * One file at a time by default, up to four at once when the user chooses (each over its own connection); the rest
 * wait in the queue. While the drive isn't there, those that need it are passed over and keep their place (D-213).
 * With "Download films only over Wi-Fi" on, all of them wait while there is only mobile data (D-214).
 * Progress is saved as it goes, so the Downloads screen shows a live bar and an interrupted file continues where it stopped. Nothing on the server is changed.
 */
class DownloadWorker internal constructor(
    context: Context,
    params: WorkerParameters,
    private val library: () -> ServiceLocator,
    private val driveOf: (SmbProfile) -> Drive,
    private val fromServer: suspend (ServiceLocator, DownloadItem) -> ServerFilm? = ::serverFilm,
    private val driveAgainMs: Long = 30_000,
    private val mayDownload: () -> Boolean = { DownloadPrefs.mayDownload(context) },
    private val waitForWifi: () -> Unit = { restart(context) },
) : CoroutineWorker(context, params) {
    /** As WorkManager makes it. */
    constructor(context: Context, params: WorkerParameters) : this(context, params, { ServiceLocator.get(context) }, ::SmbDrive)

    private val dao = DownloadStore.dao(context)
    private val files = DownloadFiles(context.contentResolver)

    /** The files this run writes. An entry may be off the list by the time its file has to go. */
    private val written = ConcurrentHashMap<Long, Uri>()

    /** Why the drive can't be had, as seen last in this run, and when that was. */
    @Volatile private var driveProblem: Exception? = null
    @Volatile private var driveProblemAtMs = 0L

    /** Those that need the drive while it isn't there. */
    private val passedOver: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    /** A run that Android has stopped may still wait for the drive when the next one starts: two never write to one file. */
    override suspend fun doWork(): Result = coroutineScope {
        var ended = false
        // Android stops the job with the Wi-Fi, and would make a longer pause before it each time: a new one takes its place at once (D-214).
        val stopped = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (!ended && !mayDownload()) waitForWifi()
            }
        }
        try {
            oneRun.withLock { copyAll() }
        } finally {
            ended = true
            stopped.cancel()
        }
    }

    private suspend fun copyAll(): Result {
        val services = library()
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
        if (!mayDownload()) return waits()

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
        val running = ConcurrentHashMap<Long, LongArray>()
        var retryLater = false
        var noWifi = false
        try {
            coroutineScope {
                val finished = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.UNLIMITED)
                val jobs = HashMap<Long, kotlinx.coroutines.Job>()
                var lastNotice = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (!mayDownload()) {
                        noWifi = true
                        jobs.values.forEach { it.cancel() }
                        jobs.values.joinAll()
                        break
                    }
                    jobs.entries.removeAll { !it.value.isActive }
                    // The number of files at a time is read each round, so a new setting applies to the next file.
                    val limit = DownloadPrefs.parallel(applicationContext)
                    while (!retryLater && jobs.size < limit) {
                        val item = nextThatCanGo(libraryId) ?: break
                        // Cancelled and tried again at once: the first copy ends before the next one starts.
                        if (item.id in jobs) break
                        if (dao.markRunning(item.id) == 0) continue
                        running[item.id] = longArrayOf(item.bytesDone, item.size)
                        jobs[item.id] = launch {
                            try {
                                if (runOne(profile, item, running, serverOnly) == Outcome.RETRY_LATER) {
                                    retryLater = true
                                }
                            } finally {
                                running.remove(item.id)
                                written.remove(item.id)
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
            if (!mayDownload()) return waits()
            if (SmbErrors.isTransient(e) && runAttemptCount < MAX_ATTEMPTS) return Result.retry()
            // Nothing goes on by itself now: every file that waits says why (D-172).
            dao.stoppedBecause(libraryId, describe(e))
            return Result.failure()
        } finally {
            hold.release()
        }
        // Also when the line broke off with the Wi-Fi and was seen first.
        if (noWifi || !mayDownload()) return waits()
        if (retryLater) return Result.retry()
        val why = driveProblem ?: return Result.success()
        if (SmbErrors.isTransient(why) && runAttemptCount < MAX_ATTEMPTS) return Result.retry()
        // Nothing goes on by itself now: every file that waits says why (D-172).
        dao.stoppedBecause(libraryId, describe(why))
        return Result.failure()
    }

    /** The queue goes on in a new job when there is Wi-Fi. Trying this one again would come after a pause that gets longer each time. */
    private fun waits(): Result {
        waitForWifi()
        return Result.success()
    }

    /** The first one that waits; while the drive isn't there, the first one that the server has. */
    private suspend fun nextThatCanGo(libraryId: String): DownloadItem? {
        if (!driveIsAway()) passedOver.clear()
        var item = dao.nextQueued(libraryId, after = 0)
        while (item != null && driveIsAway() && (item.id in passedOver || fromServer(library(), item) == null)) {
            passedOver += item.id
            item = dao.nextQueued(libraryId, after = item.id)
        }
        return item
    }

    /** One that didn't answer is tried again after a while, with the next file that needs it; one that refused isn't in this run. */
    private fun driveIsAway(): Boolean {
        val why = driveProblem ?: return false
        return !SmbErrors.isTransient(why) || SystemClock.elapsedRealtime() - driveProblemAtMs < driveAgainMs
    }

    /** [item] waits for the drive, and those from the server go on. */
    private suspend fun waitsForTheDrive(item: DownloadItem, why: Exception? = null) {
        settle(item, DownloadItem.QUEUED)
        passedOver += item.id
        if (why != null) {
            driveProblemAtMs = SystemClock.elapsedRealtime()
            driveProblem = why
        }
    }

    /** After [RETRY_LATER] this run takes no further file. */
    private enum class Outcome { DONE, RETRY_LATER }

    /** Copies one file over its own connection, recording the result on the item. */
    private suspend fun runOne(
        profile: SmbProfile,
        item: DownloadItem,
        running: MutableMap<Long, LongArray>,
        serverOnly: Boolean,
    ): Outcome {
        var current = item
        var answered = false
        fromServer(library(), item)?.let { film ->
            try {
                return runFromServer(film, item, running)
            } catch (e: NotFromServer) {
                // The server answered but this file can't come from it: SMB, with the item as the server copy left it.
                current = dao.get(item.id) ?: item
                answered = !e.forNow
            }
        }
        // Phase 4C (D-132): a server-only library has no drive to take the file from.
        when (val next = com.deepak.videolibrary.server.withoutServer(serverOnly, answered, runAttemptCount, MAX_ATTEMPTS)) {
            com.deepak.videolibrary.server.WithoutServer.OverSmb -> Unit
            com.deepak.videolibrary.server.WithoutServer.Wait -> {
                settle(item, DownloadItem.QUEUED)
                return Outcome.RETRY_LATER
            }
            is com.deepak.videolibrary.server.WithoutServer.Fail -> {
                settle(item, DownloadItem.FAILED, next.reason)
                return Outcome.DONE
            }
        }
        // Meant to come from the server, which doesn't have it after all.
        if (driveIsAway()) {
            waitsForTheDrive(item)
            return Outcome.DONE
        }
        val connection = driveOf(profile)
        try {
            withContext(Dispatchers.IO) { connection.open() }
            driveProblem = null
        } catch (e: Exception) {
            // Could not reach the drive at all: the file waits in the queue.
            withContext(NonCancellable + Dispatchers.IO) { runCatching { connection.close() } }
            if (e is CancellationException) {
                settle(item, DownloadItem.QUEUED)
                throw e
            }
            waitsForTheDrive(item, e)
            return Outcome.DONE
        }
        try {
            copy(connection, current) { done, size -> running[item.id] = longArrayOf(done, size) }
        } catch (e: CancellationException) {
            // The whole run was stopped (system or user): leave the item to continue next time.
            settle(item, DownloadItem.QUEUED)
            throw e
        } catch (e: StoppedByUser) {
            dropFile(item)
        } catch (e: DeviceProblem) {
            // Problems on this device (full, not allowed) are not fixed by retrying.
            settle(item, DownloadItem.FAILED, e.message)
        } catch (e: Exception) {
            if (SmbErrors.isTransient(e) && runAttemptCount < MAX_ATTEMPTS) {
                // Network dropped: try again later from where it stopped.
                waitsForTheDrive(item, e)
                return Outcome.DONE
            }
            settle(item, DownloadItem.FAILED, describe(e))
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { runCatching { connection.close() } }
        }
        return Outcome.DONE
    }

    /**
     * How the copying of [item] ended. What the person did meanwhile counts more (D-172): a cancelled file stays cancelled, and what
     * there is of it goes, as it does after a failure. A finished file is the person's: nothing that happens to the job later touches it.
     */
    private suspend fun settle(item: DownloadItem, status: String, error: String? = null) = withContext(NonCancellable + Dispatchers.IO) {
        if (dao.settle(item.id, status, error) == 0 || status == DownloadItem.FAILED) dropFile(item)
        else if (status == DownloadItem.DONE) written.remove(item.id)
    }

    private fun dropFile(item: DownloadItem) {
        val mine = written.remove(item.id)
        if (mine != null) files.delete(mine) else files.deleteUnfinished(item.uri)
    }

    /**
     * Like [runOne] over SMB, from the server; [NotFromServer] when the server answered but the file can't come from it (a status
     * such as 404, or another size): the caller uses SMB, and the device copy starts again, unless the server only can't send it now.
     * Its failure texts keep only the error's class (they can name the outside address).
     */
    private suspend fun runFromServer(film: ServerFilm, item: DownloadItem, running: MutableMap<Long, LongArray>): Outcome {
        try {
            copyFromServer(film, item) { done, size -> running[item.id] = longArrayOf(done, size) }
        } catch (e: NotFromServer) {
            // A 401 or 403 may mean this device was removed: the sync job finds out.
            if (e.status == 401 || e.status == 403) com.deepak.videolibrary.server.ServerSyncWorker.enqueue(applicationContext, item.libraryId)
            if (!e.forNow) withContext(NonCancellable) {
                dropFile(item)
                dao.setTarget(item.id, 0, null)
                dao.setProgress(item.id, 0)
            }
            throw e
        } catch (e: CancellationException) {
            settle(item, DownloadItem.QUEUED)
            throw e
        } catch (e: StoppedByUser) {
            dropFile(item)
        } catch (e: DeviceProblem) {
            settle(item, DownloadItem.FAILED, e.message)
        } catch (e: Exception) {
            if (e is IOException && runAttemptCount < MAX_ATTEMPTS) {
                // No answer: the watch checks at once, and the next try goes on from where it stopped (over SMB if
                // the server has gone).
                film.noAnswer()
                settle(item, DownloadItem.QUEUED)
                return Outcome.RETRY_LATER
            }
            settle(item, DownloadItem.FAILED, safeErrorText("Download from the server failed", e, fromServer = true))
        }
        return Outcome.DONE
    }

    private suspend fun copyFromServer(film: ServerFilm, item: DownloadItem, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val resolver = applicationContext.contentResolver
        val size = film.size
        val (target, start) = deviceFile(item, size)
        val source = ServerDownloadSource { from ->
            val response = film.from(from)
            val body = response.body ?: run {
                response.close()
                throw IOException("No body")
            }
            // The whole file's size on the server must be the one the library knows, or the copy would be cut.
            val total = when (response.code) {
                200 -> body.contentLength()
                206 -> response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: -1L
                else -> response.use { throw notServed(it) }
            }
            if (total >= 0 && total != size) {
                response.close()
                throw NotFromServer(response.code, "The file on the server has another size")
            }
            response.code to body.byteStream()
        }
        val done = AtomicLong(start)
        val stopped = AtomicBoolean(false)
        val job = coroutineContext.job
        // The copy blocks this thread; progress is saved beside it, and a cancel from the Downloads screen stops it.
        val saver = launch {
            while (true) {
                delay(SAVE_EVERY_MS)
                val soFar = done.get()
                dao.setProgress(item.id, soFar)
                onProgress(soFar, size)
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
            }) { soFar, _ ->
                done.set(soFar)
                job.ensureActive()
                if (stopped.get()) throw StoppedByUser()
            }
        } finally {
            saver.cancel()
            withContext(NonCancellable) { dao.setProgress(item.id, done.get()) }
        }
        // Visible to other apps only once complete.
        resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        settle(item, DownloadItem.DONE)
    }

    /** Turns write failures on this device into [DeviceProblem], so they are not retried as network errors. */
    private inner class DeviceStream(private val out: OutputStream) : OutputStream() {
        override fun write(b: Int) = onDevice(WRITE_FAILED) { out.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) = onDevice(WRITE_FAILED) { out.write(b, off, len) }
        override fun flush() = onDevice(WRITE_FAILED) { out.flush() }
        override fun close() = onDevice(WRITE_FAILED) { out.close() }
    }

    /** The file [item] is copied to and the place it goes on at: the one from before (D-172), or a new one from the beginning. */
    private suspend fun deviceFile(item: DownloadItem, size: Long): Pair<Uri, Long> {
        val before = files.resume(item, size)
        val start = before?.second ?: 0L
        if (size - start > freeBytes()) throw DeviceProblem("Not enough free space on this device.")
        val target = before?.first ?: newDeviceFile(item)
        written[item.id] = target
        dao.setTarget(item.id, size, target.toString())
        dao.setProgress(item.id, start)
        return target to start
    }

    /** A new, still hidden file for [item] in Download/SkyWing. */
    private fun newDeviceFile(item: DownloadItem): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, DownloadPaths.cleanFile(item.name))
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

    private suspend fun copy(connection: Drive, item: DownloadItem, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val resolver = applicationContext.contentResolver
        val file = connection.film(item.sourcePath)
        try {
            val size = file.size
            val (target, start) = deviceFile(item, size)
            val out: OutputStream = onDevice("Could not open the file in the Download folder.") {
                resolver.openOutputStream(target, if (start > 0) "wa" else "w")
            } ?: throw DeviceProblem("Could not open the file in the Download folder.")
            out.use { output ->
                val buffer = ByteArray(CHUNK)
                var position = start
                var lastSave = System.currentTimeMillis()
                while (position < size) {
                    currentCoroutineContext().ensureActive()
                    val n = file.read(buffer, position, minOf(CHUNK.toLong(), size - position).toInt())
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
            settle(item, DownloadItem.DONE)
        } finally {
            runCatching { file.close() } // What was read counts, however the connection ends.
        }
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
        private const val LOOK_AGAIN_MIN = 5L
        private const val WRITE_FAILED = "Could not write to this device. It may be full."
        private val oneRun = Mutex()

        internal fun request(context: Context): OneTimeWorkRequest = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (DownloadPrefs.onlyOverWifi(context)) NetworkType.UNMETERED else NetworkType.CONNECTED).build(),
            )
            .apply {
                // Android would start it at once, again and again.
                if (DownloadPrefs.onlyOverWifi(context) && NetworkPolicy.onMobileWithoutLimit(context)) setInitialDelay(LOOK_AGAIN_MIN, TimeUnit.MINUTES)
            }
            .build()

        fun enqueue(context: Context) {
            // A run already going picks up new files itself; this one follows it in case it was finishing.
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.APPEND_OR_REPLACE, request(context))
        }

        /** Whatever runs or waits makes way for a job with the choice of now (D-214). A file that is being copied keeps its place. */
        fun restart(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.REPLACE, request(context))
        }
    }
}
