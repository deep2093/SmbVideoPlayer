package com.deepak.videolibrary.server

import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.VideoEntity
import com.skywing.api.ArtworkChanges
import com.skywing.api.ArtworkEntry
import com.skywing.api.ArtworkPicture
import com.skywing.api.ReviewCounts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** The server's pictures copied to the device (Phase 3B, D-108), with a fake download. */
class ServerPicturesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: LibraryDatabase
    private lateinit var dir: File
    private lateinit var sink: RoomArtworkSink
    private var closing = false
    private var changed = 0
    private val asked = mutableListOf<HttpUrl>()
    private var bytesFor: (HttpUrl) -> ByteArray = { JPEG }
    private var fetch: suspend (HttpUrl, File) -> Boolean = { url, file ->
        asked += url
        file.writeBytes(bytesFor(url))
        true
    }

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        dir = File(context.cacheDir, "server-art-test").apply { deleteRecursively(); mkdirs() }
        sink = RoomArtworkSink(db, {}, {})
    }

    @After fun close() {
        db.close()
        dir.deleteRecursively()
    }

    private fun test(block: suspend () -> Unit) = runBlocking { block() }

    private fun pictures() = ServerPictures(
        db,
        dir,
        closing = { closing },
        urlFor = { want -> "https://home.test/${want.ownerKind}/${want.ownerId}/${want.slot}?v=${want.version}&tall=${want.tall}".toHttpUrl() },
        fetch = { url, file -> fetch(url, file) },
        onChanged = { changed++ },
    )

    private fun picture(version: Long, hasTall: Boolean = false, moving: Boolean = false) =
        ArtworkPicture(version, moving = moving, hasTall = hasTall, source = "auto")

    private suspend fun feed(vararg entries: ArtworkEntry) =
        sink.applyPage(ArtworkChanges(entries.toList(), "c", false, ReviewCounts()), false)

    private fun thumbOf(id: String, version: Long) = ArtworkEntry("item", id, thumb = picture(version), changeSeq = version)

    private fun names() = dir.list().orEmpty().filter { it != "pending" }.toSet()

    @Test fun fetchedPictureIsRecordedAndOldOneDeleted() = test {
        feed(thumbOf("itm_1", 1))
        assertEquals(FillResult(fetched = 1, failed = 0, left = 0), pictures().fillBatch())
        assertEquals(setOf("item-itm_1-thumb-1.jpg"), names())
        assertEquals(1L, db.serverArtDao().file("item", "itm_1", "thumb", false)!!.version)
        feed(thumbOf("itm_1", 2))
        assertEquals(FillResult(fetched = 1, failed = 0, left = 0), pictures().fillBatch())
        assertEquals(setOf("item-itm_1-thumb-2.jpg"), names())
        assertEquals("item-itm_1-thumb-2.jpg", db.serverArtDao().file("item", "itm_1", "thumb", false)!!.file)
        assertTrue(changed > 0)
    }

    @Test fun namesFitTheDisplayCode() = test {
        bytesFor = { url -> if ("fld_1" in url.encodedPath) "GIF89a-sample".toByteArray() else JPEG }
        feed(
            ArtworkEntry("item", "itm_1", cover = picture(5, hasTall = true), changeSeq = 5),
            ArtworkEntry("folder", "fld_1", cover = picture(6, moving = true), changeSeq = 6),
            ArtworkEntry("name", "nam_1", cover = picture(7, moving = true), changeSeq = 7),
        )
        pictures().fillBatch()
        assertEquals(
            setOf("item-itm_1-cover-5.jpg", "item-itm_1-cover-5_t.jpg", "folder-fld_1-cover-6.gif", "name-nam_1-cover-7.strip8.jpg"),
            names(),
        )
    }

    @Test fun aFailedDownloadKeepsTheOldFileAndRetries() = test {
        feed(thumbOf("itm_1", 1))
        pictures().fillBatch()
        feed(thumbOf("itm_1", 2))
        val working = fetch
        fetch = { _, file -> file.writeBytes(byteArrayOf(1)); false }
        assertEquals(FillResult(fetched = 0, failed = 1, left = 1), pictures().fillBatch())
        assertEquals(setOf("item-itm_1-thumb-1.jpg"), names())
        assertEquals(1L, db.serverArtDao().file("item", "itm_1", "thumb", false)!!.version)
        fetch = working
        assertEquals(FillResult(fetched = 1, failed = 0, left = 0), pictures().fillBatch())
        assertEquals(setOf("item-itm_1-thumb-2.jpg"), names())
    }

    @Test fun anOwnerRemovedMidDownloadRecordsNothingAndDeletesTheFile() = test {
        feed(thumbOf("itm_1", 1))
        fetch = { _, file ->
            feed(ArtworkEntry("item", "itm_1", removed = true, changeSeq = 2))
            file.writeBytes(JPEG)
            true
        }
        pictures().fillBatch()
        assertNull(db.serverArtDao().file("item", "itm_1", "thumb", false))
        assertTrue(names().isEmpty())
    }

    @Test fun aRecordedThumbnailMarksTheRowDone() = test {
        db.dao().insertVideo(
            VideoEntity(
                relativePath = "Films/a.mkv", name = "a.mkv", parentDir = "Films", size = 1, modified = 1, groupKey = "a",
                lastSeenSession = 1, addedAt = 1, serverId = "itm_1",
            ),
        )
        assertEquals("PENDING", db.serverDao().videoByServerId("itm_1")!!.thumbStatus)
        feed(thumbOf("itm_1", 1))
        pictures().fillBatch()
        assertEquals("DONE", db.serverDao().videoByServerId("itm_1")!!.thumbStatus)
    }

    @Test fun closingStopsTheFill() = test {
        feed(thumbOf("itm_1", 1), thumbOf("itm_2", 1), thumbOf("itm_3", 1))
        val working = fetch
        fetch = { url, file -> working(url, file).also { closing = true } }
        assertEquals(FillResult(fetched = 1, failed = 0, left = 2), pictures().fillBatch())
        assertEquals(1, asked.size)
    }

    @Test fun deleteUnusedRemovesOrphans() = test {
        feed(thumbOf("itm_1", 1))
        pictures().fillBatch()
        File(dir, "stray.jpg").writeBytes(JPEG)
        File(dir, "item-itm_9-thumb-1.jpg.part").writeBytes(JPEG)
        val waiting = File(dir, "pending").apply { mkdirs() }.resolve("chosen.jpg").apply { writeBytes(JPEG) }
        assertEquals(2, pictures().deleteUnused())
        assertEquals(setOf("item-itm_1-thumb-1.jpg"), names())
        assertTrue(waiting.exists())
    }

    @Test fun librarySyncIsNotHeldUpByPictures() = runBlocking {
        feed(thumbOf("itm_1", 1))
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        fetch = { _, file ->
            started.complete(Unit)
            gate.await()
            file.writeBytes(JPEG)
            true
        }
        val fill = async(Dispatchers.IO) { pictures().fillBatch() }
        withTimeout(10_000) { started.await() }
        withTimeout(5_000) {
            db.withTransaction {
                db.dao().insertVideo(
                    VideoEntity(
                        relativePath = "Films/b.mkv", name = "b.mkv", parentDir = "Films", size = 1, modified = 1, groupKey = "b",
                        lastSeenSession = 1, addedAt = 1, serverId = "itm_2",
                    ),
                )
            }
        }
        gate.complete(Unit)
        assertEquals(1, fill.await().fetched)
        assertFalse(File(dir, "item-itm_1-thumb-1.jpg.part").exists())
    }

    private companion object {
        val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0x10, 0x4A, 0x46, 0x49, 0x46)
    }

    // Final review I4: a picture that keeps failing goes to the back, so it never holds the others up.
    @Test fun aPictureThatKeepsFailingDoesNotHoldTheOthersUp() = test {
        feed(thumbOf("itm_1", 1), thumbOf("itm_2", 1))
        var bad: String? = null
        fetch = { url, file ->
            if (bad == null) bad = url.encodedPath
            if (url.encodedPath == bad) false else true.also { file.writeBytes(JPEG) }
        }
        val fill = pictures()
        assertEquals(FillResult(fetched = 0, failed = 1, left = 2), fill.fillBatch(max = 1))
        assertEquals(FillResult(fetched = 1, failed = 0, left = 1), fill.fillBatch(max = 1))
    }

    // Device check on the tablet (2026-12-14): copying thumbnails for videos already done wrote each video row, and
    // every write reloaded the Videos grid, so "Loading videos…" flashed for a minute. Those rows are not written now.
    @Test fun thumbnailsOfVideosAlreadyDoneWriteNoVideoRow() = runBlocking {
        for (n in 1..3) {
            db.dao().insertVideo(
                VideoEntity(
                    relativePath = "Films/$n.mkv", name = "$n.mkv", parentDir = "Films", size = 1, modified = 1, groupKey = "$n",
                    lastSeenSession = 1, addedAt = 1, serverId = "itm_$n", thumbStatus = "DONE",
                ),
            )
        }
        feed(thumbOf("itm_1", 1), thumbOf("itm_2", 1), thumbOf("itm_3", 1))
        val reloads = java.util.concurrent.atomic.AtomicInteger()
        val watch = launch(Dispatchers.Default) { db.dao().observeVideoCount().collect { reloads.incrementAndGet() } }
        withTimeout(5_000) { while (reloads.get() == 0) delay(10) }
        delay(300)
        val before = reloads.get()
        assertEquals(3, pictures().fillBatch().fetched)
        delay(500)
        watch.cancel()
        assertEquals("no video row was written", before, reloads.get())
    }
}

