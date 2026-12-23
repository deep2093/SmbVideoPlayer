package com.deepak.videolibrary.data

import android.content.Context
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Phase 6C (D-203, D-204): the Virtual folders and the Custom folders filled by hand, in the library's database. */
class FolderListsTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val drive = "folder-lists-test/share"
    private lateinit var db: LibraryDatabase

    @Before fun open() {
        forgetPreferences()
        db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
    }

    @After fun close() {
        db.close()
        forgetPreferences()
    }

    private fun prefs(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private fun forgetPreferences() {
        for (name in listOf("virtual_sets", "own_folders")) prefs(name).edit().remove(drive).commit()
        prefs("own_folder_grouping").edit().remove("c1").commit()
    }

    private fun saveOld(virtual: List<VirtualSet> = emptyList(), custom: List<OwnFolder> = emptyList()) {
        prefs("virtual_sets").edit().putString(drive, JSONArray(virtual.map { it.toJson() }).toString()).commit()
        prefs("own_folders").edit().putString(drive, JSONArray(custom.map { it.toJson() }).toString()).commit()
        prefs("own_folder_grouping").edit().apply { custom.filterNot { it.grouped }.forEach { putBoolean(it.id, false) } }.commit()
    }

    private fun lists(old: OldFolderLists = OldFolderLists(context, drive)) = FolderLists(db, old)

    private val virtual = listOf(
        VirtualSet("v1", "Sample", listOf("B", "A", ""), linkedMapOf("z" to "Zed", "a" to "Ay"), linkedSetOf("q", "c"), listOf("X/2.mp4", "X/1.mp4")),
        VirtualSet("v2", "Inside", listOf("C"), parentId = "v1"),
    )
    private val custom = listOf(
        OwnFolder("c1", "Sample", listOf("D"), listOf("Y/9.mp4", "Y/3.mp4"), grouped = false),
        OwnFolder("c2", "Inside", parentId = "c1"),
    )

    @Test fun theListsMoveOnce() = runBlocking {
        saveOld(virtual, custom)
        val lists = lists()
        assertEquals(virtual, lists.virtualNow())
        assertEquals(custom, lists.customNow())
        // The names of the prepared covers hash the members: their order stays, too.
        assertEquals(listOf("z", "a"), lists.virtualNow()[0].renames.keys.toList())
    }

    @Test fun aSecondStartMovesNothing() = runBlocking {
        saveOld(virtual, custom)
        lists().virtualNow()
        saveOld(virtual + VirtualSet("v3", "Later"))
        assertEquals(virtual, lists().virtualNow())
        assertEquals(custom, lists().customNow())
    }

    @Test fun aMoveThatBreaksOffStartsAgain() = runBlocking {
        saveOld(virtual, custom)
        var fails = true
        val lists = lists(object : OldFolderLists(context, drive) {
            override fun custom(): List<OwnFolder>? = if (fails) error("broken off") else super.custom()
        })
        assertThrows(IllegalStateException::class.java) { runBlocking { lists.virtualNow() } }
        db.query("SELECT (SELECT COUNT(*) FROM user_folders)+(SELECT COUNT(*) FROM user_folder_entries)+(SELECT COUNT(*) FROM shared_state)", null).use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
        fails = false
        assertEquals(virtual, lists.virtualNow())
        assertEquals(custom, lists.customNow())
    }

    @Test fun anUnreadableListIsLeftAlone() = runBlocking {
        saveOld(virtual, custom)
        prefs("virtual_sets").edit().putString(drive, "[{broken").commit()
        assertEquals(emptyList<VirtualSet>(), lists().virtualNow())
        assertEquals(custom, lists().customNow())
        assertEquals("[{broken", prefs("virtual_sets").getString(drive, null))
    }

    @Test fun aFolderWithoutItsParentComesToTheTop() = runBlocking {
        saveOld(listOf(VirtualSet("v1", "Sample", parentId = "gone"), VirtualSet("v1", "The same id twice")))
        assertEquals(listOf(VirtualSet("v1", "Sample")), lists().virtualNow())
    }

    @Test fun thePreferencesStayAsTheyWere() = runBlocking {
        saveOld(virtual, custom)
        val names = listOf("virtual_sets", "own_folders", "own_folder_grouping")
        val before = names.map { prefs(it).all }
        lists().virtualNow()
        assertEquals(before, names.map { prefs(it).all })
    }

    @Test fun nothingIsShownBeforeTheMove() = runBlocking {
        saveOld(virtual, custom)
        assertEquals(virtual, lists().virtual.first())
        assertEquals(custom, lists().custom.first())
    }

    @Test fun aFolderOfManyFilms() = runBlocking {
        val films = (3_000 downTo 1).map { "Many/film $it.mp4" }
        saveOld(listOf(VirtualSet("v1", "Sample", files = films)))
        assertEquals(films, lists().virtualNow().single().files)
    }
}
