package com.deepak.videolibrary.server

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.PlaybackStateEntity
import com.deepak.videolibrary.data.VideoEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Positions saved while attached: the row is also the queue entry (D-124), its time settled by D-125. */
class ProgressWriterTest {
    private val key = "nas/share"
    private val film = "USB/a.mkv"
    private var now = 1_000_000L
    private lateinit var db: LibraryDatabase
    private lateinit var writer: ProgressWriter

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, LibraryDatabase::class.java).build()
        writer = ProgressWriter(db, key) { now }
    }

    @After fun close() = db.close()

    private fun test(block: suspend () -> Unit) = runBlocking { block() }
    private suspend fun row() = db.libraryState().progress(key, film)!!
    private suspend fun had(row: PlaybackStateEntity) = db.libraryState().putProgress(row)

    @Test fun aSaveIsTheRowAndItsQueueEntry() = test {
        had(PlaybackStateEntity(key, film, 10_000, 5_400_000, hidden = true, updatedAt = 1, removedAt = 2, removalUnsent = true))
        writer.save(film, 90_000, 5_400_500)
        assertEquals(
            PlaybackStateEntity(key, film, 90_000, 5_400_500, hidden = false, updatedAt = now, removedAt = 2, saveUnsent = true, removalUnsent = false),
            row(),
        )
    }

    @Test fun aLengthNotKnownKeepsTheOldOne() = test {
        had(PlaybackStateEntity(key, film, 10_000, 5_400_000))
        writer.save(film, 90_000, 0)
        assertEquals(5_400_000L, row().durationMs)
        assertEquals(90_000L, row().positionMs)
    }

    /** Review Focus 5: the other device's clock is 3 s ahead, and this device saves right after it. */
    @Test fun aSaveAfterTheOtherDevicesIsTheLaterOne() = test {
        had(PlaybackStateEntity(key, film, 10_000, 5_400_000, updatedAt = now + 3_000))
        writer.save(film, 90_000, 5_400_000)
        assertEquals(now + 3_001, row().updatedAt)
    }

    @Test fun startingOverSavesTheBeginningAndKeepsTheLength() = test {
        had(PlaybackStateEntity(key, film, 90_000, 5_400_000, updatedAt = 5))
        writer.startOver(film)
        assertEquals(PlaybackStateEntity(key, film, 0, 5_400_000, updatedAt = now, saveUnsent = true), row())
    }

    @Test fun aRemovalLeavesThePlaceAsItWas() = test {
        had(PlaybackStateEntity(key, film, 90_000, 5_400_000, updatedAt = 5, saveUnsent = true))
        writer.remove(film)
        assertEquals(
            PlaybackStateEntity(key, film, 90_000, 5_400_000, hidden = true, updatedAt = 5, removedAt = now, saveUnsent = true, removalUnsent = true),
            row(),
        )
    }

    /** The other device's last save came 2 s ahead of this clock: the removal still counts as the later act. */
    @Test fun aRemovalAfterTheOtherDevicesSaveIsTheLaterOne() = test {
        had(PlaybackStateEntity(key, film, 90_000, 5_400_000, updatedAt = now + 2_000))
        writer.remove(film)
        assertEquals(now + 2_001, row().removedAt)
    }

    @Test fun aFilmTheServerDoesNotKnowYetIsSavedAndMarked() = test {
        db.dao().insertVideo(
            VideoEntity(relativePath = film, name = "a.mkv", parentDir = "USB", size = 1, modified = 1, groupKey = "g", lastSeenSession = 0, addedAt = 1),
        )
        writer.save(film, 90_000, 5_400_000)
        assertTrue(row().saveUnsent)
        assertFalse(row().hidden)
    }
}
