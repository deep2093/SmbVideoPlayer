package com.deepak.videolibrary.server

import android.database.SQLException
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.HiddenItem
import com.deepak.videolibrary.data.KeptAssignments
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.PlaybackStateEntity
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.scan.GroupKey
import com.deepak.videolibrary.scan.GroupingRule
import com.skywing.api.FolderEntry
import com.skywing.api.ItemEntry
import com.skywing.api.LibraryChanges
import com.skywing.api.RemovedIds
import com.skywing.client.skywing.PathMapping
import com.skywing.client.skywing.SyncPoint
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

/** The library sink over `videos` (D-081), on an in-memory library database. */
class RoomLibrarySinkTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val key = "nas/share"
    private val rule = GroupingRule.COMMA_OR_HYPHEN
    private lateinit var db: LibraryDatabase
    private lateinit var keptFile: File
    private lateinit var kept: KeptAssignments
    private var scope = ServerScope(PathMapping("USB", ""), listOf("USB"), rule)
    private lateinit var sink: RoomLibrarySink

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        keptFile = File(context.cacheDir, "kept-${UUID.randomUUID()}.json")
        kept = KeptAssignments(keptFile)
        sink = RoomLibrarySink(db, { scope }, kept, key)
    }

    @After fun close() {
        db.close()
        keptFile.delete()
    }

    private fun test(block: suspend () -> Unit) = runBlocking { block() }

    private fun item(id: String, sharePath: String, size: Long = 100, modified: Long = 1_000, added: Long = 5_000) =
        ItemEntry(
            id = id, folderId = "f", sharePath = sharePath, name = sharePath.substringAfterLast('/'), size = size,
            modifiedAt = modified, addedAt = added, durationMs = 60_000, changeSeq = 1,
        )

    private fun folder(id: String, sharePath: String) =
        FolderEntry(id = id, rootId = "r", sharePath = sharePath, name = sharePath.substringAfterLast('/'), parentId = null, changeSeq = 1)

    private fun page(
        items: List<ItemEntry> = emptyList(),
        folders: List<FolderEntry> = emptyList(),
        removedItems: List<String> = emptyList(),
        removedFolders: List<String> = emptyList(),
        cursor: String = "e:1",
    ) = LibraryChanges(folders, items, RemovedIds(removedFolders, removedItems), cursor, hasMore = false)

    /** A first sync: the sync point (a resync from scratch), one page, the end of the resync. */
    private suspend fun firstSync(vararg items: ItemEntry, folders: List<FolderEntry> = emptyList()) {
        assertEquals(SyncPoint(null, true), sink.syncPoint())
        sink.applyPage(page(items.toList(), folders), resyncing = true)
        sink.finishResync()
    }

    private suspend fun resync(vararg items: ItemEntry) {
        sink.startResync()
        sink.applyPage(page(items.toList(), cursor = "e:9"), resyncing = true)
        sink.finishResync()
    }

    private suspend fun change(page: LibraryChanges) = sink.applyPage(page, resyncing = false)

    private suspend fun scanned(path: String, size: Long = 100, modified: Long = 1_000, thumb: String = "DONE", group: String? = null, added: Long = 1) =
        db.dao().insertVideo(
            VideoEntity(
                relativePath = path, name = path.substringAfterLast('/'), parentDir = path.substringBeforeLast('/', ""),
                size = size, modified = modified, groupKey = "g", customGroup = group, thumbStatus = thumb,
                lastSeenSession = 1, addedAt = added,
            ),
        )

    private suspend fun row(path: String) = db.dao().findVideo(path)
    private suspend fun count() = db.dao().allVideoIds().size
    private suspend fun cursor() = db.serverDao().syncState(FEED_LIBRARY)?.cursor
    private suspend fun progress(path: String) = db.libraryState().progress(key, path)?.positionMs
    private suspend fun hidden(path: String, kind: String = "FILE") = db.libraryState().savedHidden(key).any { it.kind == kind && it.target == path }
    private suspend fun position(path: String, ms: Long) = db.libraryState().putProgress(PlaybackStateEntity(key, path, ms, 90_000))
    private suspend fun hide(path: String, kind: String = "FILE") = db.libraryState().hide(HiddenItem(key, kind, path, path.substringAfterLast('/')))

    @Test fun firstPageInsertsWithTheServersAddedAt() = test {
        firstSync(item("i1", "Films/Actor - a.mkv", added = 5_000))
        val r = row("USB/Films/Actor - a.mkv")!!
        assertEquals("i1", r.serverId)
        assertEquals(5_000L, r.addedAt)
        assertEquals("PENDING", r.thumbStatus)
        assertEquals("USB/Films", r.parentDir)
        assertEquals("Actor - a.mkv", r.name)
        assertEquals(60_000L, r.serverDurationMs)
        assertEquals(GroupKey.fromFileName("Actor - a.mkv", rule), r.groupKey)
        assertEquals("e:1", cursor())
        assertEquals(1, sink.takeNewRows())
        assertEquals(0, sink.takeNewRows())
    }

    @Test fun adoptingAScannedRowKeepsItsThumbnailAddedAtAndFolder() = test {
        scanned("USB/Films/a.mkv", modified = 1_900, thumb = "DONE", group = "Mine", added = 1)
        firstSync(item("i1", "Films/a.mkv", modified = 1_000))
        val r = row("USB/Films/a.mkv")!!
        assertEquals("i1", r.serverId)
        assertEquals("DONE", r.thumbStatus)
        assertEquals(1L, r.addedAt)
        assertEquals("Mine", r.customGroup)
        assertEquals(1_000L, r.modified)
        assertEquals(1, count())
        assertEquals(0, sink.takeNewRows())
    }

    @Test fun adoptionIgnoresCaseWhenOnlyOneRowFits() = test {
        scanned("USB/films/A.mkv")
        scanned("USB/Music/c.mkv")
        scanned("USB/MUSIC/c.mkv")
        firstSync(item("i1", "Films/a.mkv"), item("i2", "Music/C.mkv"))
        assertEquals("i1", row("USB/films/A.mkv")!!.serverId)
        assertNull(row("USB/Films/a.mkv"))
        // Two rows fit "Music/C.mkv" in other letters: no guess, a row of its own.
        assertEquals("i2", row("USB/Music/C.mkv")!!.serverId)
        assertNull(row("USB/Music/c.mkv")!!.serverId)
        assertNull(row("USB/MUSIC/c.mkv")!!.serverId)
    }

    @Test fun aMovedItemCarriesItsProgressAndHide() = test {
        firstSync(item("i1", "Films/a.mkv"))
        position("USB/Films/a.mkv", 30_000)
        hide("USB/Films/a.mkv")
        change(page(listOf(item("i1", "Films/Old/a2.mkv"))))
        assertNull(row("USB/Films/a.mkv"))
        val moved = row("USB/Films/Old/a2.mkv")!!
        assertEquals("i1", moved.serverId)
        assertEquals("a2.mkv", moved.name)
        assertEquals("USB/Films/Old", moved.parentDir)
        assertEquals(30_000L, progress("USB/Films/Old/a2.mkv"))
        assertNull(progress("USB/Films/a.mkv"))
        assertTrue(hidden("USB/Films/Old/a2.mkv"))
        assertFalse(hidden("USB/Films/a.mkv"))
        assertEquals(1, count())
    }

    @Test fun changedSizeMakesTheThumbnailAgain() = test {
        scanned("USB/a.mkv", thumb = "DONE")
        scanned("USB/b.mkv", thumb = "DONE")
        firstSync(item("i1", "a.mkv"), item("i2", "b.mkv"))
        sink.takeNewRows()
        change(page(listOf(item("i1", "a.mkv", size = 200), item("i2", "b.mkv", modified = 2_000))))
        assertEquals("PENDING", row("USB/a.mkv")!!.thumbStatus)
        assertEquals(200L, row("USB/a.mkv")!!.size)
        // A linked row whose date changed is made again too.
        assertEquals("PENDING", row("USB/b.mkv")!!.thumbStatus)
        assertEquals(2_000L, row("USB/b.mkv")!!.modified)
        assertEquals(2, sink.takeNewRows())
    }

    @Test fun removedItemGoesAndKeepsItsFolderForLater() = test {
        scanned("USB/a.mkv", group = "Mine")
        firstSync(item("i1", "a.mkv"))
        change(page(removedItems = listOf("i1")))
        assertNull(row("USB/a.mkv"))
        change(page(listOf(item("i2", "Moved/a.mkv"))))
        assertEquals("Mine", row("USB/Moved/a.mkv")!!.customGroup)
    }

    @Test fun removedAndBackInOnePageKeepsItsFolder() = test {
        scanned("USB/a.mkv", group = "Mine")
        firstSync(item("i1", "a.mkv"))
        change(page(listOf(item("i2", "Moved/a.mkv")), removedItems = listOf("i1")))
        assertEquals("Mine", row("USB/Moved/a.mkv")!!.customGroup)
        assertEquals(0, kept.size())
    }

    @Test fun rowsTheServerDoesNotHaveStay() = test {
        scanned("USB/Local/only.mkv")
        firstSync(item("i1", "a.mkv"))
        resync(item("i1", "a.mkv"))
        assertNotNull(row("USB/Local/only.mkv"))
        assertNull(row("USB/Local/only.mkv")!!.serverId)
        assertEquals(2, count())
    }

    @Test fun resyncDeletesLinkedRowsItDidNotSee() = test {
        firstSync(item("i1", "a.mkv"), item("i2", "b.mkv"))
        resync(item("i1", "a.mkv"))
        assertNotNull(row("USB/a.mkv"))
        assertNull(row("USB/b.mkv"))
    }

    @Test fun itemsOutsideTheScopeAreLeftOut() = test {
        scope = ServerScope(PathMapping("USB", ""), listOf("USB/Films"), rule)
        firstSync(item("i1", "Films/a.mkv"), item("i2", "Music/b.mkv"))
        assertNotNull(row("USB/Films/a.mkv"))
        assertNull(row("USB/Music/b.mkv"))
        change(page(listOf(item("i1", "Music/a.mkv"))))
        assertNull(row("USB/Films/a.mkv"))
        assertNull(row("USB/Music/a.mkv"))
        assertEquals(0, count())
    }

    @Test fun anotherRowAtThePathMakesWay() = test {
        firstSync(item("i1", "a.mkv"), item("i2", "b.mkv"))
        change(page(listOf(item("i3", "b.mkv"))))
        assertEquals("i3", row("USB/b.mkv")!!.serverId)
        assertEquals(2, count())
    }

    @Test fun aChangedScopeStartsAResync() = test {
        firstSync(item("i1", "a.mkv"))
        val before = db.serverDao().syncState(FEED_LIBRARY)!!.generation
        assertEquals(SyncPoint("e:1", false), sink.syncPoint())
        scope = ServerScope(PathMapping("USB", ""), listOf("USB/Films"), rule)
        assertEquals(SyncPoint(null, true), sink.syncPoint())
        assertEquals(before + 1, db.serverDao().syncState(FEED_LIBRARY)!!.generation)
        // The same scope again: the resync goes on, no new generation.
        assertEquals(SyncPoint(null, true), sink.syncPoint())
        assertEquals(before + 1, db.serverDao().syncState(FEED_LIBRARY)!!.generation)
    }

    @Test fun aChangedNamingRuleRewritesGroupKeys() = test {
        firstSync(item("i1", "Actor - Film.mkv"))
        val old = row("USB/Actor - Film.mkv")!!.groupKey
        scope = ServerScope(PathMapping("USB", ""), listOf("USB"), GroupingRule.FULL_NAME)
        assertEquals(SyncPoint(null, true), sink.syncPoint())
        sink.applyPage(page(listOf(item("i1", "Actor - Film.mkv")), cursor = "e:2"), resyncing = true)
        sink.finishResync()
        val now = row("USB/Actor - Film.mkv")!!.groupKey
        assertEquals(GroupKey.fromFileName("Actor - Film.mkv", GroupingRule.FULL_NAME), now)
        assertNotEquals(old, now)
    }

    @Test fun aPageIsAllOrNothing() = test {
        scanned("USB/kept.mkv", group = "Mine")
        firstSync(item("i0", "kept.mkv"))
        val keptBefore = kept.size()
        val broken = page(listOf(item("dup", "x.mkv"), item("dup", "y.mkv")), removedItems = listOf("i0"), cursor = "e:2")
        try {
            change(broken)
            fail("a page that breaks a constraint throws")
        } catch (expected: SQLException) {
        }
        assertNotNull(row("USB/kept.mkv"))
        assertNull(row("USB/x.mkv"))
        assertEquals(1, count())
        assertEquals("e:1", cursor())
        assertEquals(keptBefore, kept.size())
    }

    @Test fun foldersAreStoredForHides() = test {
        scope = ServerScope(PathMapping("USB", ""), listOf("USB/Films"), rule)
        firstSync(folders = listOf(folder("f1", "Films/Set"), folder("f2", "Music")))
        assertEquals("USB/Films/Set", db.serverDao().folder("f1")!!.appPath)
        assertNull(db.serverDao().folder("f2"))
        change(page(removedFolders = listOf("f1")))
        assertNull(db.serverDao().folder("f1"))
    }

    @Test fun moveOntoLeftoverPositionAndHide() = test {
        firstSync(item("i1", "a.mkv"), item("i2", "b.mkv"))
        position("USB/a.mkv", 10_000)
        hide("USB/a.mkv")
        position("USB/b.mkv", 20_000)
        hide("USB/b.mkv")
        change(page(removedItems = listOf("i1")))
        change(page(listOf(item("i2", "a.mkv"))))
        assertEquals("i2", row("USB/a.mkv")!!.serverId)
        assertEquals(20_000L, progress("USB/a.mkv"))
        assertTrue(hidden("USB/a.mkv"))
        assertNull(progress("USB/b.mkv"))
        assertFalse(hidden("USB/b.mkv"))
        assertEquals(1, db.libraryState().savedHidden(key).size)
    }

    @Test fun newFileAtAPathFindsItsOldState() = test {
        firstSync(item("i1", "a.mkv"))
        position("USB/a.mkv", 10_000)
        change(page(removedItems = listOf("i1")))
        change(page(listOf(item("i9", "a.mkv"))))
        assertEquals("i9", row("USB/a.mkv")!!.serverId)
        assertEquals(10_000L, progress("USB/a.mkv"))
    }

    @Test fun swapInOnePage() = test {
        firstSync(item("i1", "a.mkv"), item("i2", "b.mkv"))
        position("USB/a.mkv", 10_000)
        hide("USB/a.mkv")
        position("USB/b.mkv", 20_000)
        change(page(listOf(item("i1", "b.mkv"), item("i2", "a.mkv"))))
        assertEquals("i1", row("USB/b.mkv")!!.serverId)
        assertEquals("i2", row("USB/a.mkv")!!.serverId)
        assertEquals(10_000L, progress("USB/b.mkv"))
        assertEquals(20_000L, progress("USB/a.mkv"))
        assertTrue(hidden("USB/b.mkv"))
        assertFalse(hidden("USB/a.mkv"))
    }

    @Test fun chainOfRenamesInOnePage() = test {
        firstSync(item("i1", "a.mkv"), item("i2", "b.mkv"))
        position("USB/a.mkv", 10_000)
        position("USB/b.mkv", 20_000)
        change(page(listOf(item("i1", "b.mkv"), item("i2", "c.mkv"))))
        assertNull(row("USB/a.mkv"))
        assertEquals("i1", row("USB/b.mkv")!!.serverId)
        assertEquals("i2", row("USB/c.mkv")!!.serverId)
        assertEquals(10_000L, progress("USB/b.mkv"))
        assertEquals(20_000L, progress("USB/c.mkv"))
        assertNull(progress("USB/a.mkv"))
        assertEquals(2, count())
    }

    @Test fun moveOntoAnUnlinkedRow() = test {
        scanned("USB/Local/x.mkv")
        firstSync(item("i1", "a.mkv"))
        assertNull(row("USB/Local/x.mkv")!!.serverId)
        change(page(listOf(item("i1", "Local/x.mkv"))))
        assertEquals("i1", row("USB/Local/x.mkv")!!.serverId)
        assertNull(row("USB/a.mkv"))
        assertEquals(1, count())
    }

    @Test fun startFolderTypedInAnotherCaseStillLinks() = test {
        scope = ServerScope(PathMapping("usb", ""), listOf("usb/films"), rule)
        scanned("usb/films/a.mkv", thumb = "DONE")
        firstSync(item("i1", "Films/a.mkv"))
        assertEquals("i1", row("usb/films/a.mkv")!!.serverId)
        assertEquals(1, count())
        // The next change of that film keeps the library's spelling: nothing moves.
        change(page(listOf(item("i1", "Films/a.mkv", size = 300))))
        assertEquals(300L, row("usb/films/a.mkv")!!.size)
        assertEquals(1, count())
    }

    @Test fun adoptionKeepsTheStoredCase() = test {
        scanned("USB/Films/A.mkv")
        firstSync(item("i1", "Films/a.mkv"))
        assertEquals("i1", row("USB/Films/A.mkv")!!.serverId)
        assertNull(row("USB/Films/a.mkv"))
        assertEquals(1, count())
    }

    @Test fun caseOnlyRenameOfALinkedRowMoves() = test {
        firstSync(item("i1", "Films/a.mkv"))
        position("USB/Films/a.mkv", 10_000)
        hide("USB/Films/a.mkv")
        change(page(listOf(item("i1", "Films/A.mkv"))))
        assertEquals("i1", row("USB/Films/A.mkv")!!.serverId)
        assertNull(row("USB/Films/a.mkv"))
        assertEquals(10_000L, progress("USB/Films/A.mkv"))
        assertTrue(hidden("USB/Films/A.mkv"))
    }

    @Test fun movedFolderCarriesItsHide() = test {
        firstSync(folders = listOf(folder("f1", "Films/Old")))
        hide("USB/Films/Old", "DIRECTORY")
        change(page(folders = listOf(folder("f1", "Films/New"))))
        assertEquals("USB/Films/New", db.serverDao().folder("f1")!!.appPath)
        assertTrue(hidden("USB/Films/New", "DIRECTORY"))
        assertFalse(hidden("USB/Films/Old", "DIRECTORY"))
    }

    // Phase 4B: a film whose place is known here gets an id, so the next positions sync sends everything once more.

    private suspend fun syncedPositions() = db.serverDao().putSyncState(
        ServerSyncEntity(FEED_PROGRESS, "p:1", resyncing = false, keepLocalHides = false, generation = 4, scopeKey = scope.key),
    )

    private suspend fun positionsCursor() = db.serverDao().syncState(FEED_PROGRESS)!!.cursor

    @Test fun anAdoptedFilmWithAPlaceSendsThePlacesAgain() = test {
        syncedPositions()
        scanned("USB/Films/a.mkv")
        scanned("USB/Films/b.mkv")
        firstSync(item("i1", "Films/a.mkv"))
        assertEquals("no place, nothing to send", "p:1", positionsCursor())
        position("USB/Films/b.mkv", 40_000)
        change(page(listOf(item("i2", "Films/b.mkv")), cursor = "e:2"))
        assertNull(positionsCursor())
        assertEquals(5L, db.serverDao().syncState(FEED_PROGRESS)!!.generation)
    }

    @Test fun aNewFilmWithAPlaceSendsThePlacesAgain() = test {
        syncedPositions()
        position("USB/Films/a.mkv", 40_000)
        firstSync(item("i1", "Films/a.mkv"))
        assertNull(positionsCursor())
    }

    @Test fun aFilmTheServerScannedAsNewSendsThePlacesAgain() = test {
        position("USB/Films/a.mkv", 40_000)
        firstSync(item("i1", "Films/a.mkv"))
        syncedPositions()
        resync(item("i7", "Films/a.mkv"))
        assertEquals("i7", row("USB/Films/a.mkv")!!.serverId)
        assertNull(positionsCursor())
        assertEquals(40_000L, progress("USB/Films/a.mkv"))
    }

    @Test fun aFilmThatKeepsItsIdLeavesTheCursorAlone() = test {
        position("USB/Films/a.mkv", 40_000)
        firstSync(item("i1", "Films/a.mkv"))
        syncedPositions()
        change(page(listOf(item("i1", "Films/a.mkv", size = 200)), cursor = "e:2"))
        assertEquals("p:1", positionsCursor())
    }

    @Test fun aMovedFilmTakesItsQueueAlong() = test {
        firstSync(item("i1", "Films/a.mkv"))
        val old = PlaybackStateEntity(key, "USB/Films/a.mkv", 40_000, 90_000, hidden = true, updatedAt = 7, removedAt = 8, saveUnsent = true, removalUnsent = true)
        db.libraryState().putProgress(old)
        change(page(listOf(item("i1", "Films/New/a.mkv")), cursor = "e:2"))
        assertEquals(old.copy(path = "USB/Films/New/a.mkv"), db.libraryState().progress(key, "USB/Films/New/a.mkv"))
        assertNull(progress("USB/Films/a.mkv"))
    }

    @Test fun aFilmTakenOutAndBackKeepsItsPlace() = test {
        firstSync(item("i1", "Films/a.mkv"))
        position("USB/Films/a.mkv", 40_000)
        change(page(removedItems = listOf("i1"), cursor = "e:2"))
        change(page(listOf(item("i1", "Films/a.mkv")), cursor = "e:3"))
        assertEquals(40_000L, progress("USB/Films/a.mkv"))
    }

    // ---- Names of films that waited for them (Phase 6C, D-207) ----

    @Test fun aFilmThatComesTakesTheNameThatWaited() = test {
        val asked = mutableListOf<Unit>()
        val background = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
        val lists = com.deepak.videolibrary.data.FolderLists(
            db, key, com.deepak.videolibrary.data.OldFolderLists(context, "library-sink-test/none"), background, { PathMapping("USB", "") }, { asked += Unit }, { 7_000 },
        )
        sink = RoomLibrarySink(db, { scope }, kept, key, lists)
        val waiting = com.deepak.videolibrary.data.WaitingFilingEntity("me", true, "itm_1", "Theirs", 1)
        db.userFolders().putWaiting(listOf(waiting, waiting.copy(film = "itm_2", name = null)))
        // A name a scan kept for the file counts less; "not filed any more" too is what the other device said.
        kept.remember(listOf("1", "2", "3").map { com.deepak.videolibrary.data.AssignmentRow("USB/Films/$it.mkv", "$it.mkv", 100, "Kept") })
        db.dao().insertVideo(VideoEntity(relativePath = "USB/Films/4.mkv", name = "4.mkv", parentDir = "USB/Films", size = 100, modified = 1, groupKey = "x", lastSeenSession = 1, addedAt = 1))
        lists.file(listOf("USB/Films/4.mkv"), "Mine")
        sink.syncPoint()
        sink.applyPage(page((1..4).map { item("itm_$it", "Films/$it.mkv") }), resyncing = true)
        assertEquals(listOf("Theirs", null, "Kept", "Mine"), (1..4).map { db.dao().findVideo("USB/Films/$it.mkv")!!.customGroup })
        assertEquals(1, db.userFolders().queue("me").size)
        assertEquals("the sync job is asked to send it", 1, asked.size)
        assertEquals(0, db.userFolders().waitingFilings("me").size)
    }
}
