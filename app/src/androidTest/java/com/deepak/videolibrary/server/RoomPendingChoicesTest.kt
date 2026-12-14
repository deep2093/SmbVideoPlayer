package com.deepak.videolibrary.server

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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** The queue of hand choices in the library database (Phase 3B, D-106): shown until the feed confirms them. */
class RoomPendingChoicesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: LibraryDatabase
    private lateinit var dir: File
    private lateinit var pending: RoomPendingChoices
    private lateinit var sink: RoomArtworkSink

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        dir = File(context.cacheDir, "pending-choices-test").apply { deleteRecursively(); mkdirs() }
        pending = RoomPendingChoices(db, dir)
        sink = RoomArtworkSink(db, {}, {})
    }

    @After fun close() {
        db.close()
        dir.deleteRecursively()
    }

    private fun test(block: suspend () -> Unit) = runBlocking { block() }

    private fun file(name: String) = File(dir, name).apply { writeText("x") }

    private fun frame(at: Long, name: String = "f$at.jpg") =
        PendingChoice("item", "itm_1", PendingChoice.FRAME, at, frame = file(name).toPath())

    private fun cover(at: Long, mode: String = "none", id: String = "itm_1") =
        PendingChoice("item", id, PendingChoice.COVER, at, cover = CoverChoice(mode, at))

    /** The feed brings item itm_1 with its chosen frame made at [choiceAt], picture version [version]. */
    private suspend fun feedFrame(choiceAt: Long, version: Long = 7) {
        val picture = ArtworkPicture(version, source = "frame", locked = true, choiceUpdatedAt = choiceAt)
        sink.applyPage(ArtworkChanges(listOf(ArtworkEntry("item", "itm_1", frame = picture, changeSeq = version)), "c$version", false, ReviewCounts()), false)
    }

    @Test fun oneRowPerOwnerAndSlotNewestReplaces() = test {
        val old = cover(1, "none")
        pending.put(old)
        val frameChoice = frame(2)
        pending.put(frameChoice)
        val newer = cover(3, "collage")
        pending.put(newer)
        assertEquals(listOf(frameChoice, newer), pending.all())
        assertEquals(2, pending.count())
    }

    @Test fun replacedChoiceLosesItsFile() = test {
        val first = frame(1, "a.jpg")
        pending.put(first)
        pending.put(frame(2, "b.jpg"))
        assertFalse(File(dir, "a.jpg").exists())
        assertTrue(File(dir, "b.jpg").exists())
    }

    @Test fun allIsOldestFirstAndSkipsSentRows() = test {
        val one = cover(1, id = "itm_1")
        val two = cover(2, id = "itm_2")
        pending.put(one)
        pending.put(two)
        pending.removeIfSame(one)
        assertEquals(listOf(two), pending.all())
        assertEquals(1, pending.count())
    }

    @Test fun removeIfSameKeepsANewerChoice() = test {
        val sent = cover(1)
        pending.put(sent)
        val newer = cover(2, "collage")
        pending.put(newer)
        pending.removeIfSame(sent)
        assertEquals(listOf(newer), pending.all())
    }

    @Test fun removeIfSameMarksSentAndKeepsTheFiles() = test {
        val choice = frame(5, "kept.jpg")
        pending.put(choice)
        pending.removeIfSame(choice)
        assertTrue(pending.all().isEmpty())
        assertEquals(0, pending.count())
        assertTrue(File(dir, "kept.jpg").exists())
        val row = db.serverArtDao().pendingChoice("item", "itm_1", PendingChoice.FRAME)!!
        assertTrue(row.sent)
    }

    @Test fun dropConfirmedWaitsForTheFeedAndTheDownload() = test {
        val choice = frame(10, "chosen.jpg")
        pending.put(choice)
        pending.removeIfSame(choice)
        feedFrame(choiceAt = 5, version = 6) // the feed has not caught up yet
        assertEquals(0, pending.dropConfirmed())
        feedFrame(choiceAt = 10, version = 7) // confirmed, but the picture is not on the device
        assertEquals(0, pending.dropConfirmed())
        db.serverArtDao().putFile(ServerArtFileEntity("item", "itm_1", "frame", false, 7, "itm_1.frame.jpg"))
        assertEquals(1, pending.dropConfirmed())
        assertFalse(File(dir, "chosen.jpg").exists())
        assertEquals(null, db.serverArtDao().pendingChoice("item", "itm_1", PendingChoice.FRAME))
    }

    @Test fun dropConfirmedGivesWayToANewerServerChoice() = test {
        val choice = frame(10, "mine.jpg")
        pending.put(choice)
        pending.removeIfSame(choice)
        feedFrame(choiceAt = 20, version = 8) // another device chose later: the server kept that one
        assertEquals(1, pending.dropConfirmed())
        assertFalse(File(dir, "mine.jpg").exists())
    }

    @Test fun dropConfirmedLeavesWaitingChoices() = test {
        pending.put(frame(10))
        feedFrame(choiceAt = 20, version = 8)
        assertEquals(0, pending.dropConfirmed())
        assertEquals(1, pending.count())
    }

    @Test fun dropConfirmedDropsAChoiceWhoseOwnerIsGone() = test {
        val choice = cover(10, id = "itm_9")
        pending.put(choice)
        pending.removeIfSame(choice)
        assertEquals(1, pending.dropConfirmed())
    }
}
