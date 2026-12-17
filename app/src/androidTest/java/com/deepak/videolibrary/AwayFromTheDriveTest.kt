package com.deepak.videolibrary

import android.app.Application
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.downloads.DownloadStore
import com.deepak.videolibrary.server.ServerFolderEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.ui.ExplorerScreen
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.SAVED_LIST_NOTE
import com.deepak.videolibrary.ui.VideoLibraryTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/**
 * The library uses SkyWing Server and the drive can't be reached (owner, 2026-12-17, away from home: "when i go into file
 * explorer i get this error but videos are playing fine", "cant even add videos in any folder section"). Here the server
 * isn't there either, which the app treats the same way: the folders come from the saved library, never from the drive.
 */
class AwayFromTheDriveTest {
    @get:Rule val rule = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val id = "away-${UUID.randomUUID()}"

    /** Connection settings of this test's own: nothing answers for a drive at this address, and it says so at once. */
    private val settings = SettingsStore(object : ContextWrapper(app) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = app.getSharedPreferences("$id-$name", mode)
    }).apply { save(SmbSettings(host = "127.0.0.1", share = "Sample")) }
    private val services = ServiceLocator(app, id, settings)
    private val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    private val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
    })[LibraryViewModel::class.java]

    @Before fun aLibraryReadFromTheServer() {
        runBlocking {
            for ((n, path) in listOf("Films/Top.mp4", "Films/New/One.mp4", "Films/New/Deep/Two.mp4", "Films/Old/Three.mp4").withIndex()) {
                services.db.dao().insertVideo(
                    VideoEntity(
                        relativePath = path, name = path.substringAfterLast('/'), parentDir = path.substringBeforeLast('/', ""), size = 100L + n,
                        modified = 1, groupKey = "Sample", thumbStatus = "DONE", lastSeenSession = 0, addedAt = 1, serverId = "$id-$n",
                    ),
                )
            }
            services.db.serverDao().putFolder(ServerFolderEntity("$id-empty", "Films/Empty"))
        }
    }

    @After fun forget() {
        runBlocking {
            val downloads = DownloadStore.dao(app)
            val mine = downloads.observeRecent().first().filter { it.libraryId == id }.map { it.id }
            downloads.cancel(mine)
            mine.forEach { downloads.remove(it) }
        }
        services.stopServer()
        services.serverAttachment.clear()
        instrumentation.runOnMainSync { owner.viewModelStore.clear() }
        services.db.close()
        app.deleteSharedPreferences("$id-smb_settings")
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun waitFor(what: String, condition: () -> Boolean) = rule.waitUntil(what, 30_000) { condition() }

    private fun browse(path: String) {
        onMain { vm.browse(path) }
        waitFor("the listing of '$path'") { !vm.explorerBusy }
    }

    @Test fun theFileExplorerListsTheSavedFoldersAndVideos() {
        services.startServer()
        browse("")
        assertNull(vm.explorerMessage)
        assertEquals(listOf("Films"), vm.explorerEntries.map { it.name })
        browse("Films")
        assertNull(vm.explorerMessage)
        assertEquals(listOf("Empty", "New", "Old", "Top.mp4"), vm.explorerEntries.map { it.name })
        assertEquals(listOf(true, true, true, false), vm.explorerEntries.map { it.isDirectory })
        assertEquals(100L, vm.explorerEntries.last().size)
    }

    /** Without the server's row the player would read the video from the drive, which isn't there. */
    @Test fun aVideoOpenedInTheFileExplorerIsTheOneTheServerKnows() {
        services.startServer()
        var played: VideoEntity? = null
        var queue = emptyList<VideoEntity>()
        rule.setContent { VideoLibraryTheme { ExplorerScreen(vm, onPlay = { video, all -> played = video; queue = all }) } }
        fun tap(name: String) {
            waitFor("$name is listed") { rule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText(name).performClick()
        }
        tap("Films")
        tap("New")
        tap("One.mp4")
        waitFor("One.mp4 plays") { played != null }
        assertEquals("$id-1", played!!.serverId)
        assertEquals(listOf("Films/New/One.mp4"), queue.map { it.relativePath })
        rule.onNodeWithText(SAVED_LIST_NOTE).assertExists()

        played = null
        rule.onNodeWithContentDescription("Play all").performClick()
        waitFor("the folder plays") { played != null }
        assertEquals(listOf("$id-1"), queue.map { it.serverId })
    }

    @Test fun searchingInTheFileExplorerLooksThroughTheSavedFolders() {
        services.startServer()
        onMain {
            vm.explorerQuery = "t"
            vm.searchExplorer("t", "Films")
        }
        waitFor("the search") { !vm.explorerSearching }
        assertNull(vm.explorerSearchMessage)
        assertEquals(listOf("Films/Empty", "Films/New/Deep/Two.mp4", "Films/Old/Three.mp4", "Films/Top.mp4"), vm.explorerHits.map { it.path })
    }

    /** Every "choose from the drive" window reads its lists here. */
    @Test fun theChooseFromTheDriveWindowsListTheSavedFolders() {
        services.startServer()
        runBlocking {
            assertEquals(listOf("Empty", "New", "Old", "Top.mp4"), vm.driveEntries("Films", withFiles = true).map { it.name })
            assertEquals(listOf("Empty", "New", "Old"), vm.driveEntries("Films", withFiles = false).map { it.name })
        }
    }

    @Test fun chosenFoldersBecomeCustomFolders() {
        services.startServer()
        var done = false
        onMain { vm.applyDriveSelection(setOf("Films"), emptyList()) { done = true } }
        waitFor("saved, or an error") { done || vm.organizerError != null }
        assertNull(vm.organizerError)
        val made = runBlocking { services.db.dao().allMatchFolders() }.map { it.sourcePath to it.includeSubfolders }.toSet()
        assertEquals(setOf("Films/Empty" to true, "Films/New" to true, "Films/Old" to true, "Films" to false), made)
    }

    @Test fun aWholeFolderIsQueuedForDownload() {
        services.startServer()
        onMain { vm.downloadDirectory("Films/New") }
        waitFor("queued, or an error") { vm.notice?.startsWith("Preparing") == false }
        val queued = runBlocking { DownloadStore.dao(app).observeRecent().first() }.filter { it.libraryId == id }
        assertEquals(vm.notice, setOf("Films/New/One.mp4" to 101L, "Films/New/Deep/Two.mp4" to 102L), queued.map { it.sourcePath to it.size }.toSet())
    }

    /** Back home a window or a download reads the drive itself; the explorer still shows the saved list, and says so. */
    @Test fun whatAnotherWindowReadsDoesNotChangeWhatTheExplorerSays() {
        services.startServer()
        browse("Films")
        assertTrue(vm.explorerSaved)
        services.stopServer()
        runCatching { runBlocking { vm.driveEntries("Films", withFiles = true) } }
        assertTrue("the explorer's list is still the saved one", vm.explorerSaved)
    }

    /** A library without the server reads the drive as before, and says so when the drive doesn't answer. */
    @Test fun withoutTheServerTheDriveItselfIsRead() {
        browse("Films")
        assertNotNull(vm.explorerMessage)
        assertTrue(vm.explorerEntries.isEmpty())
        assertTrue(runCatching { runBlocking { vm.driveEntries("Films", withFiles = true) } }.isFailure)
    }
}
