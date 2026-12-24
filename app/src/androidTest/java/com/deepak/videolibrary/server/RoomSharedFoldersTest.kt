package com.deepak.videolibrary.server

import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.*
import com.deepak.videolibrary.scan.GroupingRule
import com.deepak.videolibrary.scan.scanRoots
import com.skywing.api.*
import com.skywing.client.skywing.LocalFiling
import com.skywing.client.skywing.PathMapping
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.UUID

/** Phase 6C (D-207): folders, hidden groups and films' names of the other devices, over the same tables as the app's own. */
class RoomSharedFoldersTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val key = "nas/share"
    private val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
    private val state = db.libraryState()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mapping = PathMapping("", "")
    /** The library's start folder as a person typed it; the server and the drive have "Films". */
    private var start = "films"
    private var now = 1_000L
    private val lists = FolderLists(db, key, OldFolderLists(context, "shared-folders-test/none"), background, { mapping }, clock = { now })
    private val copyFolder = File(context.cacheDir, "copies-${UUID.randomUUID()}").apply { mkdirs() }
    private val copyFile = File(copyFolder, "copy.json")
    private val copy = FoldersCopy(copyFile) { LibraryBackup(db, "library", key, lists).export() }
    private var attachedAt = 0L
    private var keepCopy: suspend () -> Unit = { copy.keep(attachedAt) }
    private val sink get() = RoomSharedFolders(db, lists, key, mapping, ::scope, { keepCopy() })

    private suspend fun scope() = ServerScope(mapping, scanRoots(start, state.savedCollections(key).mapNotNull { it.sourcePath }, lists.roots()), GroupingRule.COMMA_OR_HYPHEN)

    @After fun close() {
        background.cancel()
        db.close()
        copyFolder.deleteRecursively()
    }

    private suspend fun film(path: String, serverId: String? = null, group: String? = null) =
        db.dao().insertVideo(VideoEntity(relativePath = path, name = path.substringAfterLast('/'), parentDir = path.substringBeforeLast('/', ""), size = 5, modified = 1, groupKey = "x", customGroup = group, lastSeenSession = 1, addedAt = 1, serverId = serverId))
    private suspend fun groupOf(path: String) = db.dao().findVideo(path)!!.customGroup

    private fun folder(id: String, name: String = "Sample", kind: String = "virtual", parentId: String? = null, folders: List<String> = emptyList(), files: List<String> = emptyList(), text: String? = null, source: String? = null, hidden: Boolean = false, removed: Boolean = false) =
        SharedFolder(id, kind, name, parentId, folders, files, text = text, source = source, hidden = hidden, removed = removed, updatedAt = 1, changeSeq = 1)
    private fun page(vararg folders: SharedFolder, groups: List<HiddenGroup> = emptyList(), filed: List<FiledFilm> = emptyList(), cursor: String = "e:5") =
        SharedFolderChanges(folders.toList(), groups, filed, cursor, hasMore = false)
    private fun filed(id: String, name: String?, at: Long = 1) = FiledFilm(id, "Films/$id.mp4", name, at, 1)

    private suspend fun queued() = sink.all().map { it.edits }
    private suspend fun forgetQueue() = sink.all().forEach { sink.remove(it.key) }
    private fun rows(sql: String) = db.query(sql, null).use { c -> buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) } }

    // ---- The note (D-206) ----

    @Test fun onlyTheFirstShareIsNews() = runBlocking {
        val told = ArrayList<FirstShare>()
        fun telling() = RoomSharedFolders(db, lists, key, mapping, ::scope, { keepCopy() }, onImported = { first, _ -> first?.let { told += it } })
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample"), VirtualSet("v2", "Other")) }
        val mine = rows("SELECT sharedId FROM user_folders WHERE id='v1'").single()
        telling().run {
            local()
            assertEquals("not before it went", 0, told.size)
            applyImport(SharedImportResult(mapOf(mine to "theirs"), emptyList(), emptyList()))
        }
        assertEquals(listOf(FirstShare(1)), told)
        // Everything goes once more, for example after the server was put back from a backup.
        telling().run { local(); applyImport(SharedImportResult(emptyMap(), emptyList(), emptyList())) }
        assertEquals(1, told.size)
    }

    @Test fun withNothingToShareThereIsNoNews() = runBlocking {
        val told = ArrayList<FirstShare>()
        RoomSharedFolders(db, lists, key, mapping, ::scope, { keepCopy() }, onImported = { first, _ -> first?.let { told += it } })
            .run { local(); applyImport(SharedImportResult(emptyMap(), emptyList(), emptyList())) }
        assertEquals(0, told.size)
    }

    /** Changed here while this device used no server, and deleted on another one: it goes, but not without a word. */
    @Test fun aFolderDeletedElsewhereIsNamed() = runBlocking {
        val notes = ArrayList<String?>()
        fun telling() = RoomSharedFolders(db, lists, key, mapping, ::scope, { keepCopy() }, onImported = { first, gone -> notes += foldersNotice(first, gone) })
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample"), VirtualSet("v2", "Inside", parentId = "v1"), VirtualSet("v3", "Stays")) }
        fun shared(id: String) = rows("SELECT sharedId FROM user_folders WHERE id='$id'").single()
        telling().run { local(); applyImport(SharedImportResult(emptyMap(), listOf(shared("v1"), shared("v2")), emptyList())) }
        assertTrue(notes.single()!!.endsWith("\nDeleted on your other device, and here now, too: Sample."))
        assertEquals(listOf("Stays"), lists.virtualNow().map { it.name })
        telling().run { local(); applyImport(SharedImportResult(emptyMap(), listOf(shared("v3")), emptyList())) }
        assertEquals("also when it is not the first time", "Deleted on your other device, and here now, too: Stays.", notes.last())
    }

    /** The covers follow by the folder's id here and its name (see FolderCoversTest). */
    @Test fun virtualFoldersThatComeAndGoAreTold() = runBlocking {
        val told = ArrayList<String>()
        fun telling() = RoomSharedFolders(db, lists, key, mapping, ::scope, { keepCopy() }, onVirtualFolders = { gone, made -> told += "gone $gone made $made" })
        lists.changeVirtual { listOf(VirtualSet("v1", "Mine")) }
        val mine = rows("SELECT sharedId FROM user_folders").single()
        forgetQueue()
        telling().applyPage(page(folder("s1", "Theirs"), folder("c1", "Own", kind = "custom")))
        telling().applyPage(page(folder("s1", "Theirs 2")))
        telling().applyPage(page(folder(mine, removed = true), folder("c1", kind = "custom", removed = true)))
        telling().run { local(); applyImport(SharedImportResult(emptyMap(), listOf("s1"), emptyList())) }
        assertEquals(listOf("gone [] made [(s1, Theirs)]", "gone [(v1, Mine)] made []", "gone [(s1, Theirs 2)] made []"), told)
    }

    /** A folder is made and then filled while the first change is on its way: that is no reason to wait and try again. */
    @Test fun aChangeMadeDuringTheSyncIsNotLeftOver() = runBlocking {
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample")) }
        val step = FoldersStep(db) {
            sink.all().forEach { sink.remove(it.key) }
            lists.changeVirtual { sets -> sets.map { it.copy(folders = listOf("films/A")) } }
            com.skywing.client.skywing.SharedFolderSyncResult.Synced(1, 0, emptyList(), false)
        }
        step.run()
        assertEquals("it waits, for the sync job of its own", 1 to 0, step.waiting() to step.left())
        val refused = FoldersStep(db) { com.skywing.client.skywing.SharedFolderSyncResult.Synced(0, 0, emptyList(), false) }
        refused.run()
        assertEquals("one that was there before and could not go is left", 1, refused.left())
    }

    @Test fun whatStayedHereHasItsOwnName() = runBlocking {
        film("films/A/One.mp4", "itm_1", "Mine")
        sink.applyPage(page(folder("s1", "Sample")))
        val left = listOf(LeftOut("folder", "full", "s1"), LeftOut("folder", "full", "gone"), LeftOut("film", "not_valid", "itm_1", "Mine"), LeftOut("member", "full", "s1", path = "films/B"))
        assertEquals("Only on this device: Sample and One.mp4.\nLeft out of their folder: B.", foldersNotice(null, sink.named(left)))
    }

    // ---- Folders ----

    @Test fun aFolderThatComesShowsItsFilms() = runBlocking {
        film("films/A/One - 1.mp4")
        film("films/B/Two - 2.mp4")
        film("films/C/Three - 3.mp4")
        sink.applyPage(page(folder("s1", folders = listOf("Films/A"), files = listOf("Films/B/Two - 2.mp4"))))
        val set = lists.virtualNow().single()
        assertEquals("its shared id is its own id, too", "s1", set.id)
        assertEquals(listOf("films/A") to listOf("films/B/Two - 2.mp4"), set.folders to set.files)
        assertEquals(setOf("films/A/One - 1.mp4", "films/B/Two - 2.mp4"), state.videosIn(LibraryScope(key, members = set.members())).map { it.relativePath }.toSet())
    }

    @Test fun aMemberThatWasHereIsSpelledAsTheLibraryToo() = runBlocking {
        lists.changeCustom { listOf(OwnFolder("c1", "Sample", listOf("FILMS/a"))) }
        val id = rows("SELECT sharedId FROM user_folders").single()
        forgetQueue()
        sink.applyPage(page(folder(id, kind = "custom", folders = listOf("Films/A", "Films/B"))))
        assertEquals(listOf(OwnFolder("c1", "Sample", listOf("films/A", "films/B"))), lists.customNow())
    }

    /** A folder can lie outside what this device's library covers: its path is the server's, and the library covers it from now on. */
    @Test fun aFolderFromOutsideTheLibraryWidensIt() = runBlocking {
        assertNull(scope().appPathOf("Shows/A/1.mp4"))
        sink.applyPage(page(folder("s1", folders = listOf("Shows/A"))))
        assertEquals("Shows/A/1.mp4", scope().appPathOf("Shows/A/1.mp4"))
    }

    @Test fun aPageThatChangesNothingWritesNothing() = runBlocking {
        val same = arrayOf(folder("s1", folders = listOf("Films/A", "Films/B"), files = listOf("Films/x.mp4")), folder("s2", "Rule", "match", text = "Rule", hidden = true))
        sink.applyPage(page(*same, groups = listOf(HiddenGroup("g", true, 1, 1))))
        val tables = listOf("user_folders", "user_folder_entries", "match_folders", "hidden_items", "shared_queue")
        val before = tables.map { rows("SELECT * FROM $it") }
        val changes = rows("SELECT total_changes()").single().toInt()
        sink.applyPage(page(*same, groups = listOf(HiddenGroup("g", true, 1, 1)), cursor = "e:6"))
        assertEquals("only the cursor", changes + 1, rows("SELECT total_changes()").single().toInt())
        assertEquals(before, tables.map { rows("SELECT * FROM $it") })
    }

    @Test fun aFolderWaitsForTheOneAroundIt() = runBlocking {
        lists.changeVirtual { listOf(VirtualSet("v1", "Mine")) }
        sink.applyPage(page(folder("in", "Inside", parentId = "out", folders = listOf("Films/A"))))
        assertEquals(listOf("Mine"), lists.virtualNow().map { it.name })
        lists.changeVirtual { sets -> sets.map { it.copy(name = "Mine 2") } }
        sink.applyPage(page(folder("out", "Outside")))
        val sets = lists.virtualNow()
        assertEquals(setOf("Mine 2", "Inside", "Outside"), sets.map { it.name }.toSet())
        assertEquals("out", sets.first { it.name == "Inside" }.parentId)
        assertEquals(listOf("films/A"), sets.first { it.name == "Inside" }.folders)
    }

    @Test fun whatWaitsIsLeftAlone() = runBlocking {
        film("films/1.mp4", "itm_1")
        sink.applyPage(page(folder("s1", "Theirs")))
        lists.changeVirtual { sets -> sets.map { it.copy(name = "Mine") } }
        lists.change { state.hide(HiddenItem(key, "GROUP", "g", "g")) }
        lists.file(listOf("films/1.mp4"), "Mine")
        sink.applyPage(page(folder("s1", "Theirs 2"), groups = listOf(HiddenGroup("g", false, 1, 1)), filed = listOf(filed("itm_1", "Theirs"))))
        assertEquals("Mine", lists.virtualNow().single().name)
        assertEquals(1, state.savedHidden(key).size)
        assertEquals("Mine", groupOf("films/1.mp4"))
        // Once the change went, what the server says counts.
        forgetQueue()
        sink.applyPage(page(folder("s1", "Theirs 2"), groups = listOf(HiddenGroup("g", false, 1, 1)), filed = listOf(filed("itm_1", "Theirs"))))
        assertEquals("Theirs 2", lists.virtualNow().single().name)
        assertEquals(0, state.savedHidden(key).size)
        assertEquals("Theirs", groupOf("films/1.mp4"))
        assertEquals("nothing of a page goes back", 0, queued().size)
    }

    @Test fun aRemovedFolderGoes() = runBlocking {
        sink.applyPage(page(folder("s1"), folder("s2", "Inside", parentId = "s1", files = listOf("Films/x.mp4")), folder("s3", "Other"), folder("m1", "Rule", "match", text = "Rule", hidden = true)))
        sink.applyPage(page(folder("s1", removed = true), folder("m1", "Rule", "match", removed = true)))
        assertEquals(listOf("s3"), rows("SELECT id FROM user_folders"))
        assertEquals(emptyList<String>(), rows("SELECT * FROM user_folder_entries"))
        assertEquals(0 to 0, state.savedCollections(key).size to state.savedHidden(key).size)
        // One that isn't here is no trouble.
        sink.applyPage(page(folder("never", removed = true)))
        assertEquals(0, queued().size)
    }

    @Test fun aHiddenCustomFolderIsHiddenHere() = runBlocking {
        sink.applyPage(page(folder("m1", "Rule", "match", text = "Rule", hidden = true)))
        val id = state.savedCollections(key).single().run { assertEquals("Rule" to "Rule", name to term); id }
        assertEquals(listOf(HiddenItem(key, "MATCH", "$id", "Rule")), state.savedHidden(key))
        sink.applyPage(page(folder("m1", "Rule 2", "match", text = "Rule", hidden = true)))
        assertEquals("the label follows the name", listOf(HiddenItem(key, "MATCH", "$id", "Rule 2")), state.savedHidden(key))
        sink.applyPage(page(folder("m1", "Rule 2", "match", text = "Rule")))
        assertEquals(emptyList<HiddenItem>(), state.savedHidden(key))
        assertEquals(id, state.savedCollections(key).single().id)
    }

    @Test fun groupsHideAndShow() = runBlocking {
        sink.applyPage(page(groups = listOf(HiddenGroup("a", true, 1, 1), HiddenGroup("b", true, 1, 2))))
        assertEquals(listOf(HiddenItem(key, "GROUP", "a", "a"), HiddenItem(key, "GROUP", "b", "b")), state.savedHidden(key))
        sink.applyPage(page(groups = listOf(HiddenGroup("a", false, 2, 3), HiddenGroup("c", false, 2, 4))))
        assertEquals(listOf("b"), state.savedHidden(key).map { it.target })
    }

    /** Two devices each made one of the same name: both show. */
    @Test fun twoFoldersOfOneName() = runBlocking {
        lists.change { state.createMatch(MatchFolderEntity(connectionKey = key, name = "Sample", term = "Sample")) }
        sink.applyPage(page(folder("m1", "Sample", "match", source = "Films/A"), folder("s1", "Twice"), folder("s2", "Twice")))
        assertEquals(listOf(null, "films/A"), state.savedCollections(key).map { it.sourcePath })
        assertEquals(2, lists.virtualNow().size)
    }

    // ---- The one-time import ----

    @Test fun theImportsIdsGoIntoListsAndQueue() = runBlocking {
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample"), VirtualSet("v2", "Inside", parentId = "v1"), VirtualSet("v3", "Gone elsewhere")) }
        val rule = lists.change { state.createMatch(MatchFolderEntity(connectionKey = key, name = "Rule", term = "Rule", sharedId = "rule")) }
        val mine = rows("SELECT id,sharedId FROM user_folders").associate { it.substringBefore('|') to it.substringAfter('|') }
        forgetQueue()
        lists.changeVirtual { sets -> sets.map { if (it.id == "v2") it.copy(name = "Inside 2") else it } }
        sink.applyImport(SharedImportResult(ids = mapOf(mine.getValue("v1") to "theirs", mine.getValue("v2") to "theirs2", "rule" to "theirs3"), removed = listOf(mine.getValue("v3")), left = emptyList()))
        assertEquals("0", sink.cursor())
        assertEquals("the covers go by these ids: unchanged", listOf(VirtualSet("v1", "Sample"), VirtualSet("v2", "Inside 2", parentId = "v1")), lists.virtualNow())
        assertEquals(listOf("v1|theirs|null", "v2|theirs2|theirs"), rows("SELECT id,sharedId,parentSharedId FROM user_folders"))
        assertEquals(rule to "theirs3", state.savedCollections(key).single().let { it.id to it.sharedId })
        assertEquals(listOf("theirs2"), queued().flatMap { it.folders }.map { it.id })
    }

    /** Ids that go round, and one that is here already: no unique index stands in the way. */
    @Test fun idsMayChangePlaces() = runBlocking {
        sink.applyPage(page(folder("a", "A"), folder("b", "B"), folder("c", "C"), folder("d", "D")))
        sink.applyImport(SharedImportResult(mapOf("a" to "b", "b" to "a", "c" to "d"), emptyList(), emptyList()))
        assertEquals(setOf("a|b", "b|a", "d|d"), rows("SELECT id,sharedId FROM user_folders").toSet())
    }

    @Test fun everythingOfTheDeviceGoesIn() = runBlocking {
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample", listOf("films/A"))) }
        lists.change { state.hide(HiddenItem(key, "GROUP", "g", "g")); state.hide(HiddenItem(key, "FILE", "films/1.mp4", "1")) }
        film("films/1.mp4", group = "Filed")
        film("films/2.mp4")
        val local = sink.local()
        assertEquals(listOf("Sample"), local.folders.map { it.name })
        assertEquals(listOf("g"), local.hiddenGroups)
        assertEquals(listOf(LocalFiling("films/1.mp4", 5, "Filed")), local.filed)
    }

    @Test fun theCopyComesBeforeTheImport() = runBlocking {
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample")) }
        keepCopy = { throw IOException("no room") }
        assertThrows(IOException::class.java) { runBlocking { sink.local() } }
        keepCopy = { copy.keep(attachedAt) }
        sink.local()
        assertTrue(copy.text(copy.madeAt().single()).contains("Sample"))
    }

    @Test fun oneCopyForEachTimeItIsAttached() = runBlocking {
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample")) }
        attachedAt = 1_000
        sink.local()
        val first = copy.madeAt().single()
        val text = copy.text(first)
        lists.changeVirtual { it + VirtualSet("v2", "Later") }
        sink.local()
        assertEquals("the server did not answer, and it is tried again", listOf(first), copy.madeAt())
        sink.applyImport(SharedImportResult(emptyMap(), emptyList(), emptyList()))
        attachedAt = 2_000
        sink.local()
        assertEquals("with a cursor the first time is over", listOf(first), copy.madeAt())

        // Stopped, went on by itself, and attached again: what was added since is in a copy of its own.
        db.userFolders().setCursor(ME, null)
        sink.local()
        assertEquals("the first one stays", text, copy.text(first))
        val again = copy.madeAt().last()
        assertEquals(listOf(first, again), copy.madeAt())
        assertTrue(copy.text(again).contains("Later"))
        assertFalse(text.contains("Later"))

        // And once more: the first one and the newest.
        lists.changeVirtual { it + VirtualSet("v3", "Newest") }
        attachedAt = 3_000
        sink.local()
        assertEquals(2, copy.madeAt().size)
        assertEquals("the first one stays", text, copy.text(copy.madeAt().first()))
        assertTrue(copy.text(copy.madeAt().last()).contains("Newest"))
    }

    /** Android 10 gives a file's time in whole seconds only: attaching, the copy and the next try can all look like one moment. */
    @Test fun copiesOfOneSecondAreToldApart() = runBlocking {
        fun wholeSeconds() = copyFolder.listFiles()!!.forEach { it.setLastModified(5_000) }
        val texts = ArrayDeque(listOf("one", "two", "three"))
        val copy = FoldersCopy(copyFile) { texts.removeFirst() }
        copy.keep(5_400)
        wholeSeconds()
        copy.keep(5_400)
        assertEquals("one for one time it was attached", 1, copy.madeAt().size)
        copy.keep(5_900)
        wholeSeconds()
        assertEquals(listOf("one", "two"), copy.madeAt().map(copy::text))
    }

    /** The names from before the times were in them. */
    @Test fun olderCopiesAreStillThere() = runBlocking {
        copyFile.writeText("one")
        copyFile.setLastModified(5_000)
        val copy = FoldersCopy(copyFile) { "new" }
        copy.keep(5_400)
        assertEquals("it is from this time", listOf(5_000L), copy.madeAt())
        val again = File(copyFolder, "copy-again.json").apply { writeText("two"); setLastModified(7_000) }
        assertEquals(listOf("one", "two"), copy.madeAt().map(copy::text))
        copy.keep(9_000)
        assertEquals(listOf("one", "new"), copy.madeAt().map(copy::text))
        assertFalse(again.exists())
    }

    /** A new device has nothing to put aside, and Settings > Backup nothing to offer. */
    @Test fun noCopyOfNothing() = runBlocking {
        sink.local()
        assertEquals(emptyList<Long>(), copy.madeAt())
    }

    /** Android reads about 2 MB of a row at most. */
    @Test fun anEntryTooLargeToReadDoesNotHoldUpTheOthers() = runBlocking {
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample")) }
        db.userFolders().enqueue(SharedQueueEntity(person = ME, edits = "x".repeat(3_000_000)))
        lists.changeVirtual { it + VirtualSet("v2", "Other") }
        assertEquals(listOf("Sample", "Other"), queued().map { it.folders.single().name })
        assertEquals("it is gone", 2, db.userFolders().queued(ME))
    }

    @Test fun theCursorAndItsPageAreOneStep() = runBlocking {
        sink.applyPage(page(folder("s1"), cursor = "e:1"))
        db.query("CREATE TRIGGER broken BEFORE INSERT ON hidden_items BEGIN SELECT RAISE(ABORT, 'broken'); END", null).use { it.moveToFirst() }
        assertTrue(runCatching { sink.applyPage(page(folder("s2"), groups = listOf(HiddenGroup("g", true, 1, 1)), cursor = "e:2")) }.isFailure)
        assertEquals("e:1", sink.cursor())
        assertEquals(listOf("s1"), lists.virtualNow().map { it.id })
    }

    // ---- Films filed by hand ----

    /** What the library's sync does once a film has its id; true when a name given here goes to the server now. */
    private suspend fun filmsAre(vararg films: Pair<String, String>): Boolean = db.withTransaction { lists.waitingNames().run { films.count { (id, path) -> filmIs(id, path) } > 0 } }

    @Test fun aNameBeforeItsFilm() = runBlocking {
        sink.applyPage(page(filed = listOf(filed("itm_1", "Theirs"), filed("itm_2", "Theirs"))))
        film("films/1.mp4", "itm_1", group = "Kept by a scan")
        filmsAre("itm_1" to "films/1.mp4")
        assertEquals("Theirs", groupOf("films/1.mp4"))
        assertEquals("the other one waits on", listOf("itm_2"), rows("SELECT film FROM waiting_filings"))
        assertEquals("a name from the server doesn't go back", 0, queued().size)
    }

    @Test fun notFiledAnyMoreCounts() = runBlocking {
        film("films/1.mp4", "itm_1", group = "Old")
        sink.applyPage(page(filed = listOf(filed("itm_1", null), filed("itm_2", null))))
        assertNull(groupOf("films/1.mp4"))
        film("films/2.mp4", "itm_2", group = "Kept by a scan")
        filmsAre("itm_2" to "films/2.mp4")
        assertNull(groupOf("films/2.mp4"))
    }

    @Test fun aFilmFiledBeforeItsId() = runBlocking {
        film("films/1.mp4")
        now = 7_000
        lists.file(listOf("films/1.mp4"), "Mine")
        sink.applyPage(page(filed = listOf(filed("itm_1", "Theirs", at = 9_000))))
        now = 20_000
        assertTrue(filmsAre("itm_1" to "films/1.mp4"))
        assertEquals("said with the time it was done; the server decides", listOf(FiledFilmEdit("itm_1", "Mine", 7_000)), queued().single().filed)
        assertEquals("Mine", groupOf("films/1.mp4"))
        assertEquals(emptyList<String>(), rows("SELECT * FROM waiting_filings"))
    }

    @Test fun filesOnThePhoneStayHere() = runBlocking {
        film("content://media/7", group = "Filed")
        assertEquals(emptyList<LocalFiling>(), sink.local().filed)
    }

    /** A folder another device renamed: this one tells the server nothing of it. */
    @Test fun aNameFromTheServerIsNoMove() = runBlocking {
        sink.applyPage(page(folder("m1", "Rule", "match", text = "Rule"), folder("c1", "By hand", "custom")))
        sink.applyPage(page(folder("m1", "Rule 2", "match", text = "Rule"), folder("c1", "By hand 2", "custom")))
        assertEquals("By hand 2", lists.customNow().single().name)
        assertEquals("Rule 2", state.savedCollections(key).single().name)
        assertEquals(0, queued().size)
    }

    @Test fun anEntryThatCannotBeReadIsNoTrouble() = runBlocking {
        db.userFolders().enqueue(SharedQueueEntity(person = ME, edits = "{broken"))
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample")) }
        assertEquals(1, sink.all().size)
        assertEquals(1, db.userFolders().queue(ME).size)
        assertEquals(listOf("Sample"), lists.virtual.first().map { it.name })
    }

    // ---- In a sync run ----

    /** The library covers only "films"; a folder of "Shows" comes from another device: its films are there after the same run. */
    @Test fun aFolderFromOutsideTheLibraryBringsItsFilms() = runBlocking {
        val library = RoomLibrarySink(db, ::scope, KeptAssignments(File(context.cacheDir, "kept-${UUID.randomUUID()}.json")), key, lists)
        var syncs = 0
        val everything = LibraryChanges(
            emptyList(), listOf("Films/1.mkv", "Shows/A/Two - 2.mkv", "Else/3.mkv").mapIndexed { i, path -> ItemEntry(id = "itm_$i", folderId = "f", sharePath = path, name = path.substringAfterLast('/'), size = 9, modifiedAt = 1, addedAt = 1, durationMs = 60_000, changeSeq = 1) },
            RemovedIds(emptyList(), emptyList()), "e:9", hasMore = false,
        )
        suspend fun syncLibrary(): com.skywing.client.skywing.SyncResult {
            val point = library.syncPoint()
            if (point.resyncing) {
                syncs++
                library.applyPage(everything, resyncing = true)
                library.finishResync()
            }
            return com.skywing.client.skywing.SyncResult.Synced(1, 0, 0, point.resyncing)
        }
        syncLibrary()
        assertEquals(listOf("films/1.mkv"), db.dao().allIdPaths().map { it.relativePath })
        val run = SyncAll(
            lock = kotlinx.coroutines.sync.Mutex(), library = ::syncLibrary, importNeeded = { false }, import = { com.skywing.client.connect.ApiResult.NotFound }, userData = ::syncLibrary,
            folders = {
                sink.applyPage(page(folder("s1", folders = listOf("Shows/A"))))
                com.skywing.client.skywing.SharedFolderSyncResult.Synced(0, 1, emptyList(), imported = false)
            },
        )
        run.run()
        assertEquals(setOf("films/1.mkv", "Shows/A/Two - 2.mkv"), db.dao().allIdPaths().map { it.relativePath }.toSet())
        assertEquals(1, state.videosIn(LibraryScope(key, members = lists.virtualNow().single().members())).size)
        assertEquals("once for it, not again", 2, syncs)
    }
}
