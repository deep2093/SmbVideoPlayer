package com.deepak.videolibrary

import android.app.Application
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.deepak.videolibrary.downloads.DownloadItem
import com.deepak.videolibrary.downloads.DownloadPaths
import com.deepak.videolibrary.downloads.DownloadPrefs
import com.deepak.videolibrary.downloads.DownloadQueue
import com.deepak.videolibrary.downloads.DownloadStore
import com.deepak.videolibrary.downloads.DownloadWorker
import com.deepak.videolibrary.downloads.ServerFilm
import com.deepak.videolibrary.settings.LibraryIdentity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.smb.Drive
import com.deepak.videolibrary.smb.DriveFilm
import com.deepak.videolibrary.smb.SmbErrors
import com.deepak.videolibrary.smb.SmbSecurityException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** What the worker reads at once. */
private const val PIECE = 256 * 1024L
private const val PATH = "Films/One.mkv"

/**
 * Downloads (D-172) with the real job, its real list and the device's real Download folder. Only the drive is made up: it drops, or
 * the person taps something, when the test says so.
 */
class DownloadWorkerTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val id = "downloads-${UUID.randomUUID()}"
    private val settings = SettingsStore(object : ContextWrapper(app) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = app.getSharedPreferences("$id-$name", mode)
    }).apply { save(SmbSettings(host = "127.0.0.1", share = id)) }
    private val library = LibraryIdentity.of(settings.load())
    private val services = ServiceLocator(app, library, settings)
    private val dao = DownloadStore.dao(app)
    private val queue = DownloadQueue(dao, app.contentResolver)
    private val drive = MadeUpDrive()

    /** The film as the server has it; null: this library has no server. */
    @Volatile private var server: ServerFilm? = null

    /** What the server doesn't have. */
    private val onlyOnTheDrive = CopyOnWriteArrayList<String>()
    private val atOnce = DownloadPrefs.parallel(app)
    private var driveAgainMs = 30_000L

    /** The person wants downloads over Wi-Fi only; false: there is none now. */
    @Volatile private var mayDownload = true

    /** How often the job left the rest to one that Android starts when there is Wi-Fi. */
    private val waitsForWifi = AtomicInteger()

    /** What copies each film, by its path. */
    private val copying = ConcurrentHashMap<String, Job>()

    /** Twelve pieces. */
    private val film = Random(7).nextBytes(12 * PIECE.toInt())

    private class MadeUpDrive : Drive {
        val films = ConcurrentHashMap<String, ByteArray>()
        val opened = AtomicInteger()
        val asked = AtomicInteger()

        /** Where it was read. */
        val reads = CopyOnWriteArrayList<Long>()

        /** Runs before each read with its place in the film. */
        @Volatile var before: (Long) -> Unit = {}
        @Volatile var refuses: Exception? = null

        /** Runs when a film is closed. */
        @Volatile var closing: () -> Unit = {}

        override fun open() {
            asked.incrementAndGet()
            refuses?.let { throw it }
            opened.incrementAndGet()
        }

        override fun film(path: String) = object : DriveFilm {
            private val bytes = films.getValue(path)
            override val size = bytes.size.toLong()
            override fun read(buffer: ByteArray, position: Long, count: Int): Int {
                before(position)
                reads += position
                val n = minOf(count, bytes.size - position.toInt())
                bytes.copyInto(buffer, 0, position.toInt(), position.toInt() + n)
                return n
            }
            override fun close() = closing()
        }

        override fun close() = Unit
    }

    @After fun forget() {
        runBlocking {
            val mine = dao.observeRecent().first().filter { it.libraryId == library }.map { it.id }
            dao.cancel(mine)
            mine.forEach { dao.remove(it) }
        }
        onDevice().forEach { app.contentResolver.delete(it.uri, null, null) }
        DownloadPrefs.setParallel(app, atOnce)
        services.db.close()
        app.deleteSharedPreferences("$id-smb_settings")
    }

    private fun waiting(path: String = PATH): Long = runBlocking {
        dao.insertAll(listOf(DownloadItem(libraryId = library, sourcePath = path, name = path.substringAfterLast('/'), targetFolder = id))).single()
    }

    private fun row(item: Long) = runBlocking { dao.get(item) }

    private fun job(attempt: Int = 0) = TestListenableWorkerBuilder<DownloadWorker>(app).setRunAttemptCount(attempt)
        .setWorkerFactory(object : WorkerFactory() {
            override fun createWorker(context: Context, name: String, params: WorkerParameters) =
                DownloadWorker(context, params, { services }, { drive }, { _, item ->
                    copying[item.sourcePath] = currentCoroutineContext().job
                    server?.takeIf { item.sourcePath !in onlyOnTheDrive }
                }, driveAgainMs, { mayDownload }, { waitsForWifi.incrementAndGet() })
        }).build()

    /** One run of the job, as WorkManager starts it. */
    private fun run(attempt: Int = 0): Result = runBlocking { job(attempt).doWork() }

    /** Until the job has stopped copying the film at [path], however fast or slow this machine is. */
    private fun untilStopped(path: String) = until("$path was stopped") { copying[path]?.let { job -> job.isCancelled && job.children.all { it.isCancelled } } == true }

    private fun until(what: String, isSo: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!isSo()) {
            if (System.nanoTime() > end) throw AssertionError("Not within 20 s: $what")
            Thread.sleep(10)
        }
    }

    private class OnDevice(val uri: Uri, val seenByOthers: Boolean)

    /** This test's files in the Download folder, the hidden ones too. */
    private fun onDevice(): List<OnDevice> {
        val downloads = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val mine = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.RELATIVE_PATH} = ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(DownloadPaths.relativePath(id)))
            if (Build.VERSION.SDK_INT >= 30) putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        @Suppress("DEPRECATION")
        val all = if (Build.VERSION.SDK_INT >= 30) downloads else MediaStore.setIncludePending(downloads)
        return app.contentResolver.query(all, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.IS_PENDING), mine, null)!!.use { rows ->
            List(rows.count) {
                rows.moveToPosition(it)
                OnDevice(Uri.withAppendedPath(downloads, rows.getLong(0).toString()), seenByOthers = rows.getInt(1) == 0)
            }
        }
    }

    private fun bytes(uri: Uri) = app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }

    private fun isThere(film: ByteArray) {
        val file = onDevice().single()
        assertTrue("other apps see it", file.seenByOthers)
        assertArrayEquals(film, bytes(file.uri))
    }

    /** The place is saved in the third piece, and the line drops before the one at [piece]. */
    private fun dropsBefore(piece: Int) {
        drive.films[PATH] = film
        drive.before = {
            if (it == 3 * PIECE) Thread.sleep(500)
            if (it == piece * PIECE) throw IOException("The line dropped")
        }
    }

    private fun answer(status: Int, type: String?, body: ResponseBody): Response =
        Response.Builder().request(Request.Builder().url("https://server.test/film").build()).protocol(Protocol.HTTP_1_1).code(status).message("")
            .apply { if (type != null) header("Content-Type", type) }.body(body).build()

    private fun problem(status: Int, code: String) = answer(status, "application/problem+json", """{"title":"Sample","status":$status,"code":"$code"}""".toResponseBody())

    /** The film from [from] on, as the server sends it; with [upTo] the line drops there. */
    private fun sends(from: Long, upTo: Int = film.size): Response {
        val bytes = Buffer().write(film, from.toInt(), upTo - from.toInt())
        val source = object : ForwardingSource(bytes) {
            override fun read(sink: Buffer, byteCount: Long): Long {
                val n = super.read(sink, byteCount)
                if (n == -1L && upTo < film.size) throw IOException("The line dropped")
                return n
            }
        }
        return answer(206, null, source.buffer().asResponseBody(null, film.size - from)).newBuilder()
            .header("Content-Range", "bytes $from-${film.size - 1}/${film.size}").build()
    }

    /** The film from [from] on, whole; [then] runs before the bytes that lead to [at]. */
    private fun sends(from: Long, at: Long, then: () -> Unit): Response {
        val whole = sends(from)
        val source = object : ForwardingSource(whole.body!!.source()) {
            private var place = from
            override fun read(sink: Buffer, byteCount: Long): Long {
                if (place < at && place + byteCount >= at) then()
                return super.read(sink, byteCount).also { if (it > 0) place += it }
            }
        }
        return whole.newBuilder().body(source.buffer().asResponseBody(null, film.size - from)).build()
    }

    /** The server's film, and the places it was asked for. [answers] gives one answer after the other; the last one stays. */
    private class MadeUpServer(size: Int, vararg answers: (Long) -> Response) {
        val asked = CopyOnWriteArrayList<Long>()
        val film = ServerFilm(size.toLong()) { from ->
            asked += from
            answers[minOf(asked.size, answers.size) - 1](from)
        }
    }

    /** What an app that was closed in the middle leaves behind: a hidden file and its entry. */
    private fun unfinished(status: String, there: Int = 1_000): Long = runBlocking {
        val uri = app.contentResolver.insert(
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "One.mkv")
                put(MediaStore.MediaColumns.RELATIVE_PATH, DownloadPaths.relativePath(id))
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        )!!
        app.contentResolver.openOutputStream(uri)!!.use { it.write(film, 0, there) }
        dao.insertAll(
            listOf(
                DownloadItem(
                    libraryId = library, sourcePath = PATH, name = "One.mkv", targetFolder = id, size = film.size.toLong(), bytesDone = there.toLong(), status = status,
                    uri = uri.toString(),
                ),
            ),
        ).single()
    }

    @Test fun afterADropItGoesOnAtTheSavedPlace() {
        dropsBefore(piece = 6)
        val one = waiting()
        assertEquals(Result.retry(), run())
        val saved = row(one)!!
        assertEquals(DownloadItem.QUEUED, saved.status)
        assertNotEquals("a place was saved", 0L, saved.bytesDone)

        drive.reads.clear()
        drive.before = {}
        assertEquals(Result.success(), run())
        assertEquals("nothing is asked for twice", saved.bytesDone, drive.reads.first())
        assertEquals(DownloadItem.DONE, row(one)!!.status)
        isThere(film)
    }

    /** The line drops right after the place was saved, and meanwhile the film is replaced on the drive. */
    /** The server drops the line, then starts again: nothing that came in is lost (D-173). */
    @Test fun fromTheServerItGoesOnWhenTheServerIsBack() {
        val restarts = MadeUpServer(film.size, { sends(it, upTo = 5 * PIECE.toInt()) }, { answer(502, null, "".toResponseBody()) }, { sends(it) })
        server = restarts.film
        val one = waiting()
        assertEquals(Result.retry(), run())
        val saved = row(one)!!.bytesDone
        assertTrue("some of it: $saved", saved in 1..5 * PIECE)
        assertEquals("only the front door answers", Result.retry(), run())
        assertEquals(saved, row(one)!!.bytesDone)
        assertEquals(Result.success(), run())
        assertEquals(listOf(0L, saved, saved), restarts.asked.toList())
        assertEquals("the drive isn't needed", 0, drive.opened.get())
        isThere(film)
    }

    /** The server's own drive isn't ready, say: it can't give the film now, and the rest comes over the app's way to the drive. */
    @Test fun whatTheServerCantGiveNowComesFromTheDrive() {
        drive.films[PATH] = film
        server = MadeUpServer(film.size, { sends(it, upTo = 5 * PIECE.toInt()) }, { problem(503, "unavailable") }).film
        val one = waiting()
        assertEquals(Result.retry(), run())
        val saved = row(one)!!.bytesDone
        assertTrue("some of it: $saved", saved in 1..5 * PIECE)
        assertEquals(Result.success(), run())
        assertEquals("on from what the server had sent", saved, drive.reads.first())
        assertEquals(DownloadItem.DONE, row(one)!!.status)
        isThere(film)
    }

    /** The server says that this film can't come from it, for good: what it sent before doesn't count any more. */
    @Test fun aRefusalOfTheServerStartsAgainOverTheDrive() {
        drive.films[PATH] = film
        server = MadeUpServer(film.size, { sends(it, upTo = 5 * PIECE.toInt()) }, { problem(404, "not_found") }).film
        waiting()
        assertEquals(Result.retry(), run())
        assertEquals(Result.success(), run())
        assertEquals(0L, drive.reads.first())
        isThere(film)
    }

    @Test fun anotherFilmByNowStartsAgain() {
        dropsBefore(piece = 4)
        val one = waiting()
        run()
        val better = Random(8).nextBytes(film.size + 1_000)
        drive.films[PATH] = better
        drive.before = {}
        assertEquals(Result.success(), run())
        assertEquals(DownloadItem.DONE, row(one)!!.status)
        isThere(better)
    }

    /** Android stops the job for a moment without a network, and starts it again while the old run still waits for the drive. */
    @Test fun oneRunWaitsForTheOneBefore() = runBlocking {
        val waits = CountDownLatch(1)
        val goesOn = CountDownLatch(1)
        drive.films[PATH] = film
        drive.before = {
            if (it == 3 * PIECE) {
                waits.countDown()
                goesOn.await(20, TimeUnit.SECONDS)
            }
        }
        val one = waiting()
        val first = async(Dispatchers.Default) { job().doWork() }
        assertTrue(waits.await(20, TimeUnit.SECONDS))
        drive.before = {}
        first.cancel()
        val second = async(Dispatchers.Default) { job().doWork() }
        delay(1_000)
        val connections = drive.opened.get()
        goesOn.countDown()
        assertEquals(Result.success(), withTimeout(20_000) { second.await() })
        assertEquals("only the first run had a connection until it ended", 1, connections)
        assertEquals(DownloadItem.DONE, row(one)!!.status)
        isThere(film)
    }

    /** The last piece is on its way when the person taps Cancel. */
    @Test fun aCancelInTheLastMomentCounts() {
        drive.films[PATH] = film
        val one = waiting()
        drive.before = { if (it == 11 * PIECE) runBlocking { queue.cancel(one) } }
        run()
        assertEquals(DownloadItem.CANCELLED, row(one)!!.status)
        assertEquals(0, onDevice().size)
    }

    /** Every piece is there: what happens to the connection after that is no matter of the file's any more. */
    @Test fun aLineThatDropsAfterTheLastPieceChangesNothing() {
        drive.films[PATH] = film
        val one = waiting()
        drive.closing = { throw IOException("The line dropped") }
        assertEquals(Result.success(), run())
        assertEquals(DownloadItem.DONE to null, row(one)!!.let { it.status to it.error })
        isThere(film)
    }

    @Test fun aJobStoppedAfterTheLastPieceLeavesTheFile() = runBlocking {
        drive.films[PATH] = film
        val one = waiting()
        val job = CompletableDeferred<Job>()
        drive.closing = { runBlocking { job.await() }.cancel() }
        val run = launch(Dispatchers.Default) { job().doWork() }
        job.complete(run)
        run.join()
        assertTrue("Android stopped it", run.isCancelled)
        assertEquals(DownloadItem.DONE, row(one)!!.status)
        isThere(film)
    }

    @Test fun aCancelJustBeforeADropCounts() {
        drive.films[PATH] = film
        val one = waiting()
        drive.before = {
            if (it == 6 * PIECE) {
                runBlocking { queue.cancel(one) }
                throw IOException("The line dropped")
            }
        }
        run()
        assertEquals(DownloadItem.CANCELLED, row(one)!!.status)
        assertEquals(0, onDevice().size)
        drive.before = {}
        run()
        assertEquals("it doesn't come back", DownloadItem.CANCELLED, row(one)!!.status)
    }

    /** Two files at a time are allowed: the first copy of this one ends before the second one starts. */
    @Test fun cancelledAndTriedAgainAtOnceItIsThereOnce() {
        DownloadPrefs.setParallel(app, 2)
        drive.films[PATH] = film
        val one = waiting()
        val again = AtomicBoolean(false)
        drive.before = {
            if (it == 6 * PIECE && again.compareAndSet(false, true)) {
                runBlocking {
                    queue.cancel(one)
                    assertTrue(queue.retry(one))
                    delay(1_500)
                }
            } else if (it == 3 * PIECE && again.get()) {
                Thread.sleep(1_500)
            }
        }
        assertEquals(Result.success(), run())
        assertEquals(DownloadItem.DONE, row(one)!!.status)
        isThere(film)
        assertEquals("its entry knows it", onDevice().single().uri, Uri.parse(row(one)!!.uri))
    }

    /** Cancelled and taken off the list before the job looks again. */
    @Test fun anEntryThatIsGoneTakesItsFileAlong() {
        drive.films[PATH] = film
        val one = waiting()
        drive.before = {
            if (it == 6 * PIECE) {
                runBlocking {
                    dao.cancel(listOf(one))
                    dao.remove(one)
                }
            }
        }
        run()
        assertNull(row(one))
        assertEquals(0, onDevice().size)
    }

    @Test fun aFileThatWaitsLeavesNothingWhenItIsCancelled() {
        dropsBefore(piece = 6)
        val one = waiting()
        run()
        assertEquals("it waits to go on", 1, onDevice().size)
        runBlocking { queue.cancel(one) }
        assertEquals(DownloadItem.CANCELLED, row(one)!!.status)
        assertEquals(0, onDevice().size)
    }

    @Test fun cancelAllLeavesNothing() {
        dropsBefore(piece = 6)
        val one = waiting()
        run()
        runBlocking { queue.cancelAll() }
        assertEquals(DownloadItem.CANCELLED, row(one)!!.status)
        assertEquals(0, onDevice().size)
    }

    @Test fun offTheListOrTriedAgainAnUnfinishedFileGoes() {
        val gone = unfinished(DownloadItem.CANCELLED)
        runBlocking { queue.remove(gone) }
        assertNull(row(gone))
        assertEquals(0, onDevice().size)

        val again = unfinished(DownloadItem.FAILED)
        assertTrue(runBlocking { queue.retry(again) })
        assertEquals(0, onDevice().size)
        assertEquals(DownloadItem.QUEUED, row(again)!!.status)
        assertEquals("from the beginning", 0L, row(again)!!.bytesDone)
        drive.films[PATH] = film
        run()
        isThere(film)
    }

    @Test fun aFinishedFileStaysOnTheDevice() {
        drive.films[PATH] = film
        val one = waiting()
        assertEquals(Result.success(), run())
        val uri = row(one)!!.uri
        assertFalse("there is nothing to try again", runBlocking { queue.retry(one) })
        runBlocking { queue.remove(one) }
        assertNull(row(one))
        isThere(film)
        // Android may give a file the number of one that is gone: the entry of that one doesn't take it along.
        val old = runBlocking {
            dao.insertAll(listOf(DownloadItem(libraryId = library, sourcePath = "Films/Old.mkv", name = "Old.mkv", targetFolder = id, status = DownloadItem.CANCELLED, uri = uri))).single()
        }
        runBlocking { queue.remove(old) }
        isThere(film)
    }

    @Test fun aReasonThatStaysIsSaidOnEveryFileThatWaits() {
        drive.films[PATH] = film
        drive.films["Films/Two.mkv"] = film
        val one = waiting()
        val two = waiting("Films/Two.mkv")
        drive.refuses = SmbSecurityException()
        assertEquals(Result.failure(), run())
        val why = SmbErrors.describe(SmbSecurityException())
        assertEquals(listOf(DownloadItem.QUEUED to why, DownloadItem.QUEUED to why), listOf(one, two).map { row(it)!!.status to row(it)!!.error })

        drive.refuses = null
        assertEquals(Result.success(), run())
        assertEquals(listOf(DownloadItem.DONE to null, DownloadItem.DONE to null), listOf(one, two).map { row(it)!!.status to row(it)!!.error })
    }

    /** The run can end between taking a file from the queue and starting with it. */
    @Test fun aFileThatWasJustTakenWaitsWithTheOthers() {
        val one = waiting()
        runBlocking {
            assertEquals(1, dao.markRunning(one))
            dao.stoppedBecause(library, "Why")
        }
        assertEquals(DownloadItem.QUEUED to "Why", row(one)!!.let { it.status to it.error })
    }

    private fun states(vararg items: Long) = items.map { row(it)!!.status to row(it)!!.error }

    /** Away from home, one file at a time: the first one needs the drive, the server has the two behind it (D-213). */
    @Test fun aFileThatNeedsTheDriveDoesNotHoldUpThoseFromTheServer() {
        DownloadPrefs.setParallel(app, 1)
        drive.films[PATH] = film
        onlyOnTheDrive += PATH
        val running = CopyOnWriteArrayList<Int>()
        val one = waiting()
        val two = waiting("Films/Two.mkv")
        val three = waiting("Films/Three.mkv")
        server = MadeUpServer(film.size, {
            running += listOf(one, two, three).count { row(it)!!.status == DownloadItem.RUNNING }
            sends(it)
        }).film
        drive.refuses = SocketTimeoutException()
        assertEquals("the job runs again for the first one", Result.retry(), run())
        assertEquals(listOf(DownloadItem.QUEUED to null, DownloadItem.DONE to null, DownloadItem.DONE to null), states(one, two, three))
        assertEquals("one at a time", listOf(1, 1), running.toList())
        assertEquals("the drive isn't asked for each file", 1, drive.asked.get())

        drive.refuses = null
        assertEquals(Result.success(), run())
        assertEquals(DownloadItem.DONE, row(one)!!.status)
    }

    /** The same when the drive goes away in the middle of a file, which keeps its place. */
    @Test fun aDropOfTheDriveDoesNotHoldUpThoseFromTheServer() {
        DownloadPrefs.setParallel(app, 1)
        dropsBefore(piece = 6)
        onlyOnTheDrive += PATH
        server = MadeUpServer(film.size, { sends(it) }).film
        val one = waiting()
        val two = waiting("Films/Two.mkv")
        assertEquals(Result.retry(), run())
        assertEquals(listOf(DownloadItem.QUEUED to null, DownloadItem.DONE to null), states(one, two))
        val saved = row(one)!!.bytesDone
        assertNotEquals("a place was saved", 0L, saved)
        drive.reads.clear()
        drive.before = {}
        assertEquals(Result.success(), run())
        assertEquals("on from there", saved, drive.reads.first())
        assertEquals(DownloadItem.DONE, row(one)!!.status)
    }

    /** The drive is back while a file comes from the server: the one that waited is the next, before those behind it. */
    @Test fun aFileThatWaitedForTheDriveIsTakenWhenTheDriveIsBack() {
        DownloadPrefs.setParallel(app, 1)
        driveAgainMs = 200
        drive.films[PATH] = film
        onlyOnTheDrive += PATH
        drive.refuses = SocketTimeoutException()
        val one = waiting()
        val two = waiting("Films/Two.mkv")
        val three = waiting("Films/Three.mkv")
        val before = CopyOnWriteArrayList<String?>()
        server = MadeUpServer(film.size, {
            before += row(one)!!.status
            drive.refuses = null
            Thread.sleep(500)
            sends(it)
        }).film
        assertEquals(Result.success(), run())
        assertEquals("what it was when the second and the third began", listOf(DownloadItem.QUEUED, DownloadItem.DONE), before.toList())
        assertEquals(listOf(DownloadItem.DONE, DownloadItem.DONE, DownloadItem.DONE), listOf(one, two, three).map { row(it)!!.status })
    }

    /** A drive that refuses isn't asked again, and only what needs it says why. */
    @Test fun aDriveThatRefusesDoesNotStopThoseFromTheServer() {
        DownloadPrefs.setParallel(app, 1)
        driveAgainMs = 0
        onlyOnTheDrive += listOf(PATH, "Films/Four.mkv")
        server = MadeUpServer(film.size, { sends(it) }).film
        drive.refuses = SmbSecurityException()
        val items = listOf(PATH, "Films/Two.mkv", "Films/Three.mkv", "Films/Four.mkv").map { waiting(it) }.toLongArray()
        assertEquals(Result.failure(), run())
        val waits = DownloadItem.QUEUED to SmbErrors.describe(SmbSecurityException())
        assertEquals(listOf(waits, DownloadItem.DONE to null, DownloadItem.DONE to null, waits), states(*items))
        assertEquals(1, drive.asked.get())
    }

    /** The server doesn't have the second film after all, and the drive isn't there: it waits as well, and the server isn't asked again and again. */
    @Test fun whatTheServerDoesNotHaveWaitsForTheDriveToo() {
        DownloadPrefs.setParallel(app, 1)
        onlyOnTheDrive += PATH
        val refuses = MadeUpServer(film.size, { problem(404, "not_found") }, { sends(it) })
        server = refuses.film
        drive.refuses = SocketTimeoutException()
        val one = waiting()
        val two = waiting("Films/Two.mkv")
        val three = waiting("Films/Three.mkv")
        assertEquals(Result.retry(), run())
        assertEquals(listOf(DownloadItem.QUEUED to null, DownloadItem.QUEUED to null, DownloadItem.DONE to null), states(one, two, three))
        assertEquals(2, refuses.asked.size)
        assertEquals(1, drive.asked.get())
    }

    /** "Download films only over Wi-Fi" is on, and there is only mobile data (D-214): nobody is asked for anything. */
    @Test fun withoutWifiNothingBegins() {
        drive.films[PATH] = film
        onlyOnTheDrive += PATH
        val fromServer = MadeUpServer(film.size, { sends(it) })
        server = fromServer.film
        val one = waiting()
        val two = waiting("Films/Two.mkv")
        mayDownload = false
        assertEquals(Result.success(), run())
        assertEquals(listOf(DownloadItem.QUEUED to null, DownloadItem.QUEUED to null), states(one, two))
        assertEquals(0 to 0, drive.asked.get() to fromServer.asked.size)
        assertEquals("a job for Wi-Fi follows", 1, waitsForWifi.get())

        mayDownload = true
        assertEquals(Result.success(), run())
        assertEquals(listOf(DownloadItem.DONE to null, DownloadItem.DONE to null), states(one, two))
        assertEquals(1, waitsForWifi.get())
    }

    /** The Wi-Fi goes while one comes from the drive and one from the server, and the line holds, as over a VPN. Both keep what they have. */
    @Test fun whenTheWifiGoesTheyStopAndGoOnLaterFromThere() {
        DownloadPrefs.setParallel(app, 2)
        drive.films[PATH] = film
        onlyOnTheDrive += PATH
        val hasSome = CountDownLatch(1)
        val holds = MadeUpServer(film.size, { from ->
            sends(from, at = 5 * PIECE) {
                hasSome.countDown()
                untilStopped("Films/Two.mkv")
            }
        }, { sends(it) })
        server = holds.film
        drive.before = {
            if (it == 3 * PIECE) Thread.sleep(500) // The place is saved in this piece.
            if (it == 6 * PIECE) {
                assertTrue(hasSome.await(20, TimeUnit.SECONDS))
                mayDownload = false
                untilStopped(PATH)
            }
        }
        val one = waiting()
        val two = waiting("Films/Two.mkv")
        assertEquals(Result.success(), run())
        assertEquals(listOf(DownloadItem.QUEUED to null, DownloadItem.QUEUED to null), states(one, two))
        assertEquals("nothing is read after that", 6 * PIECE, drive.reads.last())
        assertEquals(1, waitsForWifi.get())
        val saved = listOf(one, two).map { row(it)!!.bytesDone }
        assertTrue("both have some of it: $saved", saved.all { it in 1 until film.size.toLong() })

        drive.reads.clear()
        drive.before = {}
        mayDownload = true
        assertEquals(Result.success(), run())
        assertEquals("both from there", saved, listOf(drive.reads.first(), holds.asked.last()))
        assertEquals(listOf(DownloadItem.DONE to null, DownloadItem.DONE to null), states(one, two))
    }

    /** The Wi-Fi goes when the last bytes are in, and the film isn't noted as done yet: it is afterwards, and nobody is asked for more. */
    @Test fun aFilmThatWasAllThereWhenTheWifiWentIsDoneLater() = runBlocking {
        val job = CompletableDeferred<Job>()
        val whole = MadeUpServer(film.size, { from ->
            sends(from, at = film.size.toLong()) {
                mayDownload = false
                runBlocking { job.await() }.cancel()
            }
        })
        server = whole.film
        val one = waiting()
        val run = launch(Dispatchers.Default) { job().doWork() }
        job.complete(run)
        run.join()
        assertEquals(DownloadItem.QUEUED to film.size.toLong(), row(one)!!.let { it.status to it.bytesDone })
        assertFalse("other apps don't see it yet", onDevice().single().seenByOthers)

        mayDownload = true
        assertEquals(Result.success(), job().doWork())
        assertEquals(DownloadItem.DONE to null, states(one).single())
        assertEquals("the server was asked once", listOf(0L), whole.asked.toList())
        assertEquals("the drive isn't needed", 0, drive.opened.get())
        isThere(film)
    }

    /** The same with a film from the drive. */
    @Test fun aFilmFromTheDriveThatWasAllThereIsDoneLater() {
        drive.films[PATH] = film
        val one = unfinished(DownloadItem.QUEUED, there = film.size)
        assertEquals(Result.success(), run())
        assertEquals(DownloadItem.DONE to null, states(one).single())
        assertEquals("nothing is read", 0, drive.reads.size)
        isThere(film)
    }

    /** The line breaks off with the Wi-Fi. No tries are counted and no longer and longer pauses made for that. */
    @Test fun aLineThatGoesWithTheWifiWaitsForWifi() {
        dropsBefore(piece = 6)
        val drop = drive.before
        drive.before = {
            if (it == 6 * PIECE) mayDownload = false
            drop(it)
        }
        val one = waiting()
        assertEquals(Result.success(), run())
        assertEquals(DownloadItem.QUEUED to null, states(one).single())
        assertEquals(1, waitsForWifi.get())
    }

    /**
     * Android stops the job as the Wi-Fi goes, before the job has seen it, and would make a longer pause before it each time. So a new one
     * takes its place at once, while the old one still waits for the drive.
     */
    @Test fun aJobThatIsStoppedWithoutWifiMakesWayForANewOne() = runBlocking {
        val waits = CountDownLatch(1)
        val goesOn = CountDownLatch(1)
        drive.films[PATH] = film
        drive.before = {
            if (it == 3 * PIECE) {
                waits.countDown()
                goesOn.await(60, TimeUnit.SECONDS)
            }
        }
        val one = waiting()
        val run = async(Dispatchers.Default) { job().doWork() }
        assertTrue(waits.await(20, TimeUnit.SECONDS))
        mayDownload = false
        run.cancel()
        until("a new job was asked for") { waitsForWifi.get() > 0 }
        assertFalse("the old one still waits for the drive", run.isCompleted)
        mayDownload = true
        goesOn.countDown()
        run.join()
        assertEquals(1, waitsForWifi.get())
        assertEquals(DownloadItem.QUEUED, row(one)!!.status)
    }

    /** With Wi-Fi, or with the switch off, it is as before: Android goes on with the same job. */
    @Test fun aJobThatIsStoppedOtherwiseIsLeftToAndroid() = runBlocking {
        val began = CountDownLatch(1)
        drive.films[PATH] = film
        drive.before = {
            began.countDown()
            untilStopped(PATH)
        }
        waiting()
        val run = async(Dispatchers.Default) { job().doWork() }
        assertTrue(began.await(20, TimeUnit.SECONDS))
        run.cancel()
        run.join()
        assertEquals("it was stopped in the first piece", listOf(0L), drive.reads.toList())
        assertEquals(0, waitsForWifi.get())
    }

    @Test fun withNothingToDownloadNoJobFollows() {
        mayDownload = false
        assertEquals(Result.success(), run())
        assertEquals(0, waitsForWifi.get())
    }

    /** Android starts the job when there is any network, or one without a limit (D-214). */
    @Test fun theJobAsksForTheRightNetwork() {
        val before = DownloadPrefs.onlyOverWifi(app)
        try {
            DownloadPrefs.setOnlyOverWifi(app, false)
            assertTrue(DownloadPrefs.mayDownload(app))
            assertEquals(NetworkType.CONNECTED, DownloadWorker.request(app).workSpec.constraints.requiredNetworkType)
            DownloadPrefs.setOnlyOverWifi(app, true)
            assertEquals(NetworkType.UNMETERED, DownloadWorker.request(app).workSpec.constraints.requiredNetworkType)
        } finally {
            DownloadPrefs.setOnlyOverWifi(app, before)
        }
    }

    /** Away from home it is tried again later, without a word; when the tries are used up it is a reason that stays. */
    @Test fun aDriveThatIsntThereIsSaidAfterTheLastTry() {
        drive.films[PATH] = film
        val one = waiting()
        drive.refuses = SocketTimeoutException()
        assertEquals(Result.retry(), run())
        assertNull(row(one)!!.error)
        assertEquals(Result.failure(), run(attempt = 20))
        assertEquals(SmbErrors.describe(SocketTimeoutException()), row(one)!!.error)
        assertEquals("with the next try the reason is gone", Result.retry(), run())
        assertNull(row(one)!!.error)
    }
}
