package com.deepak.videolibrary.server

import android.database.SQLException
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.LibraryDatabase
import com.skywing.api.ArtworkChanges
import com.skywing.api.ArtworkEntry
import com.skywing.api.ArtworkPicture
import com.skywing.api.CoverChoice
import com.skywing.api.ReviewCounts
import com.skywing.client.skywing.PendingChoice
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File

/** The artwork feed in the library database (Phase 3B, D-106): stored as the server sent it, one page a transaction. */
class RoomArtworkSinkTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: LibraryDatabase
    private lateinit var sink: RoomArtworkSink
    private val counts = mutableListOf<ReviewCounts>()
    private var changed = 0

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        sink = RoomArtworkSink(db, { counts += it }, { changed++ })
    }

    @After fun close() = db.close()

    private fun test(block: suspend () -> Unit) = runBlocking { block() }

    private fun entry(id: String, seq: Long, thumb: Long? = null, kind: String = "item", removed: Boolean = false) =
        ArtworkEntry(kind, id, thumb = thumb?.let { ArtworkPicture(it, source = "auto") }, removed = removed, changeSeq = seq)

    private fun page(vararg entries: ArtworkEntry, cursor: String = "c1", review: ReviewCounts = ReviewCounts()) =
        ArtworkChanges(entries.toList(), cursor, hasMore = false, reviewCounts = review)

    private val dao get() = db.serverArtDao()

    @Test fun pageStoresEntriesAndTheCursorTogether() = test {
        val first = entry("itm_1", 5, thumb = 3)
        sink.applyPage(page(first, cursor = "c9"), resyncing = false)
        assertEquals(first, dao.ownerEntry("item", "itm_1"))
        assertEquals("c9", sink.syncPoint().cursor)
        val newer = entry("itm_1", 8, thumb = 7)
        sink.applyPage(page(newer, cursor = "c10"), resyncing = false)
        assertEquals(newer, dao.ownerEntry("item", "itm_1"))
        assertEquals("c10", sink.syncPoint().cursor)
    }

    @Test fun aThrowingPageChangesNothing() = test {
        sink.applyPage(page(entry("itm_1", 1), cursor = "c1"), resyncing = false)
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER no_bad BEFORE INSERT ON server_art_owners WHEN NEW.ownerId = 'itm_bad' BEGIN SELECT RAISE(ABORT, 'no'); END",
        )
        val before = changed
        try {
            sink.applyPage(page(entry("itm_2", 2), entry("itm_bad", 3), cursor = "c2"), resyncing = false)
            fail("a page that breaks a constraint throws")
        } catch (expected: SQLException) {
        }
        assertNull(dao.ownerEntry("item", "itm_2"))
        assertEquals("c1", sink.syncPoint().cursor)
        assertEquals(before, changed)
    }

    @Test fun removedEntryDropsTheOwnerAndItsFileRows() = test {
        sink.applyPage(page(entry("itm_1", 1, thumb = 1)), resyncing = false)
        dao.putFile(ServerArtFileEntity("item", "itm_1", "thumb", false, 1, "itm_1.jpg"))
        sink.applyPage(page(entry("itm_1", 2, removed = true), cursor = "c2"), resyncing = false)
        assertNull(dao.ownerEntry("item", "itm_1"))
        assertTrue(dao.filesOf("item", "itm_1").isEmpty())
    }

    @Test fun pageIsStoredAsTheServerSentIt() = test {
        val dir = File(context.cacheDir, "sink-pending").apply { deleteRecursively(); mkdirs() }
        RoomPendingChoices(db, dir).put(PendingChoice("item", "itm_1", "cover", 50, cover = CoverChoice("none", 50)))
        val sent = entry("itm_1", 4, thumb = 2)
        sink.applyPage(page(sent), resyncing = false)
        assertEquals(sent, dao.ownerEntry("item", "itm_1"))
    }

    @Test fun resyncDropsOwnersNotSeen() = test {
        sink.applyPage(page(entry("itm_1", 1), entry("itm_2", 2)), resyncing = true)
        sink.finishResync()
        sink.startResync()
        assertTrue(sink.syncPoint().resyncing)
        assertNull(sink.syncPoint().cursor)
        sink.applyPage(page(entry("itm_2", 3), cursor = "c5"), resyncing = true)
        assertNotNull(dao.ownerEntry("item", "itm_1")) // nothing is dropped before the resync ends
        sink.finishResync()
        assertNull(dao.ownerEntry("item", "itm_1"))
        assertNotNull(dao.ownerEntry("item", "itm_2"))
        assertEquals(false, sink.syncPoint().resyncing)
        assertEquals("c5", sink.syncPoint().cursor)
    }

    @Test fun reviewCountsAreHandedOnAfterTheCommit() = test {
        sink.applyPage(page(entry("itm_1", 1), review = ReviewCounts(scenes = 2, portraits = 1)), resyncing = false)
        assertEquals(listOf(ReviewCounts(scenes = 2, portraits = 1)), counts)
        assertEquals(1, changed)
    }
}
