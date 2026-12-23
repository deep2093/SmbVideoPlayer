package com.deepak.videolibrary.data

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.closeAfterUse
import com.deepak.videolibrary.server.Attachment
import com.deepak.videolibrary.server.ServerSyncWorker
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.ui.LibraryViewModel
import com.skywing.api.FiledFilmEdit
import com.skywing.api.HiddenGroupEdit
import com.skywing.api.SharedEdits
import com.skywing.api.SharedFolderEdit
import com.skywing.client.skywing.PathMapping
import com.skywing.client.skywing.sharedEditsOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

/** Phase 6C (D-204, D-205): what a person changes is written down for the server in the same step. */
class SharedQueueTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val key = "nas/share"
    private val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mapping: PathMapping? = PathMapping("Films", "media/films")
    private var asked = 0
    private var now = 1_000L
    private val lists = FolderLists(db, key, OldFolderLists(context, "shared-queue-test/none"), scope, { mapping }, { asked++ }, { now })

    @After fun close() {
        scope.cancel()
        db.close()
    }

    private suspend fun queue(): List<SharedEdits> = db.userFolders().run { queue(ME).map { sharedEditsOf(queuedEdits(it)!!)!! } }
    private suspend fun forgetQueue() = db.userFolders().queue(ME).forEach { db.userFolders().removeQueued(it) }
    private fun one(edit: SharedFolderEdit) = SharedEdits(folders = listOf(edit))
    private fun sharedId(id: String) = db.query("SELECT sharedId FROM user_folders WHERE id=?", arrayOf(id)).use { it.moveToFirst(); it.getString(0) }
    private suspend fun film(path: String, serverId: String? = null) =
        db.dao().insertVideo(VideoEntity(relativePath = path, name = path.substringAfterLast('/'), parentDir = path.substringBeforeLast('/', ""), size = 5, modified = 1, groupKey = "x", lastSeenSession = 1, addedAt = 1, serverId = serverId))

    @Test fun aFolderGoesWholeThenOnlyWhatChanged() = runBlocking {
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample", listOf("Films/A"), mapOf("a" to "Ay"), setOf("out"), listOf("Films/x.mp4"))) }
        now = 2_000
        lists.changeVirtual { sets -> sets.map { it.copy(name = "New", folders = listOf("Films/B"), renames = emptyMap()) } }
        val id = sharedId("v1")
        assertEquals(
            listOf(
                one(SharedFolderEdit(id, "virtual", 1_000, made = true, name = "Sample", folders = mapOf("media/films/A" to true), files = mapOf("media/films/x.mp4" to true), titles = mapOf("a" to "Ay"), takenOut = mapOf("out" to true))),
                one(SharedFolderEdit(id, "virtual", 2_000, name = "New", folders = mapOf("media/films/B" to true, "media/films/A" to false), titles = mapOf("a" to null))),
            ),
            queue(),
        )
        assertEquals("the sync job is asked once for each change", 2, asked)
        lists.changeVirtual { it }
        assertEquals("nothing changed, nothing said", 2 to 2, queue().size to asked)
    }

    @Test fun nothingIsQueuedWithoutAServer() = runBlocking {
        mapping = null
        film("Films/x.mp4", "itm_1")
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample")) }
        lists.changeCustom { listOf(OwnFolder("c1", "Sample")) }
        lists.change { db.libraryState().hide(HiddenItem(key, "GROUP", "g", "g")) }
        lists.file(listOf("Films/x.mp4", "Films/none.mp4"), "Sample")
        assertEquals(0 to 0, queue().size to asked)
        assertEquals(emptyList<WaitingFilingEntity>(), db.userFolders().waitingFilings(ME))
    }

    @Test fun aChangeThatFailsLeavesNoEntry() = runBlocking {
        film("Films/x.mp4", "itm_1")
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                lists.change {
                    lists.changeVirtual { listOf(VirtualSet("v1", "Sample")) }
                    lists.file(listOf("Films/x.mp4"), "Sample")
                    error("broken off")
                }
            }
        }
        assertEquals(0 to 0, queue().size to asked)
    }

    /** Only the outer one compares: what came and went inside it is nothing to tell. */
    @Test fun aChangeInAChangeIsOne() = runBlocking {
        lists.change {
            lists.changeCustom { listOf(OwnFolder("c1", "Sample"), OwnFolder("c2", "Gone again")) }
            lists.changeCustom { list -> list.filter { it.id == "c1" }.map { it.copy(files = listOf("Films/x.mp4"), grouped = false) } }
        }
        assertEquals(listOf(one(SharedFolderEdit(sharedId("c1"), "custom", 1_000, made = true, name = "Sample", files = mapOf("media/films/x.mp4" to true), grouped = false))), queue())
        assertEquals(1, asked)
    }

    @Test fun deletingIsOneRemoval() = runBlocking {
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample"), VirtualSet("v2", "Inside", parentId = "v1"), VirtualSet("v3", "Deeper", parentId = "v2")) }
        val id = sharedId("v1")
        forgetQueue()
        lists.changeVirtual { sets -> sets.filterNot { it.id == "v1" } }
        assertEquals(listOf(one(SharedFolderEdit(id, "virtual", 1_000, removed = true))), queue())
    }

    /** On the server a rule never changes: the others get a new folder for the old one, here it is the same card (D-205). */
    @Test fun aNewNameForWhatAFolderLooksForIsANewFolder() = runBlocking {
        val state = db.libraryState()
        val id = lists.change { state.createMatch(MatchFolderEntity(connectionKey = key, name = "Sample", term = "Sample", sharedId = "old")) }
        lists.change { state.hide(HiddenItem(key, "MATCH", "$id", "Sample")) }
        forgetQueue()
        lists.change { state.renameMatch(id, "Other") }
        val now = state.savedCollections(key).single()
        assertEquals("the same card and cover", id, now.id)
        assertEquals("Other" to "Other", now.name to now.term)
        assertNotEquals("old", now.sharedId)
        assertEquals(
            listOf(one(SharedFolderEdit(now.sharedId, "match", 1_000, made = true, name = "Other", text = "Other", hidden = true)), one(SharedFolderEdit("old", "match", 1_000, removed = true))),
            queue(),
        )
    }

    /** Also while no server is there: attached again later, the folder the server knows has the old rule. */
    @Test fun aNewRuleIsANewFolderWithoutAServerToo() = runBlocking {
        mapping = null
        val state = db.libraryState()
        val id = lists.change { state.createMatch(MatchFolderEntity(connectionKey = key, name = "Sample", term = "Sample", sharedId = "old")) }
        lists.change { state.renameMatch(id, "Other") }
        assertNotEquals("old", state.savedCollections(key).single().sharedId)
    }

    @Test fun aRenamedFolderOfADriveFolderStaysTheSame() = runBlocking {
        val state = db.libraryState()
        val id = lists.change { state.createMatch(MatchFolderEntity(connectionKey = key, name = "Sample", term = "", sourcePath = "Films/A", includeSubfolders = false, sharedId = "same")) }
        lists.change { state.renameMatch(id, "Other") }
        assertEquals(
            listOf(one(SharedFolderEdit("same", "match", 1_000, made = true, name = "Sample", source = "media/films/A", subfolders = false)), one(SharedFolderEdit("same", "match", 1_000, name = "Other"))),
            queue(),
        )
    }

    @Test fun aDriveFolderMovedByTheAppIsFollowed() = runBlocking {
        val state = db.libraryState()
        lists.changeCustom { listOf(OwnFolder("c1", "Sample", listOf("Films/A"), listOf("Films/A/1.mp4", "Films/2.mp4"))) }
        lists.change { state.createMatch(MatchFolderEntity(connectionKey = key, name = "Rule", term = "", sourcePath = "Films/A", sharedId = "old")) }
        film("Films/A/late.mp4")
        lists.file(listOf("Films/A/late.mp4"), "Filed")
        forgetQueue()
        lists.change {
            lists.moved("Films/A", "Films/B/A")
            state.moveSourceFolders(key, "Films/A", "Films/B/A")
        }
        val rule = state.savedCollections(key).single().sharedId
        assertEquals(
            setOf(
                one(SharedFolderEdit(sharedId("c1"), "custom", 1_000, folders = mapOf("media/films/B/A" to true, "media/films/A" to false), files = mapOf("media/films/B/A/1.mp4" to true, "media/films/A/1.mp4" to false))),
                one(SharedFolderEdit(rule, "match", 1_000, made = true, name = "Rule", source = "media/films/B/A", subfolders = true)),
                one(SharedFolderEdit("old", "match", 1_000, removed = true)),
            ),
            queue().toSet(),
        )
        assertEquals("a name that waits goes along", listOf("Films/B/A/late.mp4"), db.userFolders().waitingFilings(ME).map { it.film })
    }

    @Test fun aFolderTheServerCannotHaveIsNotQueued() = runBlocking {
        lists.change { db.libraryState().createMatch(MatchFolderEntity(connectionKey = key, name = "Sample", term = "", sourcePath = "Elsewhere")) }
        assertEquals(emptyList<SharedEdits>(), queue())
        lists.changeVirtual { listOf(VirtualSet("v1", "Sample", listOf("Elsewhere", "Films/A"))) }
        assertEquals(mapOf("media/films/A" to true), queue().single().folders.single().folders)
    }

    @Test fun groupsHiddenTogetherAreOneEntry() = runBlocking {
        val state = db.libraryState()
        lists.change { for (name in listOf("a", "b")) state.hide(HiddenItem(key, "GROUP", name, name)); state.hide(HiddenItem(key, "FILE", "Films/x.mp4", "x")) }
        lists.change { state.unhideAll(key) }
        assertEquals(
            listOf(true, false).map { hidden -> SharedEdits(groups = listOf("a", "b").map { HiddenGroupEdit(it, hidden, 1_000) }) },
            queue(),
        )
    }

    @Test fun manyFilmsFiledAtOnceAreOneEntry() = runBlocking {
        val paths = (1..5_001).map { "Films/$it.mp4" }
        lists.change { paths.forEachIndexed { i, path -> film(path, "itm_$i") } }
        lists.file(paths.take(1_200), "Sample")
        assertEquals(SharedEdits(filed = (0 until 1_200).map { FiledFilmEdit("itm_$it", "Sample", 1_000) }), queue().single().let { edits -> edits.copy(filed = edits.filed.sortedBy { it.itemId.drop(4).toInt() }) })
        lists.file(paths, "Sample")
        assertEquals("only those that weren't filed so", listOf(1_200, 3_801), queue().map { it.filed.size })
        lists.file(paths, "Other")
        assertEquals("never more than 5,000 in one call", listOf(5_000, 1), queue().drop(2).map { it.filed.size })
    }

    /** A film the server doesn't know yet, or never will: it waits, but not one that is stored on the phone. */
    @Test fun aNameWaitsForTheFilmsId() = runBlocking {
        film("Films/x.mp4")
        film("content://media/7")
        lists.file(listOf("Films/x.mp4", "content://media/7"), "Sample")
        now = 5_000
        lists.file(listOf("Films/x.mp4"), "Later")
        assertEquals(emptyList<SharedEdits>(), queue())
        assertEquals(listOf(WaitingFilingEntity(ME, false, "Films/x.mp4", "Later", 5_000)), db.userFolders().waitingFilings(ME))
        assertEquals("Sample", db.dao().findVideo("content://media/7")!!.customGroup)
    }

    // ---- Everything a person can do on the pages ----

    /** Each function of the app that changes a folder, a hide or a film's name; each is said, and only it. */
    @Test fun everyChangeIsWrittenDownWithIt() {
        val app = context.applicationContext as Application
        val library = "queue-${UUID.randomUUID()}"
        val settings = SettingsStore(object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = app.getSharedPreferences("$library-$name", mode)
        }).apply { save(SmbSettings(host = "127.0.0.1", share = library)) }
        val services = ServiceLocator(app, library, settings)
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
        })[LibraryViewModel::class.java]
        // Attached, but its services were never started: nothing is sent.
        services.serverAttachment.write(Attachment(PathMapping("", ""), attachedAt = 1, importDone = true, deviceName = "Test"))
        try {
            val step = Steps(services)
            val none = FolderMembers(emptyList(), emptyList())
            runBlocking {
                for ((path, id) in listOf("Films/Sample - 1.mp4" to "itm_1", "Films/Other - 2.mp4" to "itm_2")) {
                    services.db.dao().insertVideo(VideoEntity(relativePath = path, name = path.substringAfterLast('/'), parentDir = "Films", size = 5, modified = 1, groupKey = "Group", lastSeenSession = 1, addedAt = 1, serverId = id))
                }
            }
            var set = ""
            step.says("createVirtualSet", { set = vm.createVirtualSet("Set")!! }) { it.folders.single().run { made && kind == "virtual" && name == "Set" } }
            step.says("setVirtualSetMembers", { vm.setVirtualSetMembers(set, none, FolderMembers(listOf("Films"), emptyList())) }) { it.folders.single().folders == mapOf("Films" to true) }
            step.says("renameVirtualSet", { vm.renameVirtualSet(set, "Set 2") }) { it.folders.single().name == "Set 2" }
            step.says("renameVirtualSubfolder", { vm.renameVirtualSubfolder(set, "sample", "Better") }) { it.folders.single().titles == mapOf("sample" to "Better") }
            step.says("hideVirtualSubfolders", { vm.hideVirtualSubfolders(set, listOf("other")) }) { it.folders.single().takenOut == mapOf("other" to true) }
            step.says("restoreVirtualSubfolders", { vm.restoreVirtualSubfolders(set) }) { it.folders.single().takenOut == mapOf("other" to false) }
            var own = ""
            step.says("createOwnFolder", { own = vm.createOwnFolder("Own")!! }) { it.folders.single().run { made && kind == "custom" } }
            step.says("setOwnFolderMembers", { vm.setOwnFolderMembers(own, none, FolderMembers(emptyList(), listOf("Films/Other - 2.mp4"))) }) { it.folders.single().files == mapOf("Films/Other - 2.mp4" to true) }
            step.says("renameOwnFolder", { vm.renameOwnFolder(own, "Own 2") }) { it.folders.single().name == "Own 2" }
            step.says("setOwnFolderGroupsFiles", { vm.setOwnFolderGroupsFiles(own, false) }) { it.folders.single().grouped == false }
            step.says("addFilesAsOwnFolders", { vm.addFilesAsOwnFolders(listOf("Films/Sample - 1.mp4")) }) { it.folders.single().files == mapOf("Films/Sample - 1.mp4" to true) }
            step.says("addSourceFolders", { vm.addSourceFolders(setOf("Films"), true) {} }) { it.folders.single().run { made && kind == "match" && source == "Films" } }
            step.says("createMatchingFolder", { vm.createMatchingFolder("Rule") }) { it.folders.single().text == "Rule" }
            fun rule() = runBlocking { services.db.libraryState().savedCollections(services.connectionKey) }.first { it.sourcePath == null }
            step.says("hideMatchingFolder", { vm.hideMatchingFolder(rule()) }) { it.folders.single().hidden == true }
            step.says("hideGroup", { vm.hideGroup("Group") }) { it.groups.single().run { name == "Group" && hidden } }
            step.says("unhide", { vm.unhide(HiddenItem(services.connectionKey, "GROUP", "Group", "Group")) }) { !it.groups.single().hidden }
            step.says("unhideAll", { vm.unhideAll() }) { it.folders.single().hidden == false }
            step.says("assignVideo", { vm.assignVideo(1, "Filed") }) { it.filed.single().run { itemId == "itm_1" && name == "Filed" } }
            step.says("renameFolder", { vm.renameFolder("Filed", "Filed 2") }) { it.filed.single().name == "Filed 2" }
            step.says("mergeMatchingFolder", { vm.mergeMatchingFolder(rule().copy(term = "Other"), "Third") }) { it.filed.single().run { itemId == "itm_2" && name == "Third" } }
            step.says("renameMatchingFolder", { vm.renameMatchingFolder(rule(), "Rule 2") }, entries = 2) { it.folders.single().run { removed || text == "Rule 2" } }
            step.says("deleteMatchingFolder", { vm.deleteMatchingFolder(rule()) }) { it.folders.single().removed }
            step.says("merge into a name folder", {
                vm.toggleSelected("Films/Sample - 1.mp4", "explorer", directory = false)
                vm.mergeIntoCustom(own, "Fourth")
                // It is in the folder already: only its name is new.
            }) { it.filed.single().run { itemId == "itm_1" && name == "Fourth" } && it.folders.isEmpty() }
            val text = runBlocking { LibraryBackup(services.db, library, services.connectionKey, services.folders).export() }
            step.says("deleteVirtualSet", { vm.deleteVirtualSet(set) }) { it.folders.single().removed }
            step.says("deleteOwnFolder", { vm.deleteOwnFolder(own) }) { it.folders.single().removed }
            step.says("a restored backup", { runBlocking { LibraryBackup(services.db, library, services.connectionKey, services.folders).restore(text) } }, entries = 2) { it.folders.single().made }
        } finally {
            WorkManager.getInstance(app).cancelUniqueWork(ServerSyncWorker.name(library))
            services.serverAttachment.clear()
            closeAfterUse(vm, owner.viewModelStore, services)
            app.deleteSharedPreferences("$library-smb_settings")
        }
    }

    private class Steps(private val services: ServiceLocator) {
        private var last = 0L
        private fun rows() = runBlocking { services.db.userFolders().run { queue(ME).filter { it > last }.map { it to queuedEdits(it)!! } } }

        fun says(what: String, act: () -> Unit, entries: Int = 1, right: (SharedEdits) -> Boolean) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(act)
            val until = System.currentTimeMillis() + 5_000
            while (rows().size < entries && System.currentTimeMillis() < until) Thread.sleep(20)
            runBlocking { services.folders.later { }.await() }
            val said = rows()
            val edits = said.map { sharedEditsOf(it.second)!! }
            assertEquals("$what: $edits", entries, said.size)
            assertTrue("$what: $edits", edits.all(right))
            last = said.last().first
        }
    }
}
