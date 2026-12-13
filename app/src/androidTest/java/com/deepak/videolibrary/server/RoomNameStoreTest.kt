package com.deepak.videolibrary.server

import android.content.Context
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.LibraryDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Where the names report keeps its ids, its last hash and time, and the waiting renames (Phase 3B, D-109). */
class RoomNameStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("room-name-store-test", Context.MODE_PRIVATE)
    private lateinit var db: LibraryDatabase
    private lateinit var store: RoomNameStore

    @Before fun open() {
        prefs.edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        store = RoomNameStore(db, AttachmentStore(prefs))
    }

    @After fun close() {
        db.close()
        prefs.edit().clear().commit()
    }

    @Test fun idsReplaceTheOldOnes() = runBlocking {
        store.replaceIds(mapOf("own:1" to ("nam_a" to "custom"), "vset:s:B" to ("nam_b" to "virtual")))
        assertEquals("nam_a", store.nameIdOf("own:1"))
        store.replaceIds(mapOf("vset:s:B" to ("nam_c" to "virtual")))
        assertNull(store.nameIdOf("own:1"))
        assertEquals("nam_c", store.nameIdOf("vset:s:B"))
        assertEquals("virtual", db.serverArtDao().allNames().single().section)
    }

    @Test fun reportAndMovesAreKeptInThePreferences() {
        assertNull(store.reportedHash())
        assertEquals(0L, store.reportedAt())
        assertTrue(store.moves().isEmpty())
        store.saveReported("abc", 42)
        val moves = listOf(WaitingMove("own:1", "Sample, \"quoted\"", 5), WaitingMove("virtual:G", "H", 6))
        store.saveMoves(moves)
        val again = RoomNameStore(db, AttachmentStore(prefs))
        assertEquals("abc", again.reportedHash())
        assertEquals(42L, again.reportedAt())
        assertEquals(moves, again.moves())
        AttachmentStore(prefs).clear()
        assertTrue(again.moves().isEmpty())
    }
}
