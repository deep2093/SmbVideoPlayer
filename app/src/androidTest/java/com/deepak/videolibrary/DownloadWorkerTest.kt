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
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.deepak.videolibrary.downloads.DownloadItem
import com.deepak.videolibrary.downloads.DownloadPaths
import com.deepak.videolibrary.downloads.DownloadPrefs
import com.deepak.videolibrary.downloads.DownloadQueue
import com.deepak.videolibrary.downloads.DownloadStore
import com.deepak.videolibrary.downloads.DownloadWorker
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
    private val atOnce = DownloadPrefs.parallel(app)

    /** Twelve pieces. */
    private val film = Random(7).nextBytes(12 * PIECE.toInt())

    private class MadeUpDrive : Drive {
        val films = ConcurrentHashMap<String, ByteArray>()
        val opened = AtomicInteger()

        /** Where it was read. */
        val reads = CopyOnWriteArrayList<Long>()

        /** Runs before each read with its place in the film. */
        @Volatile var before: (Long) -> Unit = {}
        @Volatile var refuses: Exception? = null

        /** Runs when a film is closed. */
        @Volatile var closing: () -> Unit = {}

        override fun open() {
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
            override fun createWorker(context: Context, name: String, params: WorkerParameters) = DownloadWorker(context, params, { services }, { drive })
        }).build()

    /** One run of the job, as WorkManager starts it. */
    private fun run(attempt: Int = 0): Result = runBlocking { job(attempt).doWork() }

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

    /** What an app that was closed in the middle leaves behind: a hidden file and its entry. */
    private fun unfinished(status: String): Long = runBlocking {
        val uri = app.contentResolver.insert(
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "One.mkv")
                put(MediaStore.MediaColumns.RELATIVE_PATH, DownloadPaths.relativePath(id))
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        )!!
        app.contentResolver.openOutputStream(uri)!!.use { it.write(film, 0, 1_000) }
        dao.insertAll(
            listOf(
                DownloadItem(
                    libraryId = library, sourcePath = PATH, name = "One.mkv", targetFolder = id, size = film.size.toLong(), bytesDone = 1_000, status = status,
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
