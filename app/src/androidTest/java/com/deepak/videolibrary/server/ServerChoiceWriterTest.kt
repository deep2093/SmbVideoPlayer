package com.deepak.videolibrary.server

import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.LibraryDatabase
import com.skywing.api.CoverChoice
import com.skywing.client.skywing.PendingChoice
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Covers and frames chosen on this device wait in the queue and show at once (Phase 3B, D-097). */
class ServerChoiceWriterTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: LibraryDatabase
    private lateinit var home: File
    private lateinit var dir: File
    private lateinit var pendingDir: File
    private lateinit var art: ServerArtwork
    private lateinit var writer: ServerChoiceWriter
    private var queued = 0
    private var now = 1_000L
    private val folder = ServerOwner("folder", "fld_1")

    @Before fun open() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        home = File(context.cacheDir, "writer-${System.nanoTime()}").apply { mkdirs() }
        dir = File(home, "server-art").apply { mkdirs() }
        pendingDir = File(dir, "pending")
        art = ServerArtwork(db, dir, importDone = { true }, onChanged = {})
        writer = ServerChoiceWriter(db, RoomPendingChoices(db, pendingDir), pendingDir, art, clock = { now }, onQueued = { queued++ })
        db.serverDao().putFolder(ServerFolderEntity("fld_1", "Films/Set"))
        art.reload()
    }

    @After fun close() {
        db.close()
        home.deleteRecursively()
    }

    private fun bitmap(width: Int = 64, height: Int = 36) = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }

    @Test fun choiceAndQueueInOneTransaction() = runBlocking {
        pendingDir.parentFile!!.deleteRecursively()
        File(home, "server-art").writeText("not a folder")
        val failed = runCatching { writer.picture(folder, bitmap(), bitmap()) }
        assertTrue(failed.isFailure)
        assertTrue(db.serverArtDao().allChoices().isEmpty())
        assertEquals(0, queued)
    }

    @Test fun aNewerChoiceReplacesTheQueuedOne() = runBlocking {
        writer.picture(folder, bitmap(), bitmap())
        val first = db.serverArtDao().allChoices().single()
        now = 2_000
        writer.picture(folder, bitmap(), bitmap())
        val second = db.serverArtDao().allChoices().single()
        assertEquals(2_000L, second.updatedAt)
        assertFalse("the replaced choice's picture goes", File(pendingDir, first.wide!!).exists())
        assertTrue(File(pendingDir, second.wide!!).isFile)
        assertTrue(File(pendingDir, second.tall!!).isFile)
        assertEquals(2, queued)
    }

    @Test fun resetQueuesAnEmptyCover() = runBlocking {
        writer.reset(folder)
        val row = db.serverArtDao().allChoices().single()
        assertEquals(PendingChoice.COVER, row.slot)
        assertEquals("reset", artJson.decodeFromString(CoverChoice.serializer(), row.cover!!).mode)
        assertEquals(SlotAnswer.Empty, art.folderCover("original:Films/Set"))
    }

    @Test fun theCardChangesBeforeTheServerAnswers() = runBlocking {
        writer.picture(folder, bitmap(), bitmap(48, 64))
        val answer = art.folderCover("original:Films/Set")
        assertTrue(answer is SlotAnswer.Picture)
        assertEquals(pendingDir, (answer as SlotAnswer.Picture).file.parentFile)
        writer.mode(folder, "collage")
        assertEquals(SlotAnswer.Mode(com.deepak.videolibrary.artwork.ArtworkMode.COLLAGE), art.folderCover("original:Films/Set"))
    }

    @Test fun aChoiceNeverWaitsForTheSyncLock() = runBlocking {
        val syncLock = Mutex()
        syncLock.lock()
        withTimeout(5_000) { writer.mode(folder, "none") }
        assertEquals(1, db.serverArtDao().allChoices().size)
        syncLock.unlock()
    }

    @Test fun framesAndTheirResetGoAsFrameChoices() = runBlocking {
        writer.frame("itm_1", bitmap(1280, 720))
        val row = db.serverArtDao().allChoices().single()
        assertEquals(PendingChoice.FRAME, row.slot)
        val saved = android.graphics.BitmapFactory.decodeFile(File(pendingDir, row.frame!!).path)
        assertEquals(640, saved.width)
        writer.resetFrame("itm_1")
        assertNull(db.serverArtDao().allChoices().single().frame)
    }

    @Test fun aMovingCoverKeepsItsKind() = runBlocking {
        writer.moving(folder, "GIF89a-sample".toByteArray())
        assertTrue(db.serverArtDao().allChoices().single().moving!!.endsWith(".gif"))
        writer.moving(folder, byteArrayOf(-1, -40, -1, 0))
        assertTrue(db.serverArtDao().allChoices().single().moving!!.endsWith(".strip8.jpg"))
    }

    // Final review C1: the server takes pictures only with "custom"; a provider's picture sent as a picture is custom too.
    @Test fun aPictureAlwaysGoesAsCustom() = runBlocking {
        writer.picture(ServerOwner("name", "nam_1"), bitmap(), bitmap())
        val row = db.serverArtDao().allChoices().single()
        assertEquals("custom", artJson.decodeFromString(CoverChoice.serializer(), row.cover!!).mode)
    }
}

