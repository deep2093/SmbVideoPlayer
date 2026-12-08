package com.deepak.videolibrary.server

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.LibraryDatabase
import com.skywing.client.skywing.HiddenKind
import com.skywing.client.skywing.PendingWrite
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The kit's pending writes in the library database (D-082). */
class RoomPendingWritesTest {
    private lateinit var db: LibraryDatabase
    private lateinit var pending: RoomPendingWrites

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, LibraryDatabase::class.java).build()
        pending = RoomPendingWrites(db)
    }

    @After fun close() = db.close()

    private fun test(block: suspend () -> Unit) = runBlocking { block() }

    private fun write(id: String, hidden: Boolean, at: Long, kind: HiddenKind = HiddenKind.ITEM) = PendingWrite(kind, id, hidden, at)

    @Test fun oneRowPerTarget() = test {
        pending.put(write("i1", true, 1))
        pending.put(write("i1", false, 2))
        assertEquals(listOf(write("i1", false, 2)), pending.all())
        assertEquals(1, pending.count())
    }

    @Test fun oldestFirst() = test {
        pending.put(write("i1", true, 1))
        pending.put(write("i2", true, 2))
        pending.put(write("f1", true, 3, HiddenKind.FOLDER))
        assertEquals(listOf("i1", "i2", "f1"), pending.all().map { it.targetId })
    }

    @Test fun replacingWriteGoesLast() = test {
        pending.put(write("i1", true, 1))
        pending.put(write("i2", true, 2))
        pending.put(write("i1", false, 3))
        assertEquals(listOf(write("i2", true, 2), write("i1", false, 3)), pending.all())
    }

    @Test fun removeIfSameLeavesANewerTap() = test {
        val sent = write("i1", true, 1)
        pending.put(sent)
        pending.put(write("i1", false, 2))
        pending.removeIfSame(sent)
        assertEquals(listOf(write("i1", false, 2)), pending.all())
        pending.removeIfSame(write("i1", false, 2))
        assertTrue(pending.all().isEmpty())
    }
}
