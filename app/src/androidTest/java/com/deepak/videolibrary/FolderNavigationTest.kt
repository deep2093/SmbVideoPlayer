package com.deepak.videolibrary

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.lifecycle.*
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.AppRoot
import com.deepak.videolibrary.ui.LibraryViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class FolderNavigationTest {
    @get:Rule val rule = appComposeRule()

    /** The app opens on Videos (owner, 2026-12-16: "make video section default page"); Folders is one tap away. */
    private fun openFolders() {
        rule.waitUntil(15000) { rule.onAllNodesWithText("Folders").fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithText("Folders").onFirst().performClick()
    }

    /** Every word and description on screen, window by window: for a failure's message. */
    private fun screenWords(): String =
        rule.onAllNodes(androidx.compose.ui.test.isRoot(), useUnmergedTree = true).fetchSemanticsNodes().joinToString(" || ") { root ->
            val words = mutableListOf<String>()
            fun walk(node: androidx.compose.ui.semantics.SemanticsNode) {
                node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.forEach { words += it.text }
                node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.forEach { words += "[$it]" }
                node.children.forEach(::walk)
            }
            walk(root)
            words.joinToString(", ")
        }

    @Test fun theAppOpensOnVideosAndBackFromAnotherSectionReturnsThere() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val services = ServiceLocator(app,"home-test-${UUID.randomUUID()}",SettingsStore(app))
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T = LibraryViewModel(app,services) as T
        })[LibraryViewModel::class.java]
        // On a device that has not shown this release's "What's new" yet, that window opens over the page and Back
        // closes it instead of leaving the section (how this failed on the build server's fresh emulators). The notes
        // count as read for the test, and what the device had is put back after.
        val notes = app.getSharedPreferences("whats_new", android.content.Context.MODE_PRIVATE)
        val notesSeen = notes.getString("seen", null)
        notes.edit().putString("seen", com.deepak.videolibrary.ui.WhatsNew.RELEASE).commit()
        try {
            rule.setContent { MaterialTheme { AppRoot(vm) } }
            // On Videos its tab is the chosen one. (The page has no title of its own.)
            fun onVideos() = rule.onAllNodes(hasText("Videos") and isSelected()).fetchSemanticsNodes().isNotEmpty()
            rule.waitUntil(15000) { onVideos() }
            // Owner, 2026-12-16: "remove skywing logo in videos section on top left corner": no mark, and Videos only on its tab.
            rule.waitUntil(15000) { rule.onAllNodesWithContentDescription("Search").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(0, rule.onAllNodesWithContentDescription("SkyWing icon").fetchSemanticsNodes().size)
            assertEquals(1, rule.onAllNodesWithText("Videos").fetchSemanticsNodes().size)
            openFolders()
            rule.waitUntil(15000) { !onVideos() }
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            try {
                rule.waitUntil(15000) { onVideos() }
            } catch (late: androidx.compose.ui.test.ComposeTimeoutException) {
                // Say what the screen shows instead: this has failed only on the build server's emulators.
                throw AssertionError("Back did not bring Videos back. On screen: " + screenWords(), late)
            }
        } finally {
            if (notesSeen == null) notes.edit().remove("seen").commit() else notes.edit().putString("seen", notesSeen).commit()
            owner.viewModelStore.clear()
            services.db.close()
        }
    }
    @Test fun openingAndClosingGeneratedVirtualSubfolderRestoresVisibleCard() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val services = ServiceLocator(app,"navigation-test-${UUID.randomUUID()}",SettingsStore(app))
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T = LibraryViewModel(app,services) as T
        })[LibraryViewModel::class.java]
        val visible = mutableStateOf(true)
        // The virtual folder this makes is kept with the device's own (they are stored per drive, not per library),
        // so it is taken away again: every run used to leave one more "Movies" behind.
        var made: String? = null
        try {
            // "Person000 Test.mp4" has no hyphen and no comma, so its folder is its first two words.
            repeat(80) { i ->
                services.db.dao().insertVideo(VideoEntity(relativePath="Test/Person%03d Test.mp4".format(i),name="Person%03d Test.mp4".format(i),parentDir="Test",size=1,modified=1,groupKey="x",lastSeenSession=1,addedAt=1))
            }
            val id = vm.createVirtualSet("Movies")!!
            made = id
            vm.setVirtualSetMembers(id, com.deepak.videolibrary.data.FolderMembers(emptyList(), emptyList()), com.deepak.videolibrary.data.FolderMembers(listOf("Test"), emptyList()))
            vm.openVirtualSetId = id
            rule.setContent { if(visible.value) MaterialTheme { AppRoot(vm) } }
            openFolders()
            rule.waitUntil(15000) { rule.onAllNodesWithTag("virtual-subfolder-grid").fetchSemanticsNodes().isNotEmpty() && rule.onAllNodesWithText("Person000 Test").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("virtual-subfolder-grid").performScrollToIndex(40)
            rule.waitForIdle()
            val grid = rule.onNodeWithTag("virtual-subfolder-grid").fetchSemanticsNode().boundsInRoot
            val matches = SemanticsMatcher("person folder title") { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith("Person") } == true }
            val card = rule.onAllNodes(matches,useUnmergedTree=true).fetchSemanticsNodes()
                .filter { it.boundsInRoot.top >= grid.top && it.boundsInRoot.bottom <= grid.bottom }
                .minWith(compareBy({it.boundsInRoot.top},{it.boundsInRoot.left}))
            val title = card.config[SemanticsProperties.Text].first().text
            val top = card.boundsInRoot.top
            rule.onNodeWithText(title).performClick()
            rule.onNodeWithContentDescription("Back to Movies").assertExists().performClick()
            rule.waitForIdle()
            rule.onNodeWithText(title).assertIsDisplayed()
            val restored = rule.onNodeWithText(title,useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.top
            assertEquals(top,restored,1f)
        } finally {
            rule.runOnIdle { visible.value = false }
            rule.waitForIdle()
            made?.let { vm.deleteVirtualSet(it) }
            owner.viewModelStore.clear()
            services.db.close()
        }
    }
    @Test fun originalFolderBackWaitsForTheCorrectRowsBeforeRestoring() = runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val services=ServiceLocator(app,"original-navigation-${UUID.randomUUID()}",SettingsStore(app))
        val owner=object:ViewModelStoreOwner { override val viewModelStore=ViewModelStore() }
        val vm=ViewModelProvider(owner,object:ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun<T:ViewModel> create(modelClass:Class<T>):T=LibraryViewModel(app,services) as T
        })[LibraryViewModel::class.java]
        val visible=mutableStateOf(true)
        val root=vm.settings.rootPath.trim('/')
        try {
            // Original folders lists only the folders you add, so each of the 80 folders is added.
            val added=(0 until 80).map { i -> listOf(root,"Folder%03d".format(i)).filter(String::isNotBlank).joinToString("/") }
            added.forEach { parent ->
                services.db.dao().insertVideo(VideoEntity(relativePath="$parent/A.mp4",name="A.mp4",parentDir=parent,size=1,modified=1,groupKey="A",lastSeenSession=1,addedAt=1))
            }
            vm.setOriginalRoots(added)
            vm.foldersTab=2
            rule.setContent { if(visible.value) MaterialTheme { AppRoot(vm) } }
            openFolders()
            rule.waitUntil(15000) { rule.onAllNodesWithTag("original-folder-grid").fetchSemanticsNodes().isNotEmpty() && vm.originalListing.value.rows.size==80 }
            rule.onNodeWithTag("original-folder-grid").performScrollToIndex(40)
            rule.waitForIdle()
            val before=rule.onNodeWithText("Folder040",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.top
            rule.onNodeWithText("Folder040").performClick()
            rule.waitUntil(15000) { vm.originalListing.value.path.endsWith("Folder040") && rule.onAllNodesWithText("A.mp4").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithContentDescription("Back").performClick() // the folder bar has a back arrow
            rule.waitUntil(15000) { vm.originalListing.value.path==root && rule.onAllNodesWithText("Folder040").fetchSemanticsNodes().isNotEmpty() }
            rule.waitForIdle()
            rule.onNodeWithText("Folder040").assertIsDisplayed()
            assertEquals(before,rule.onNodeWithText("Folder040",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.top,1f)
        } finally {
            rule.runOnIdle { visible.value=false }
            rule.waitForIdle(); vm.setOriginalRoots(emptyList()); owner.viewModelStore.clear(); services.db.close()
        }
    }

}
