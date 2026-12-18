package com.deepak.videolibrary.server

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.CustomFolderEntity
import com.deepak.videolibrary.data.HiddenItem
import com.deepak.videolibrary.data.KeptAssignments
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.PlaybackStateEntity
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.scan.GroupingRule
import com.skywing.api.ItemEntry
import com.skywing.api.LibraryChanges
import com.skywing.api.ProgressChanges
import com.skywing.api.RemovedIds
import com.skywing.client.connect.LeaveResult
import com.skywing.client.skywing.PathMapping
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

/** Stop using SkyWing Server (doc 06 section 3.3) on an in-memory library database. */
class DetachTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val key = "nas/share"
    private val scope = ServerScope(PathMapping("USB", ""), listOf("USB"), GroupingRule.COMMA_OR_HYPHEN)
    private lateinit var db: LibraryDatabase
    private lateinit var keptFile: File
    private val calls = mutableListOf<String>()

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        keptFile = File(context.cacheDir, "kept-${UUID.randomUUID()}.json")
    }

    @After fun close() {
        db.close()
        keptFile.delete()
    }

    private fun detach(leave: suspend () -> LeaveResult = { calls += "leave"; LeaveResult.Left }) = Detach(
        flush = { calls += "flush" },
        leave = leave,
        forgetKey = { calls += "forgetKey" },
        clearSecrets = { calls += "clearSecrets" },
        clearAttachment = { calls += "clearAttachment" },
        clearServerData = { calls += "clearServerData"; db.serverDao().clearServerData() },
        close = { calls += "close" },
    )

    private fun item(id: String, sharePath: String) = ItemEntry(
        id = id, folderId = "f", sharePath = sharePath, name = sharePath.substringAfterLast('/'), size = 100,
        modifiedAt = 1_000, addedAt = 5_000, durationMs = 60_000, changeSeq = 1,
    )

    private suspend fun attachedLibrary() {
        db.dao().insertVideo(
            VideoEntity(
                relativePath = "USB/Films/a.mkv", name = "a.mkv", parentDir = "USB/Films", size = 100, modified = 1_000,
                groupKey = "g", lastSeenSession = 1, addedAt = 1, serverId = "i1", serverDurationMs = 60_000, serverMark = 3,
            ),
        )
        db.libraryState().hide(HiddenItem(key, "FILE", "USB/Films/b.mkv", "b.mkv", syncMark = 2))
        db.libraryState().putProgress(PlaybackStateEntity(key, "USB/Films/a.mkv", 30_000, 60_000))
        db.dao().createFolder(CustomFolderEntity("Favourites"))
        val server = db.serverDao()
        server.putFolder(ServerFolderEntity("f", "USB/Films", serverMark = 3))
        server.putSyncState(ServerSyncEntity(FEED_LIBRARY, "e:9", resyncing = false, keepLocalHides = false, generation = 3, scopeKey = "k"))
        server.putPendingHide(PendingHideEntity("item", "i1", hidden = true, updatedAt = 1, queuedAt = 1))
    }

    private suspend fun assertLocalLibraryKept() {
        val row = db.dao().findVideo("USB/Films/a.mkv")
        assertNotNull(row)
        assertEquals(100L, row!!.size)
        assertNull(row.serverId)
        assertNull(row.serverDurationMs)
        assertEquals(0L, row.serverMark)
        val hide = db.libraryState().savedHidden(key).single()
        assertEquals("USB/Films/b.mkv", hide.target)
        assertEquals(0L, hide.syncMark)
        assertEquals(30_000L, db.libraryState().progress(key, "USB/Films/a.mkv")?.positionMs)
        assertTrue(db.dao().isCustomFolder("Favourites"))
        assertNull(db.serverDao().folder("f"))
        assertNull(db.serverDao().syncState(FEED_LIBRARY))
        assertEquals(0, db.serverDao().pendingHideCount())
    }

    @Test fun detachFlushesFirst() = runBlocking {
        detach().run()
        assertEquals(listOf("flush", "leave", "clearServerData", "forgetKey", "clearSecrets", "clearAttachment", "close"), calls)
    }

    @Test fun detachForgetsKeyTokenAndAttachmentButKeepsTheLibrary() = runBlocking {
        attachedLibrary()
        assertEquals(LeaveResult.Left, detach().run())
        assertTrue(calls.containsAll(listOf("forgetKey", "clearSecrets", "clearAttachment")))
        assertLocalLibraryKept()
    }

    /** Phase 4C (D-133): leaving on a server-only device empties the library, so the first-run choice comes back. */
    @Test fun serverOnlyLeavesNoVideos() = runBlocking {
        attachedLibrary()
        val serverOnly = Detach(
            flush = {}, leave = { LeaveResult.Left }, forgetKey = {}, clearSecrets = {}, clearAttachment = {},
            clearServerData = { db.serverDao().clearServerData() }, close = {},
            forgetVideos = { db.dao().deleteAllVideos() },
        )
        assertEquals(LeaveResult.Left, serverOnly.run())
        assertNull(db.dao().findVideo("USB/Films/a.mkv"))
        assertEquals(0, db.dao().allStamps().size)
        assertNull(db.serverDao().syncState(FEED_LIBRARY))
    }

    @Test fun unreachableServerStillDetaches() = runBlocking {
        attachedLibrary()
        assertEquals(LeaveResult.ServerNotReached, detach(leave = { LeaveResult.ServerNotReached }).run())
        assertTrue(calls.containsAll(listOf("forgetKey", "clearSecrets", "clearAttachment", "close")))
        assertLocalLibraryKept()
    }

    @Test fun attachAgainLosesNothing() = runBlocking {
        val sink = RoomLibrarySink(db, { scope }, KeptAssignments(keptFile), key)
        suspend fun firstSync() {
            sink.syncPoint()
            sink.applyPage(LibraryChanges(emptyList(), listOf(item("i1", "Films/a.mkv")), RemovedIds(emptyList(), emptyList()), "e:1", hasMore = false), resyncing = true)
            sink.finishResync()
        }
        firstSync()
        val before = db.dao().findVideo("USB/Films/a.mkv")!!
        db.libraryState().putProgress(PlaybackStateEntity(key, "USB/Films/a.mkv", 30_000, 60_000))
        db.libraryState().hide(HiddenItem(key, "FILE", "USB/Films/a.mkv", "a.mkv"))
        detach().run()
        firstSync()
        val after = db.dao().findVideo("USB/Films/a.mkv")!!
        assertEquals(before.id, after.id)
        assertEquals("i1", after.serverId)
        assertEquals(30_000L, db.libraryState().progress(key, "USB/Films/a.mkv")?.positionMs)
        assertTrue(db.libraryState().savedHidden(key).any { it.target == "USB/Films/a.mkv" })
    }

    /** Rule 8 (Phase 4B): the positions stay; what waited for the server and the cursor go, for good. */
    @Test fun thePositionsStayAndNothingWaitsAnyMore() = runBlocking {
        attachedLibrary()
        val film = "USB/Films/a.mkv"
        val rows = RoomProgress(db, { scope }, key)
        rows.cursor()
        rows.applyPage(ProgressChanges(emptyList(), "p:1", hasMore = false))
        db.libraryState().putProgress(PlaybackStateEntity(key, film, 30_000, 60_000, hidden = true, updatedAt = 7, removedAt = 8, saveUnsent = true, removalUnsent = true))
        detach().run()
        assertEquals(PlaybackStateEntity(key, film, 30_000, 60_000, hidden = true, updatedAt = 7, removedAt = 8), db.libraryState().progress(key, film))
        assertNull(db.serverDao().syncState(FEED_PROGRESS))
        // A page of a sync that was on its way.
        rows.applyPage(ProgressChanges(emptyList(), "p:2", hasMore = false))
        assertNull(db.serverDao().syncState(FEED_PROGRESS))
    }
}
