package com.deepak.videolibrary

import android.app.Application
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.FolderMembers
import com.deepak.videolibrary.data.OwnFolder
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.data.VirtualSet
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.MatchingFoldersScreen
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.deepak.videolibrary.ui.VirtualFoldersScreen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/** Phase 6C: the pages of the Virtual and Custom folders over the lists in the database (D-203, D-204). */
class FolderPagesTest {
    @get:Rule val rule = appComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val id = "pages-${UUID.randomUUID()}"

    /** A drive of this test's own; nothing answers at this address. */
    private val settings = SettingsStore(object : ContextWrapper(app) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = app.getSharedPreferences("$id-$name", mode)
    }).apply { save(SmbSettings(host = "127.0.0.1", share = id)) }
    private val services = ServiceLocator(app, id, settings)
    private val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    private val vm by lazy {
        ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
        })[LibraryViewModel::class.java]
    }

    @After fun forget() {
        closeAfterUse(vm, owner.viewModelStore, services)
        app.deleteSharedPreferences("$id-smb_settings")
    }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun waitForText(text: String) = rule.waitUntil("'$text' shows", 10_000) { shows(text) }
    private fun shows(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun virtualPage() = rule.setContent { VideoLibraryTheme { VirtualFoldersScreen(vm, rememberLazyGridState(), { _, _ -> }, {}) } }
    private fun customPage() = rule.setContent { VideoLibraryTheme { MatchingFoldersScreen(vm, rememberLazyGridState(), {}, { _, _ -> }) } }

    /** "Choose folders and files" is open while another device's film comes into the same folder: "Done" leaves it in. */
    @Test fun aFilmThatCameWhileThePickerWasOpenStays() {
        runBlocking { services.folders.changeCustom { listOf(OwnFolder("c1", "Sample", files = listOf("Films/Mine.mp4"))) } }
        onMain { vm.openOwnFolderId = "c1" }
        customPage()
        rule.waitUntil("its page opens", 10_000) { rule.onAllNodesWithContentDescription("More options").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("More options").performClick()
        waitForText("Choose folders and files")
        rule.onNodeWithText("Choose folders and files").performClick()
        waitForText("Choose what Sample shows")
        runBlocking { services.folders.changeCustom { list -> list.map { it.copy(files = it.files + "Films/Theirs.mp4") } } }
        rule.waitUntil("the page has it", 10_000) { vm.ownFolders.value.single().files.size == 2 }
        rule.waitForIdle()
        rule.onNodeWithText("Done").performClick()
        val after = runBlocking { services.folders.later { services.folders.customNow() }.await() }
        assertEquals(listOf("Films/Mine.mp4", "Films/Theirs.mp4"), after.single().files)
    }

    /** Right after the update the lists are still on their way: no page says that there is nothing. */
    @Test fun noEmptyPageBeforeTheListsAreRead() {
        runBlocking { services.folders.changeVirtual { listOf(VirtualSet("v1", "Sample")) } }
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        CoroutineScope(Dispatchers.IO).launch { services.db.withTransaction { held.complete(Unit); release.await() } }
        runBlocking { held.await() }
        try {
            virtualPage()
            rule.waitUntil("the page is there", 10_000) { rule.onAllNodesWithContentDescription("New virtual folder").fetchSemanticsNodes().isNotEmpty() }
            rule.waitForIdle()
            assertEquals("the page says there is nothing", false, shows("Make your own virtual folders"))
        } finally {
            release.complete(Unit)
        }
        waitForText("Sample")
        runBlocking { services.folders.changeVirtual { emptyList() } }
        waitForText("Make your own virtual folders")
    }

    /** The lists can't be read at the start (a file that is locked, say): the app stays open and reads them as soon as it can. */
    @Test fun listsThatCannotBeReadAtOnceComeLater() {
        fun sql(text: String) = services.db.openHelper.writableDatabase.execSQL(text)
        runBlocking { services.folders.changeVirtual { listOf(VirtualSet("v1", "Sample")) } }
        sql("DELETE FROM shared_state")
        sql("CREATE TRIGGER broken BEFORE INSERT ON shared_state BEGIN SELECT RAISE(ABORT, 'broken'); END")
        virtualPage()
        Thread.sleep(1_500)
        assertEquals("nothing was read", false, onMain { vm.foldersRead })
        sql("DROP TRIGGER broken")
        waitForText("Sample")
    }

    /** Another device deletes the folder whose page is open here: the page goes back to the list. */
    @Test fun aFolderDeletedElsewhereClosesItsPage() {
        runBlocking { services.folders.changeCustom { listOf(OwnFolder("c1", "Sample", files = listOf("Films/Mine.mp4")), OwnFolder("c2", "Other")) } }
        onMain { vm.openOwnFolderId = "c1" }
        customPage()
        rule.waitUntil("its page is open", 10_000) { rule.onAllNodesWithContentDescription("Back to Custom folders").fetchSemanticsNodes().isNotEmpty() }
        runBlocking { val now = services.folders.shared(); services.folders.write(now, now.filter { it.name == "Other" }) }
        waitForText("Other")
        assertEquals(0, rule.onAllNodesWithContentDescription("Back to Custom folders").fetchSemanticsNodes().size)
    }

    /** No room on the device, say: the app stays open and says so. */
    @Test fun aChangeThatIsNotSavedIsSaid() {
        runBlocking { services.folders.changeVirtual { listOf(VirtualSet("v1", "Sample")) } }
        services.db.query("CREATE TRIGGER broken BEFORE INSERT ON user_folder_entries BEGIN SELECT RAISE(ABORT, 'broken'); END", null).use { it.moveToFirst() }
        val none = FolderMembers(emptyList(), emptyList())
        onMain { vm.setVirtualSetMembers("v1", none, FolderMembers(listOf("Films"), emptyList())) }
        rule.waitUntil("it is said", 10_000) { vm.notice == "Could not save the change." }
        onMain { vm.dismissNotice() }
        services.db.query("CREATE TRIGGER broken2 BEFORE UPDATE ON user_folders BEGIN SELECT RAISE(ABORT, 'broken'); END", null).use { it.moveToFirst() }
        onMain { vm.renameVirtualSet("v1", "Other") }
        rule.waitUntil("for a rename, too", 10_000) { vm.notice == "Could not save the change." }
    }

    /** A film that another device puts into a folder counts on its card at once. */
    @Test fun aCardCountsASingleFilmThatComes() {
        runBlocking {
            services.db.dao().insertVideo(VideoEntity(relativePath = "Films/A.mp4", name = "A.mp4", parentDir = "Films", size = 1, modified = 1, groupKey = "A", lastSeenSession = 1, addedAt = 1))
            services.db.dao().insertVideo(VideoEntity(relativePath = "Films/B.mp4", name = "B.mp4", parentDir = "Films", size = 1, modified = 1, groupKey = "B", lastSeenSession = 1, addedAt = 1))
            services.folders.changeVirtual { listOf(VirtualSet("v1", "Sample", files = listOf("Films/A.mp4"))) }
        }
        virtualPage()
        waitForText("1 videos")
        runBlocking { services.folders.changeVirtual { l -> l.map { it.copy(files = it.files + "Films/B.mp4") } } }
        waitForText("2 videos")
    }

    /** Two Custom folders may have one name now, as two devices can each make one. A person still can't make a second one here. */
    @Test fun aNameThatIsThereIsSaid() {
        onMain { vm.createMatchingFolder("Sample") }
        onMain { vm.createMatchingFolder("Other") }
        rule.waitUntil("both are there", 10_000) { vm.matchingFolders.value.size == 2 || saved().size == 2 }
        val said = "There is already a Custom folder with this name."
        onMain { vm.createMatchingFolder("Sample") }
        rule.waitUntil("it says so", 10_000) { vm.organizerError == said }
        onMain { vm.renameMatchingFolder(saved().first { it.name == "Other" }, "Sample") }
        rule.waitUntil("it says so again", 10_000) { vm.organizerError == said }
        assertEquals(listOf("Other", "Sample"), saved().map { it.name }.sorted())
        onMain { vm.renameMatchingFolder(saved().first { it.name == "Other" }, "Third") }
        rule.waitUntil("another name is taken", 10_000) { saved().any { it.name == "Third" } }
    }

    private fun saved() = runBlocking { services.db.libraryState().savedCollections(services.connectionKey) }
}
