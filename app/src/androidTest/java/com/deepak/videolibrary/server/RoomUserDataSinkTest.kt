package com.deepak.videolibrary.server

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.HiddenItem
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.scan.GroupingRule
import com.skywing.api.HiddenEntry
import com.skywing.api.UserDataChanges
import com.skywing.client.skywing.HiddenKind
import com.skywing.client.skywing.PathMapping
import com.skywing.client.skywing.PendingWrite
import com.skywing.client.skywing.SyncPoint
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The user-data sink over `hidden_items` (D-082), on an in-memory library database. */
class RoomUserDataSinkTest {
    private val key = "nas/share"
    private lateinit var db: LibraryDatabase
    private var scope = ServerScope(PathMapping("USB", ""), listOf("USB"), GroupingRule.COMMA_OR_HYPHEN)
    private lateinit var sink: RoomUserDataSink
    private lateinit var pending: RoomPendingWrites

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, LibraryDatabase::class.java).build()
        sink = RoomUserDataSink(db, { scope }, key)
        pending = RoomPendingWrites(db)
    }

    @After fun close() = db.close()

    private fun test(block: suspend () -> Unit) = runBlocking { block() }

    private fun entry(kind: String, id: String, sharePath: String, hidden: Boolean, at: Long = 100, label: String = "") =
        HiddenEntry(kind = kind, targetId = id, sharePath = sharePath, label = label, hidden = hidden, updatedAt = at, changeSeq = 1)

    private fun page(vararg entries: HiddenEntry, cursor: String = "u:1") = UserDataChanges(entries.toList(), cursor, hasMore = false)

    private suspend fun linked(path: String, serverId: String) = db.dao().insertVideo(
        VideoEntity(
            relativePath = path, name = path.substringAfterLast('/'), parentDir = path.substringBeforeLast('/', ""), size = 1,
            modified = 1, groupKey = "g", lastSeenSession = 0, addedAt = 1, serverId = serverId,
        ),
    )

    private suspend fun hides() = db.libraryState().savedHidden(key)
    private suspend fun hidden(path: String, kind: String = "FILE") = hides().any { it.kind == kind && it.target == path }
    private suspend fun hideLocally(path: String, kind: String = "FILE") = db.libraryState().hide(HiddenItem(key, kind, path, path.substringAfterLast('/')))

    @Test fun firstPullIsNotAResync() = test {
        assertEquals(SyncPoint(null, false), sink.syncPoint())
    }

    @Test fun pageHidesAndShows() = test {
        linked("USB/a.mkv", "i1")
        sink.applyPage(page(entry("item", "i1", "a.mkv", hidden = true, label = "A film")), resyncing = false)
        assertEquals(listOf(HiddenItem(key, "FILE", "USB/a.mkv", "A film")), hides())
        assertEquals(SyncPoint("u:1", false), sink.syncPoint())
        sink.applyPage(page(entry("item", "i1", "a.mkv", hidden = false, at = 200), cursor = "u:2"), resyncing = false)
        assertTrue(hides().isEmpty())
    }

    @Test fun pageNeverReplacesAPendingTarget() = test {
        linked("USB/a.mkv", "i1")
        pending.put(PendingWrite(HiddenKind.ITEM, "i1", hidden = false, updatedAt = 500))
        sink.applyPage(page(entry("item", "i1", "a.mkv", hidden = true, at = 900)), resyncing = false)
        assertFalse(hidden("USB/a.mkv"))
    }

    @Test fun entryLosesToANewerPendingWrite() = test {
        linked("USB/a.mkv", "i1")
        pending.put(PendingWrite(HiddenKind.ITEM, "i1", hidden = false, updatedAt = 500))
        sink.applyEntry(entry("item", "i1", "a.mkv", hidden = true, at = 400))
        assertFalse(hidden("USB/a.mkv"))
    }

    @Test fun entryWinsOverAnOlderPendingWrite() = test {
        linked("USB/a.mkv", "i1")
        pending.put(PendingWrite(HiddenKind.ITEM, "i1", hidden = false, updatedAt = 500))
        sink.applyEntry(entry("item", "i1", "a.mkv", hidden = true, at = 600))
        assertTrue(hidden("USB/a.mkv"))
    }

    @Test fun folderEntryMapsThroughServerFolders() = test {
        db.serverDao().putFolder(ServerFolderEntity("f1", "USB/Films/Set"))
        sink.applyPage(page(entry("folder", "f1", "Elsewhere/Set", hidden = true)), resyncing = false)
        assertTrue(hidden("USB/Films/Set", "DIRECTORY"))
        assertFalse(hidden("USB/Elsewhere/Set", "DIRECTORY"))
    }

    @Test fun itemEntryWithoutARowMapsByItsPath() = test {
        sink.applyPage(page(entry("item", "i7", "Films/b.mkv", hidden = true)), resyncing = false)
        assertTrue(hidden("USB/Films/b.mkv"))
    }

    @Test fun entryWithNoPlaceHereIsSkipped() = test {
        scope = ServerScope(PathMapping("USB", ""), listOf("USB/Films"), GroupingRule.COMMA_OR_HYPHEN)
        sink.applyPage(
            page(entry("item", "i9", "Music/x.mkv", hidden = true), entry("person", "p1", "Films/y.mkv", hidden = true)),
            resyncing = false,
        )
        assertTrue(hides().isEmpty())
        assertEquals(SyncPoint("u:1", false), sink.syncPoint())
    }

    @Test fun resyncAfterARestoreQueuesLocalHides() = test {
        linked("USB/a.mkv", "i1")
        hideLocally("USB/a.mkv")
        sink.startResync(keepLocalHides = true)
        assertEquals(SyncPoint(null, true), sink.syncPoint())
        sink.applyPage(page(), resyncing = true)
        sink.finishResync()
        assertEquals(listOf(PendingWrite(HiddenKind.ITEM, "i1", hidden = true, updatedAt = 0)), pending.all())
        assertTrue(hidden("USB/a.mkv"))
        assertEquals(SyncPoint("u:1", false), sink.syncPoint())
    }

    @Test fun resyncAfterAnOldCursorShowsThemAgain() = test {
        linked("USB/a.mkv", "i1")
        hideLocally("USB/a.mkv")
        hideLocally("USB/local-only.mkv")
        sink.startResync(keepLocalHides = false)
        sink.applyPage(page(), resyncing = true)
        sink.finishResync()
        assertFalse(hidden("USB/a.mkv"))
        // A hide whose target the server does not know stays (it never left this device).
        assertTrue(hidden("USB/local-only.mkv"))
        assertTrue(pending.all().isEmpty())
    }

    @Test fun groupAndMatchHidesAreNeverTouched() = test {
        hideLocally("actor", "GROUP")
        hideLocally("Set", "MATCH")
        sink.startResync(keepLocalHides = false)
        sink.applyPage(page(), resyncing = true)
        sink.finishResync()
        assertTrue(hidden("actor", "GROUP"))
        assertTrue(hidden("Set", "MATCH"))
        assertTrue(pending.all().isEmpty())
    }

    @Test fun cutOffResyncEndsTheSameWay() = test {
        linked("USB/a.mkv", "i1")
        linked("USB/b.mkv", "i2")
        hideLocally("USB/a.mkv")
        hideLocally("USB/b.mkv")
        sink.startResync(keepLocalHides = true)
        sink.applyPage(page(entry("item", "i1", "a.mkv", hidden = true)), resyncing = true)
        // The app stops here; a new sink later resumes the same resync.
        val resumed = RoomUserDataSink(db, { scope }, key)
        assertEquals(SyncPoint("u:1", true), resumed.syncPoint())
        resumed.applyPage(page(cursor = "u:2"), resyncing = true)
        resumed.finishResync()
        assertTrue(hidden("USB/a.mkv"))
        assertTrue(hidden("USB/b.mkv"))
        assertEquals(listOf(PendingWrite(HiddenKind.ITEM, "i2", hidden = true, updatedAt = 0)), pending.all())
    }
}
