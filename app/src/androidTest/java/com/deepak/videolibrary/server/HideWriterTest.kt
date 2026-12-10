package com.deepak.videolibrary.server

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.HiddenItem
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.VideoEntity
import com.skywing.client.skywing.HiddenKind
import com.skywing.client.skywing.PendingWrite
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Hides and unhides write the app's row and the pending write in one transaction (D-082). */
class HideWriterTest {
    private val key = "nas/share"
    private var now = 100L
    private lateinit var db: LibraryDatabase
    private lateinit var writer: HideWriter
    private lateinit var pending: RoomPendingWrites

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, LibraryDatabase::class.java).build()
        writer = HideWriter(db, key) { now }
        pending = RoomPendingWrites(db)
    }

    @After fun close() = db.close()

    private fun test(block: suspend () -> Unit) = runBlocking { block() }

    private suspend fun video(path: String, serverId: String?) = db.dao().insertVideo(
        VideoEntity(
            relativePath = path, name = path.substringAfterLast('/'), parentDir = path.substringBeforeLast('/', ""), size = 1,
            modified = 1, groupKey = "g", lastSeenSession = 0, addedAt = 1, serverId = serverId,
        ),
    )

    private suspend fun hides() = db.libraryState().savedHidden(key)
    private suspend fun hidden(path: String, kind: String = "FILE") = hides().any { it.kind == kind && it.target == path }

    @Test fun hideWritesRowAndPendingTogether() = test {
        video("USB/a.mkv", "i1")
        assertTrue(writer.hide("USB/a.mkv", directory = false))
        assertTrue(hidden("USB/a.mkv"))
        assertEquals(listOf(PendingWrite(HiddenKind.ITEM, "i1", hidden = true, updatedAt = 100)), pending.all())
    }

    @Test fun lastOfThreeTapsIsTheOneQueued() = test {
        video("USB/a.mkv", "i1")
        writer.hide("USB/a.mkv", directory = false)
        now = 200
        writer.unhide(hides().single())
        now = 300
        writer.hide("USB/a.mkv", directory = false)
        assertEquals(listOf(PendingWrite(HiddenKind.ITEM, "i1", hidden = true, updatedAt = 300)), pending.all())
        assertTrue(hidden("USB/a.mkv"))
    }

    @Test fun unknownTargetStaysLocal() = test {
        video("USB/local.mkv", null)
        assertFalse(writer.hide("USB/local.mkv", directory = false))
        assertFalse(writer.hide("USB/Nowhere", directory = true))
        assertTrue(hidden("USB/local.mkv"))
        assertTrue(hidden("USB/Nowhere", "DIRECTORY"))
        assertTrue(pending.all().isEmpty())
    }

    @Test fun groupHideStaysLocal() = test {
        val group = HiddenItem(key, "GROUP", "actor", "actor")
        db.libraryState().hide(group)
        assertFalse(writer.unhide(group))
        assertTrue(hides().isEmpty())
        assertTrue(pending.all().isEmpty())
    }

    @Test fun unhideAllQueuesEveryKnownTarget() = test {
        video("USB/a.mkv", "i1")
        db.serverDao().putFolder(ServerFolderEntity("f1", "USB/Films"))
        db.libraryState().hide(HiddenItem(key, "FILE", "USB/a.mkv", "a.mkv"))
        db.libraryState().hide(HiddenItem(key, "DIRECTORY", "USB/Films", "Films"))
        db.libraryState().hide(HiddenItem(key, "FILE", "USB/local.mkv", "local.mkv"))
        db.libraryState().hide(HiddenItem(key, "GROUP", "actor", "actor"))
        assertEquals(2, writer.unhideAll())
        assertTrue(hides().isEmpty())
        assertEquals(
            setOf(PendingWrite(HiddenKind.ITEM, "i1", false, 100), PendingWrite(HiddenKind.FOLDER, "f1", false, 100)),
            pending.all().toSet(),
        )
    }

    @Test fun queueAllHidesAfterARestore() = test {
        video("USB/a.mkv", "i1")
        db.serverDao().putFolder(ServerFolderEntity("f1", "USB/Films"))
        db.libraryState().hide(HiddenItem(key, "FILE", "USB/a.mkv", "a.mkv"))
        db.libraryState().hide(HiddenItem(key, "DIRECTORY", "USB/Films", "Films"))
        db.libraryState().hide(HiddenItem(key, "FILE", "USB/local.mkv", "local.mkv"))
        assertEquals(2, writer.queueAllHides())
        assertEquals(
            setOf(PendingWrite(HiddenKind.ITEM, "i1", true, 100), PendingWrite(HiddenKind.FOLDER, "f1", true, 100)),
            pending.all().toSet(),
        )
        assertEquals(3, hides().size)
    }
}
