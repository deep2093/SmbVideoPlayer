package com.deepak.videolibrary.server

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.LibraryQueries
import com.deepak.videolibrary.data.PlaybackStateEntity
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.scan.GroupingRule
import com.skywing.api.ProgressChanges
import com.skywing.api.ProgressEntry
import com.skywing.client.skywing.LocalProgress
import com.skywing.client.skywing.PathMapping
import com.skywing.client.skywing.PendingProgress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The kit's sink and queue over the app's one table of positions (D-124, D-129). */
class RoomProgressTest {
    private val key = "nas/share"
    private val one = "USB/Films/one.mkv"
    private val two = "USB/Films/two.mkv"
    private val noId = "USB/Films/new.mkv"
    private var now = 1_000L
    private var scope = ServerScope(PathMapping("USB", ""), listOf("USB/Films"), GroupingRule.COMMA_OR_HYPHEN)
    private lateinit var db: LibraryDatabase
    private lateinit var rows: RoomProgress
    private lateinit var writer: ProgressWriter

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, LibraryDatabase::class.java).build()
        rows = RoomProgress(db, { scope }, key)
        writer = ProgressWriter(db, key) { now }
    }

    @After fun close() = db.close()

    private fun test(block: suspend () -> Unit) = runBlocking {
        video(one, "i1")
        video(two, "i2")
        video(noId, null)
        block()
    }

    private suspend fun video(path: String, serverId: String?) = db.dao().insertVideo(
        VideoEntity(
            relativePath = path, name = path.substringAfterLast('/'), parentDir = path.substringBeforeLast('/', ""), size = 700,
            modified = 1, groupKey = "g", lastSeenSession = 0, addedAt = 1, serverId = serverId,
        ),
    )

    private suspend fun row(path: String) = db.libraryState().progress(key, path)
    private suspend fun had(row: PlaybackStateEntity) = db.libraryState().putProgress(row)
    private suspend fun savedCursor() = db.serverDao().syncState(FEED_PROGRESS)?.cursor
    private suspend fun continuing() = db.libraryState().continuing(LibraryQueries.continuing(key)).first().map { it.relativePath }

    private fun entry(id: String, sharePath: String, position: Long, at: Long, removed: Boolean = false, length: Long = 5_400_000) =
        ProgressEntry(itemId = id, sharePath = sharePath, positionMs = position, durationMs = length, updatedAt = at, removed = removed, changeSeq = 1)

    private suspend fun page(vararg entries: ProgressEntry, cursor: String = "e:1") {
        rows.cursor()
        rows.applyPage(ProgressChanges(entries.toList(), cursor, hasMore = false))
    }

    // The queue.

    @Test fun aSaveWaitsAsOneWrite() = test {
        writer.save(one, 90_000, 5_400_000)
        assertEquals(listOf(PendingProgress.Position("i1", 90_000, 5_400_000, 1_000)), rows.all())
        assertEquals(1, rows.waiting())
    }

    @Test fun aSaveAndARemovalWaitOldestFirst() = test {
        writer.save(two, 60_000, 5_400_000)
        now = 2_000
        writer.save(one, 90_000, 5_400_000)
        now = 3_000
        writer.remove(two)
        assertEquals(
            listOf(
                PendingProgress.Position("i2", 60_000, 5_400_000, 1_000),
                PendingProgress.Position("i1", 90_000, 5_400_000, 2_000),
                PendingProgress.Removal("i2", 3_000),
            ),
            rows.all(),
        )
        assertEquals(3, rows.waiting())
        assertEquals("made before 2,000", 1, rows.waiting(before = 2_000))
    }

    /** Rule 5: it waits by itself until the library feed gives the film its id. */
    @Test fun aFilmWithoutAnIdWaitsForIt() = test {
        writer.save(noId, 90_000, 5_400_000)
        assertEquals(emptyList<PendingProgress>(), rows.all())
        assertEquals(0, rows.waiting())
        val video = db.dao().findVideo(noId)!!
        db.dao().updateVideo(video.copy(serverId = "i3"))
        assertEquals(listOf(PendingProgress.Position("i3", 90_000, 5_400_000, 1_000)), rows.all())
        assertEquals(1, rows.waiting())
    }

    @Test fun onlyTheSameWriteIsTakenOut() = test {
        writer.save(one, 90_000, 5_400_000)
        val sent = rows.all().single()
        now = 2_000
        writer.save(one, 95_000, 5_400_000)
        rows.removeIfSame(sent)
        assertTrue("a newer save stays", row(one)!!.saveUnsent)
        rows.removeIfSame(rows.all().single())
        assertFalse(row(one)!!.saveUnsent)
        writer.remove(one)
        rows.removeIfSame(PendingProgress.Removal("i1", 1))
        assertTrue(row(one)!!.removalUnsent)
        rows.removeIfSame(PendingProgress.Removal("i1", 2_001))
        assertFalse(row(one)!!.removalUnsent)
    }

    @Test fun nothingPutsWritesInButTheWriter() = test {
        try {
            rows.put(PendingProgress.Removal("i1", 1))
            fail("put has no use in the app")
        } catch (e: UnsupportedOperationException) {
            // Expected.
        }
    }

    /** Rule 8: the queue is in the row, so it goes with the film. */
    @Test fun aDeletedFilmTakesItsQueueAlong() = test {
        writer.save(one, 90_000, 5_400_000)
        writer.remove(one)
        db.libraryState().deleteProgress(key, one)
        assertEquals(emptyList<PendingProgress>(), rows.all())
    }

    // The server's answer.

    @Test fun theAnswerTakesTheMarkAndGivesTheServersTime() = test {
        writer.save(one, 90_000, 5_400_000)
        rows.applyEntry(entry("i1", "Films/one.mkv", 90_000, at = 14_000), rows.all().single())
        assertEquals(PlaybackStateEntity(key, one, 90_000, 5_400_000, updatedAt = 14_000), row(one))
        assertEquals(0, rows.waiting())
    }

    @Test fun aSaveMadeMeanwhileStaysAndWaits() = test {
        writer.save(one, 90_000, 5_400_000)
        val sent = rows.all().single()
        now = 2_000
        writer.save(one, 95_000, 5_400_000)
        rows.applyEntry(entry("i1", "Films/one.mkv", 90_000, at = 1_000), sent)
        assertEquals(95_000L, row(one)!!.positionMs)
        assertEquals(1, rows.waiting())
    }

    @Test fun aRemovalThatStillWaitsKeepsTheFilmOut() = test {
        writer.save(one, 90_000, 5_400_000)
        now = 2_000
        writer.remove(one)
        rows.applyEntry(entry("i1", "Films/one.mkv", 90_000, at = 1_000), rows.all().first())
        assertTrue(row(one)!!.hidden)
        assertEquals(listOf(PendingProgress.Removal("i1", 2_000)), rows.all())
    }

    @Test fun anAnswerWithoutAPathLeavesTheRowWhereItIs() = test {
        writer.save(one, 90_000, 5_400_000)
        rows.applyEntry(entry("i1", "", 90_000, at = 1_000), rows.all().single())
        assertEquals(90_000L, row(one)!!.positionMs)
        assertEquals(0, rows.waiting())
        assertEquals(listOf(one), db.libraryState().savedProgress(key).map { it.path })
    }

    /** A film removed before its place ever went up: the server knows the removal only, and says 0 at time 0. */
    @Test fun anAnswerThatKnowsNoPlaceLeavesThePlace() = test {
        had(PlaybackStateEntity(key, one, 2_700_000, 5_400_000, updatedAt = 500))
        writer.remove(one)
        rows.applyEntry(entry("i1", "Films/one.mkv", 0, at = 0, removed = true, length = 0), rows.all().single())
        assertEquals(PlaybackStateEntity(key, one, 2_700_000, 5_400_000, hidden = true, updatedAt = 500, removedAt = 1_000), row(one))
        assertEquals(listOf(LocalProgress(one, 700, 2_700_000, 5_400_000, removed = true, updatedAt = 500)), rows.local())
    }

    // The server's pages.

    @Test fun anEntryIsWrittenWhateverItsTime() = test {
        had(PlaybackStateEntity(key, one, 90_000, 5_400_000, updatedAt = 9_000))
        page(entry("i1", "Films/one.mkv", 60_000, at = 8_000))
        assertEquals(PlaybackStateEntity(key, one, 60_000, 5_400_000, updatedAt = 8_000), row(one))
        assertEquals("e:1", rows.cursor())
    }

    @Test fun aFilmWithAWriteThatWaitsIsLeftAlone() = test {
        writer.save(one, 90_000, 5_400_000)
        page(entry("i1", "Films/one.mkv", 60_000, at = 8_000))
        assertEquals(90_000L, row(one)!!.positionMs)
        assertEquals(1, rows.waiting())
    }

    @Test fun anEntryForAFilmNotHereYetWaitsAtItsPath() = test {
        page(entry("i9", "Films/later.mkv", 60_000, at = 8_000))
        assertEquals(60_000L, row("USB/Films/later.mkv")!!.positionMs)
    }

    @Test fun anEntryOutsideTheLibraryIsSkipped() = test {
        page(entry("i9", "Music/clip.mkv", 60_000, at = 8_000), cursor = "e:4")
        assertEquals(emptyList<PlaybackStateEntity>(), db.libraryState().savedProgress(key))
        assertEquals("e:4", savedCursor())
    }

    @Test fun aRemovalElsewhereTakesTheFilmOutHereAndWatchingBringsItBack() = test {
        had(PlaybackStateEntity(key, one, 90_000, 5_400_000, updatedAt = 1))
        assertEquals(listOf(one), continuing())
        page(entry("i1", "Films/one.mkv", 90_000, at = 1, removed = true))
        assertEquals(emptyList<String>(), continuing())
        page(entry("i1", "Films/one.mkv", 120_000, at = 9_000), cursor = "e:2")
        assertEquals(listOf(one), continuing())
    }

    // The cursor.

    /** D-129: a sync on its way can't undo a restore, a film's new id or "Stop using". */
    @Test fun aCursorForgottenDuringASyncStaysForgotten() = test {
        page(entry("i1", "Films/one.mkv", 60_000, at = 8_000))
        assertEquals("e:1", rows.cursor())
        db.serverDao().forgetProgressCursor()
        rows.applyPage(ProgressChanges(listOf(entry("i2", "Films/two.mkv", 70_000, at = 8_000)), "e:2", hasMore = false))
        assertEquals(70_000L, row(two)!!.positionMs)
        assertNull(savedCursor())
        assertNull(rows.cursor())
    }

    /** The kit forgets the cursor itself after a restore on the server, and then goes on with the same sync. */
    @Test fun aResyncSavesItsCursor() = test {
        page(entry("i1", "Films/one.mkv", 60_000, at = 8_000))
        rows.cursor()
        rows.forgetCursor()
        assertNull(savedCursor())
        rows.applyPage(ProgressChanges(emptyList(), "f:1", hasMore = false))
        assertEquals("f:1", rows.cursor())
    }

    /** Rule 10. */
    @Test fun otherFoldersForgetTheCursorOnceAndKeepThePositions() = test {
        page(entry("i1", "Films/one.mkv", 60_000, at = 8_000))
        scope = ServerScope(PathMapping("USB", ""), listOf("USB/Films", "USB/Series"), GroupingRule.COMMA_OR_HYPHEN)
        assertNull(rows.cursor())
        assertEquals(60_000L, row(one)!!.positionMs)
        rows.applyPage(ProgressChanges(emptyList(), "e:2", hasMore = false))
        assertEquals("e:2", rows.cursor())
    }

    /** Rule 6. */
    @Test fun onlyPositionsOfFilmsInTheLibraryAreOffered() = test {
        had(PlaybackStateEntity(key, one, 90_000, 5_400_000, updatedAt = 1))
        had(PlaybackStateEntity(key, two))
        had(PlaybackStateEntity(key, noId, 30_000, 60_000, hidden = true))
        had(PlaybackStateEntity(key, "USB/Films/gone.mkv", 90_000, 5_400_000, updatedAt = 1))
        assertEquals(
            setOf(
                LocalProgress(one, 700, 90_000, 5_400_000, removed = false, updatedAt = 1),
                LocalProgress(noId, 700, 30_000, 60_000, removed = true, updatedAt = 0),
            ),
            rows.local().toSet(),
        )
    }
}
