package com.deepak.videolibrary.server

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.VideoEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Stop using SkyWing Server drops the server's artwork and keeps the device's own (Phase 3B, D-106). */
class DetachArtworkTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: LibraryDatabase
    private lateinit var home: File
    private lateinit var serverArt: File
    private lateinit var thumbs: File

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        home = File(context.cacheDir, "detach-art-${System.nanoTime()}").apply { mkdirs() }
        serverArt = File(home, "server-art").apply { mkdirs() }
        thumbs = File(home, "thumbs").apply { mkdirs() }
    }

    @After fun close() {
        db.close()
        home.deleteRecursively()
    }

    private suspend fun video(path: String, serverId: String?, status: String): Long = db.dao().insertVideo(
        VideoEntity(
            relativePath = path, name = path, parentDir = "", size = 1, modified = 1, groupKey = path, thumbStatus = status,
            lastSeenSession = 1, addedAt = 1, serverId = serverId,
        ),
    )

    private suspend fun serverRows() {
        val art = db.serverArtDao()
        art.putOwner(ServerArtOwnerEntity("item", "itm_1", "{}", 1))
        art.putFile(ServerArtFileEntity("item", "itm_1", "thumb", false, 1, "item-itm_1-thumb-1.jpg"))
        art.putName(ServerNameEntity("virtual:Group", "nam_1", "virtual"))
        art.putChoice(PendingChoiceEntity("item", "itm_1", "frame", 5, null, null, null, null, "pending/f.jpg", 1))
        File(serverArt, "item-itm_1-thumb-1.jpg").writeText("x")
    }

    private fun forget() = runBlocking {
        forgetServerArtwork(db, serverArt) { id -> File(thumbs, "$id.jpg").isFile }
    }

    @Test fun stopUsingDropsServerArtworkAndKeepsLocal() = runBlocking {
        serverRows()
        val local = File(thumbs, "custom.jpg").apply { writeText("mine") }
        forget()
        val art = db.serverArtDao()
        assertTrue(art.allOwners().isEmpty())
        assertTrue(art.allFiles().isEmpty())
        assertTrue(art.allNames().isEmpty())
        assertTrue(art.allChoices().isEmpty())
        assertFalse(serverArt.exists())
        assertEquals("mine", local.readText())
    }

    @Test fun rowsWithoutALocalThumbnailGoBackToPending() = runBlocking {
        val fromServer = video("a.mkv", "itm_1", "DONE")
        val ownThumb = video("b.mkv", "itm_2", "DONE")
        File(thumbs, "$ownThumb.jpg").writeText("local")
        val failed = video("c.mkv", null, "FAILED")
        forget()
        assertEquals("PENDING", db.dao().findVideoById(fromServer)!!.thumbStatus)
        assertEquals("DONE", db.dao().findVideoById(ownThumb)!!.thumbStatus)
        assertEquals("FAILED", db.dao().findVideoById(failed)!!.thumbStatus)
    }

    @Test fun clearCacheWhileAttachedKeepsServerThumbnailsDone() = runBlocking {
        serverRows()
        val withServerThumb = video("a.mkv", "itm_1", "DONE")
        val without = video("b.mkv", "itm_2", "DONE")
        db.dao().resetAllThumbs()
        db.serverArtDao().markServerThumbsDone()
        assertEquals("DONE", db.dao().findVideoById(withServerThumb)!!.thumbStatus)
        assertEquals("PENDING", db.dao().findVideoById(without)!!.thumbStatus)
    }

    @Test fun attachedThumbnailJobSkipsWhatTheServerHas() = runBlocking {
        video("a.mkv", "itm_1", "PENDING")
        val own = video("b.mkv", null, "PENDING")
        assertEquals(listOf(own), db.serverArtDao().pendingThumbsWithoutServer(10).map { it.id })
    }
}
