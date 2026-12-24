package com.deepak.videolibrary

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.*
import com.deepak.videolibrary.server.FEED_PROGRESS
import com.deepak.videolibrary.server.ServerSyncEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LibraryBackupTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private fun lists(db: LibraryDatabase) =
        FolderLists(db, "nas/share", OldFolderLists(InstrumentationRegistry.getInstrumentation().targetContext, "library-backup-test/none"), scope)

    @Test fun backupRestoresOrganizationAndHistoryAndRejectsDifferentLibrary() = runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val source=Room.inMemoryDatabaseBuilder(context,LibraryDatabase::class.java).build()
        val target=Room.inMemoryDatabaseBuilder(context,LibraryDatabase::class.java).build()
        try {
            val video=VideoEntity(relativePath="Movies/A.mp4",name="A.mp4",parentDir="Movies",size=1,modified=1,groupKey="A",customGroup="Favourites",lastSeenSession=1,addedAt=1)
            source.dao().insertVideo(video); target.dao().insertVideo(video.copy(customGroup=null))
            source.dao().createFolder(CustomFolderEntity("Favourites"))
            val state=source.libraryState()
            val collection=state.createMatch(MatchFolderEntity(connectionKey="nas/share",name="Films",term="",sourcePath="Movies"))
            state.hide(HiddenItem("nas/share","MATCH",collection.toString(),"Films"))
            state.putProgress(PlaybackStateEntity("nas/share",video.relativePath,30000,120000))
            target.libraryState().createMatch(MatchFolderEntity(connectionKey="nas/share",name="Existing",term="Existing"))
            val text=LibraryBackup(source,"library-one","nas/share",lists(source)).export()
            assertFalse(text.contains("password")); assertFalse(text.contains("username"))
            assertEquals(0,LibraryBackup(target,"library-one","nas/share",lists(target)).restore(text))
            assertEquals("Favourites",target.dao().findVideo(video.relativePath)!!.customGroup)
            assertEquals(30000L,target.libraryState().progress("nas/share",video.relativePath)!!.positionMs)
            val restored=target.libraryState().sourceFolder("nas/share","Movies",true)!!
            assertEquals(restored.id.toString(),target.libraryState().savedHidden("nas/share").single().target)
            try { LibraryBackup(target,"different-library","nas/share",lists(target)).restore(text); fail("Different library must be rejected") } catch(_:IllegalArgumentException) { }
            assertEquals("Favourites",target.dao().findVideo(video.relativePath)!!.customGroup)
        } finally { source.close(); target.close() }
    }

    /** Phase 4B: while attached a row the server has not taken yet is nowhere else, so the backup leaves it alone. */
    @Test fun aRestoreLeavesWhatTheServerHasNotTakenAndSendsEverythingAgain() = runBlocking {
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,LibraryDatabase::class.java).build()
        try {
            val key="nas/share"; val state=db.libraryState()
            val backup=LibraryBackup(db,"library-one",key,lists(db))
            state.putProgress(PlaybackStateEntity(key,"A.mp4",10000,90000,updatedAt=1))
            state.putProgress(PlaybackStateEntity(key,"B.mp4",20000,90000,updatedAt=1))
            state.putProgress(PlaybackStateEntity(key,"C.mp4",30000,90000,updatedAt=1))
            val text=backup.export()
            val saved=PlaybackStateEntity(key,"A.mp4",50000,90000,updatedAt=9,saveUnsent=true)
            val removed=PlaybackStateEntity(key,"B.mp4",20000,90000,hidden=true,updatedAt=1,removedAt=9,removalUnsent=true)
            state.putProgress(saved); state.putProgress(removed)
            state.putProgress(PlaybackStateEntity(key,"C.mp4",60000,90000,updatedAt=8))
            db.serverDao().putSyncState(ServerSyncEntity(FEED_PROGRESS,"p:1",resyncing=false,keepLocalHides=false,generation=4,scopeKey="k"))
            backup.restore(text)
            assertEquals(saved,state.progress(key,"A.mp4")); assertEquals(removed,state.progress(key,"B.mp4"))
            assertEquals(PlaybackStateEntity(key,"C.mp4",30000,90000,updatedAt=1),state.progress(key,"C.mp4"))
            val feed=db.serverDao().syncState(FEED_PROGRESS)!!
            assertNull(feed.cursor); assertEquals(5L,feed.generation)
        } finally { db.close() }
    }

    /** "Put back the folders" doesn't use the places, so a strange one, or very many, must not stop it (Phase 6C). */
    @Test fun theFoldersComeBackWhateverThePlacesAre() = runBlocking {
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,LibraryDatabase::class.java).build()
        try {
            val lists=lists(db); val backup=LibraryBackup(db,"library-one","nas/share",lists)
            lists.changeVirtual { listOf(VirtualSet("v1","Sample")) }
            db.libraryState().putProgress(PlaybackStateEntity("nas/share","A//B.mp4",10000,90000))
            val text=backup.export()+" ".repeat(10*1024*1024)
            lists.changeVirtual { emptyList() }
            backup.restore(text,foldersOnly=true)
            assertEquals(listOf("Sample"),lists.virtualNow().map { it.name })
            assertThrows(IllegalArgumentException::class.java) { runBlocking { backup.restore(text) } }
        } finally { db.close() }
        Unit
    }

    // ---- The folders you make (Phase 6C, R-29) ----

    private val virtual = listOf(
        VirtualSet("v2", "Inside", listOf("C"), parentId = "v1"),
        VirtualSet("v1", "Sample", listOf("A", ""), mapOf("a" to "Ay"), setOf("out"), listOf("X/1.mp4")),
    )
    private val custom = listOf(
        OwnFolder("c1", "Sample", listOf("D"), listOf("Y/2.mp4"), grouped = false),
        OwnFolder("c2", "Inside", files = listOf("Y/3.mp4"), parentId = "c1"),
    )

    /** What is in a list without its ids: each folder with the names around it. */
    private fun List<VirtualSet>.plain() = associate { set -> listOfNotNull(firstOrNull { it.id == set.parentId }?.name, set.name) to set.copy(id = "", parentId = null) }
    private fun List<OwnFolder>.plainOwn() = associate { own -> listOfNotNull(firstOrNull { it.id == own.parentId }?.name, own.name) to own.copy(id = "", parentId = null) }

    private fun <T> withLibraries(block: suspend (from: Library, to: Library) -> T) = runBlocking {
        val from = Library(); val to = Library()
        try { block(from, to) } finally { from.db.close(); to.db.close() }
        Unit
    }

    private inner class Library {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, LibraryDatabase::class.java).build()
        val lists = lists(db)
        val backup = LibraryBackup(db, "library-one", "nas/share", lists)
        suspend fun fill(virtual: List<VirtualSet>, custom: List<OwnFolder> = emptyList()) {
            lists.changeVirtual { virtual }
            lists.changeCustom { custom }
        }
    }

    @Test fun bothKindsOfFoldersComeBack() = withLibraries { from, to ->
        from.fill(virtual, custom)
        to.backup.restore(from.backup.export())
        assertEquals(virtual.plain(), to.lists.virtualNow().plain())
        assertEquals(custom.plainOwn(), to.lists.customNow().plainOwn())
        // Once more changes nothing.
        val after = to.lists.virtualNow() to to.lists.customNow()
        to.backup.restore(from.backup.export())
        assertEquals(after, to.lists.virtualNow() to to.lists.customNow())
    }

    @Test fun aRestoreTakesNothingOut() = withLibraries { from, to ->
        from.fill(virtual, custom)
        val mine = VirtualSet("m1", "sample ", listOf("Mine", "A"), mapOf("a" to "Mine", "b" to "Bee"), setOf("mine"), listOf("M/9.mp4"))
        val other = VirtualSet("m2", "Other", listOf("O"))
        to.fill(listOf(mine, other), listOf(OwnFolder("m3", "Sample", files = listOf("M/8.mp4"))))
        to.backup.restore(from.backup.export())
        val now = to.lists.virtualNow()
        assertEquals("the same folder has what both had, and its own name for a subfolder", mine.copy(folders = listOf("Mine", "A", ""), renames = mine.renames, hidden = setOf("mine", "out"), files = listOf("M/9.mp4", "X/1.mp4")), now.first { it.id == "m1" })
        assertTrue(other in now)
        assertEquals("m1", now.single { it.name == "Inside" }.parentId)
        val own = to.lists.customNow().single { it.id == "m3" }
        assertEquals(listOf("M/8.mp4", "Y/2.mp4") to listOf("D"), own.files to own.folders)
        assertTrue("its own switch stays", own.grouped)
    }

    /** A folder brought back with its old id would stay deleted on the server, and on every other device. */
    @Test fun aRestoredFolderGetsNewIds() = withLibraries { from, _ ->
        from.fill(virtual, custom)
        from.db.libraryState().createMatch(MatchFolderEntity(connectionKey = "nas/share", name = "Rule", term = "Rule", sharedId = "old"))
        val text = from.backup.export()
        fun ids() = from.db.query("SELECT sharedId FROM user_folders UNION ALL SELECT sharedId FROM match_folders", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
        val before = ids()
        from.fill(emptyList())
        from.db.libraryState().savedCollections("nas/share").forEach { from.db.libraryState().deleteMatch(it.id) }
        from.backup.restore(text)
        assertEquals(5, ids().size)
        assertEquals(emptySet<String>(), before intersect ids())
        assertTrue(from.lists.virtualNow().none { new -> virtual.any { it.id == new.id } })
    }

    @Test fun aBackupFromBeforeStillWorks() = withLibraries { from, to ->
        to.fill(virtual, custom)
        from.db.libraryState().createMatch(MatchFolderEntity(connectionKey = "nas/share", name = "Rule", term = "Rule"))
        val text = JSONObject(from.backup.export()).apply { remove("virtualFolders"); remove("customFolders") }.toString()
        to.backup.restore(text)
        assertEquals(virtual, to.lists.virtualNow())
        assertEquals("Rule", to.db.libraryState().savedCollections("nas/share").single().name)
    }

    @Test fun aBrokenFolderStopsTheRestoreBeforeItStarts() = withLibraries { from, to ->
        from.fill(virtual, custom)
        from.db.dao().createFolder(CustomFolderEntity("Sample"))
        val good = from.backup.export()
        fun with(change: (JSONObject) -> Unit) = JSONObject(good).apply { change(getJSONArray("virtualFolders").getJSONObject(0)) }.toString()
        val broken = listOf(
            with { it.put("folders", JSONArray(listOf("A/../B"))) }, with { it.put("name", "") }, with { it.put("name", "x".repeat(513)) },
            JSONObject(good).put("customFolders", "none").toString(),
        )
        for (text in broken) {
            assertTrue(runCatching { to.backup.restore(text) }.isFailure)
            assertEquals(emptyList<VirtualSet>(), to.lists.virtualNow())
            assertEquals(emptyList<CustomFolderEntity>(), to.db.libraryState().manualFolders())
        }
    }

    /** Settings > Backup puts back the folders from before sharing: the places in films are newer by then. */
    @Test fun foldersOnlyLeavesThePlacesAlone() = withLibraries { from, to ->
        val video = VideoEntity(relativePath = "X/1.mp4", name = "1.mp4", parentDir = "X", size = 1, modified = 1, groupKey = "x", customGroup = "Filed", lastSeenSession = 1, addedAt = 1)
        from.fill(virtual, custom)
        from.db.dao().insertVideo(video)
        to.db.dao().insertVideo(video.copy(customGroup = null))
        for (kind in listOf("FILE", "DIRECTORY", "GROUP")) from.db.libraryState().hide(HiddenItem("nas/share", kind, "t-$kind", "l"))
        from.db.libraryState().putProgress(PlaybackStateEntity("nas/share", "X/1.mp4", 10, 90, updatedAt = 1))
        to.db.libraryState().putProgress(PlaybackStateEntity("nas/share", "X/1.mp4", 50, 90, updatedAt = 9))
        to.db.serverDao().putSyncState(ServerSyncEntity(FEED_PROGRESS, "c5", resyncing = false, keepLocalHides = false, generation = 1, scopeKey = "k"))
        to.backup.restore(from.backup.export(), foldersOnly = true)
        assertEquals(virtual.plain(), to.lists.virtualNow().plain())
        assertEquals("Filed", to.db.dao().findVideo("X/1.mp4")!!.customGroup)
        assertEquals(50L, to.db.libraryState().progress("nas/share", "X/1.mp4")!!.positionMs)
        assertEquals("what is hidden stays as it is now", emptyList<String>(), to.db.libraryState().savedHidden("nas/share").map { it.kind })
        assertEquals("c5", to.db.serverDao().syncState(FEED_PROGRESS)?.cursor)
    }

    /** Weeks later: a film has another name, a group and a Custom folder are shown again, a subfolder is back. All of that is newer. */
    @Test fun foldersOnlyUndoesNoNewerChoice() = withLibraries { from, to ->
        val key = "nas/share"
        val video = VideoEntity(relativePath = "X/1.mp4", name = "1.mp4", parentDir = "X", size = 1, modified = 1, groupKey = "x", customGroup = "Then", lastSeenSession = 1, addedAt = 1)
        val rule = MatchFolderEntity(connectionKey = key, name = "Rule", term = "Rule")
        from.fill(virtual, custom)
        from.db.dao().insertVideo(video)
        val hidden = from.db.libraryState().createMatch(rule)
        val gone = from.db.libraryState().createMatch(rule.copy(name = "Gone", term = "Gone", sharedId = "gone"))
        for ((kind, target) in listOf("GROUP" to "g", "MATCH" to "$hidden", "MATCH" to "$gone")) from.db.libraryState().hide(HiddenItem(key, kind, target, "l"))
        to.fill(virtual.map { it.copy(hidden = emptySet(), renames = emptyMap(), files = emptyList()) }, custom)
        to.db.dao().insertVideo(video.copy(customGroup = "Now"))
        to.db.libraryState().createMatch(rule)
        to.backup.restore(from.backup.export(), foldersOnly = true)
        assertEquals("Now", to.db.dao().findVideo("X/1.mp4")!!.customGroup)
        val made = to.db.libraryState().savedCollections(key).single { it.name == "Gone" }
        assertEquals("only one that was made again is as it was", listOf("MATCH" to "${made.id}"), to.db.libraryState().savedHidden(key).map { it.kind to it.target })
        val sample = to.lists.virtualNow().single { it.name == "Sample" }
        assertEquals("a film that is missing comes back", listOf("X/1.mp4"), sample.files)
        assertEquals("a subfolder that was brought back stays", emptySet<String>() to emptyMap<String, String>(), sample.hidden to sample.renames)
    }
}
