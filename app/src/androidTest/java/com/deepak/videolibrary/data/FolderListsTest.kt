package com.deepak.videolibrary.data

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before fun open() {
        forgetPreferences()
        db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
    }

    @After fun close() {
        scope.cancel()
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

    private fun lists(old: OldFolderLists = OldFolderLists(context, drive)) = FolderLists(db, drive, old, scope)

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

    // ---- Another library of the same share: another start folder, or another user ----

    private val names = listOf("folders-test-a.db", "folders-test-b.db", "folders-test-c.db")
    private fun library(name: String) = Room.databaseBuilder(context, LibraryDatabase::class.java, name).build()
    private fun earlier(name: String) = EarlierLibrary(context, drive, name) { context.getDatabasePath(it) }

    /** The preferences stay as they were on the day of the update, so the new library doesn't start from them. */
    @Test fun aNewLibraryGoesOnWithTheFoldersOfTheLastOne() = runBlocking {
        names.forEach { context.deleteDatabase(it) }
        saveOld(virtual, custom)
        val (a, b, c) = names.map(::library)
        try {
            val first = FolderLists(a, drive, OldFolderLists(context, drive), scope, earlier = earlier(names[0]))
            assertEquals("the first one starts from the preferences", virtual, first.virtualNow())
            first.changeVirtual { sets -> sets.filter { it.id == "v1" }.map { it.copy(name = "Renamed") } + VirtualSet("v3", "Made since", parentId = "v1") }
            first.changeCustom { emptyList() }
            val second = FolderLists(b, drive, OldFolderLists(context, drive), scope, earlier = earlier(names[1]))
            assertEquals(first.virtualNow(), second.virtualNow())
            assertEquals("a deleted one is not back", emptyList<OwnFolder>(), second.customNow())
            assertEquals("the same folders for the server, too", first.shared(), second.shared())

            // A third one's first look breaks off with the scan it was part of: the next one still knows whose folders to take.
            val seconds = second.virtualNow()
            val third = FolderLists(c, drive, OldFolderLists(context, drive), scope, earlier = earlier(names[2]))
            assertTrue(runCatching { c.withTransaction { third.virtualNow(); error("broken off") } }.isFailure)
            assertEquals(seconds, third.virtualNow())
            c.clearAllTables()

            // From then on each has its own; a third one goes on with the one that was open last.
            second.changeVirtual { emptyList() }
            assertEquals(2, first.virtualNow().size)
            assertEquals(first.virtualNow(), FolderLists(c, drive, OldFolderLists(context, drive), scope, earlier = earlier(names[2])).virtualNow())
        } finally {
            listOf(a, b, c).forEach { it.close() }
            names.forEach { context.deleteDatabase(it) }
            prefs("folders_last_open").edit().remove(drive).commit()
        }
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

    // ---- One place changes them (D-204) ----

    private fun moved(virtual: List<VirtualSet> = this.virtual, custom: List<OwnFolder> = this.custom): FolderLists {
        saveOld(virtual, custom)
        return lists().also { runBlocking { it.virtualNow() } }
    }

    private fun rows(sql: String): List<String> = db.query(sql, null).use { c -> buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) } }

    @Test fun aChangeWritesOnlyWhatDiffers() = runBlocking {
        val lists = moved()
        val before = rows("SELECT * FROM user_folder_entries ORDER BY place")
        lists.changeVirtual { sets ->
            sets.map { if (it.id == "v1") it.copy(name = "Renamed", folders = it.folders - "A" + "New", renames = it.renames + ("a" to "Bee"), hidden = it.hidden + "x") else it }
        }
        val expected = virtual[0].copy(name = "Renamed", folders = listOf("B", "", "New"), renames = mapOf("z" to "Zed", "a" to "Bee"), hidden = setOf("q", "c", "x"))
        assertEquals(listOf(expected, virtual[1]), lists.virtualNow())
        assertEquals("the Custom folders are not touched", custom, lists.customNow())
        val after = rows("SELECT * FROM user_folder_entries ORDER BY place")
        assertEquals("one went and one got another title, the others are the same rows", before.size - 2, after.count { it in before })
    }

    /** The order counts, too: after a change in the middle it is as the change left it. */
    @Test fun aChangeKeepsTheOrderItGives() = runBlocking {
        val lists = moved()
        lists.changeCustom { list -> list.map { it.copy(files = it.files.reversed(), folders = listOf("0") + it.folders) } }
        assertEquals(custom.map { it.copy(files = it.files.reversed(), folders = listOf("0") + it.folders) }, lists.customNow())
    }

    @Test fun aNewFolderGoesIntoAnother() = runBlocking {
        val lists = moved()
        lists.changeVirtual { it + VirtualSet("v3", "New", files = listOf("n.mp4"), parentId = "v2") }
        assertEquals(virtual + VirtualSet("v3", "New", files = listOf("n.mp4"), parentId = "v2"), lists.virtualNow())
    }

    @Test fun deletingAFolderTakesWhatIsInIt() = runBlocking {
        val deep = VirtualSet("v3", "Deeper", listOf("D"), parentId = "v2")
        val other = VirtualSet("v4", "Other", listOf("E"))
        val lists = moved(virtual + deep + other)
        lists.changeVirtual { sets -> sets.filterNot { it.id == "v1" } }
        assertEquals(listOf(other), lists.virtualNow())
        assertEquals(custom, lists.customNow())
        assertEquals("they are gone, not only out of sight", listOf("v4", "c1", "c2"), rows("SELECT id FROM user_folders ORDER BY kind DESC, place"))
        assertEquals("nothing is left of them", listOf("0"), rows("SELECT COUNT(*) FROM user_folder_entries WHERE folder NOT IN (SELECT place FROM user_folders)"))
    }

    @Test fun changesRunInTheOrderTheyWereAskedFor() = runBlocking {
        val lists = moved(listOf(VirtualSet("v1", "Sample")), emptyList())
        val all = (1..50).flatMap { n ->
            listOf(
                lists.later { lists.changeVirtual { sets -> sets.map { it.copy(name = "$n a", files = it.files + "$n.mp4") } } },
                lists.later { lists.changeVirtual { sets -> sets.map { it.copy(name = it.name.replace("a", "b")) } } },
            )
        }
        all.forEach { it.await() }
        assertEquals(listOf(VirtualSet("v1", "50 b", files = (1..50).map { "$it.mp4" })), lists.virtualNow())
    }

    @Test fun aChangeOutlivesTheScreen() = runBlocking {
        val lists = moved()
        val go = CompletableDeferred<Unit>()
        val screen = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val asked = CompletableDeferred<Unit>()
        screen.launch {
            val change = lists.later { go.await(); lists.changeVirtual { sets -> sets.map { it.copy(name = "Late") } } }
            asked.complete(Unit)
            change.await()
        }
        asked.await()
        screen.cancel()
        go.complete(Unit)
        lists.later { }.await()
        assertEquals(listOf("Late", "Late"), lists.virtualNow().map { it.name })
    }

    @Test fun aChangeThatFailsChangesNothing() = runBlocking {
        val lists = moved()
        val failing = lists.later {
            lists.change {
                lists.changeVirtual { emptyList() }
                db.dao().createFolder(CustomFolderEntity("Sample"))
                error("broken off")
            }
        }
        assertThrows(IllegalStateException::class.java) { runBlocking { failing.await() } }
        assertEquals(virtual, lists.virtualNow())
        assertEquals(listOf("0"), rows("SELECT COUNT(*) FROM custom_folders"))
        // The next one runs.
        lists.later { lists.changeVirtual { it.take(1) } }.await()
        assertEquals(virtual.take(1), lists.virtualNow())
    }

    @Test fun aMovedDriveFolderIsFollowedInOneStep() = runBlocking {
        val lists = moved(
            listOf(VirtualSet("v1", "Sample", listOf("X", "A", "A/In"), files = listOf("A/1.mp4", "B/2.mp4"))),
            listOf(OwnFolder("c1", "Sample", listOf("A/In", "C/A/In"), listOf("AB/3.mp4"))),
        )
        db.libraryState().createMatch(MatchFolderEntity(connectionKey = drive, name = "A", term = "", sourcePath = "A"))
        lists.change {
            lists.moved("A", "C/A")
            db.libraryState().moveSourceFolders(drive, "A", "C/A")
        }
        assertEquals(listOf(VirtualSet("v1", "Sample", listOf("X", "C/A", "C/A/In"), files = listOf("C/A/1.mp4", "B/2.mp4"))), lists.virtualNow())
        assertEquals("both are one now", listOf(OwnFolder("c1", "Sample", listOf("C/A/In"), listOf("AB/3.mp4"))), lists.customNow())
        assertEquals("C/A", db.libraryState().savedCollections(drive).single().sourcePath)
    }

    /** A folder is of no use while the library doesn't have what is in it: Custom folders' drive folders are scanned as well. */
    @Test fun theLibraryCoversTheFoldersMembers() = runBlocking {
        val lists = moved(listOf(VirtualSet("v1", "Sample", listOf("A"), files = listOf("Y/1.mp4"))), custom)
        assertEquals(setOf("A", "D", "Y"), lists.roots().toSet())
    }

    @Test fun filmsAreFiledByHandInAnyNumber() = runBlocking {
        val lists = moved()
        val paths = (1..1_200).map { "Many/$it.mp4" }
        paths.forEach { db.dao().insertVideo(VideoEntity(relativePath = it, name = it.substringAfter('/'), parentDir = "Many", size = 1, modified = 1, groupKey = "x", lastSeenSession = 1, addedAt = 1)) }
        lists.file(paths.drop(1), "Sample")
        assertEquals(listOf("1199"), rows("SELECT COUNT(*) FROM videos WHERE customGroup='Sample'"))
    }
}
