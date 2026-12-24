package com.deepak.videolibrary

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import com.deepak.videolibrary.data.FolderMembers
import com.deepak.videolibrary.data.OriginalRootStore
import com.deepak.videolibrary.data.OwnFolder
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.data.VirtualGroups
import com.deepak.videolibrary.data.VirtualSet
import com.deepak.videolibrary.data.groupByNames
import com.deepak.videolibrary.files.TransferWorker
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.ui.FileClipboardBar
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.deepak.videolibrary.ui.VideosScreen
import com.deepak.videolibrary.ui.themeFamilies
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/**
 * "Merge into…" asks where (owner, 2026-12-17: "it should show me or ask me to in which section of folder section i want
 * to add ... and if any of those folder already have folders inside then ask me in which folder"): the section, the
 * folder, then a folder inside it. A selected folder counts too; before, it was left out without a word.
 */
class MergeWindowTest {
    @get:Rule val rule = appComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val id = "merge-${UUID.randomUUID()}"

    /** A drive of this test's own, so its folder lists are nobody else's; nothing answers at this address. */
    private val settings = SettingsStore(object : ContextWrapper(app) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = app.getSharedPreferences("$id-$name", mode)
    }).apply { save(SmbSettings(host = "127.0.0.1", share = id)) }
    private val services = ServiceLocator(app, id, settings)
    private val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    private val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
    })[LibraryViewModel::class.java]
    private val drive = vm.namespace.value

    @Before fun aFewVideos() {
        runBlocking {
            for (path in listOf("Films/Comedy - Top.mp4", "Films/New/Drama - One.mp4", "Films/New/Deep/Drama - Two.mp4", "Films/Old/Action - Three.mp4")) {
                services.db.dao().insertVideo(
                    VideoEntity(
                        relativePath = path, name = path.substringAfterLast('/'), parentDir = path.substringBeforeLast('/', ""), size = 100,
                        modified = 1, groupKey = "Sample", thumbStatus = "DONE", lastSeenSession = 0, addedAt = 1,
                    ),
                )
            }
        }
    }

    @After fun forget() {
        WorkManager.getInstance(app).cancelUniqueWork(TransferWorker.name(id))
        OriginalRootStore(app).save(drive, emptyList())
        services.stopServer()
        services.serverAttachment.clear()
        closeAfterUse(vm, owner.viewModelStore, services)
        app.deleteSharedPreferences("$id-smb_settings")
    }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun select(vararg paths: String) = onMain { paths.forEach { vm.toggleSelected(it, "explorer", directory = !it.endsWith(".mp4")) } }

    private fun waitFor(what: String, condition: () -> Boolean) = rule.waitUntil(what, 30_000) { condition() }

    /** What is saved once everything asked for until now is done. */
    private fun sets(): List<VirtualSet> = runBlocking { services.folders.later { services.folders.virtualNow() }.await() }
    private fun virtual(id: String): VirtualSet = sets().first { it.id == id }
    private fun own(id: String): OwnFolder = runBlocking { services.folders.later { services.folders.customNow() }.await() }.first { it.id == id }

    /** The name folders of a Virtual folder as its page shows them. */
    private fun shownIn(set: VirtualSet): Map<String, List<String>> = runBlocking {
        VirtualGroups.build(set, vm.virtualSetVideos(set).first()).associate { group -> group.title to group.videos.map { it.relativePath } }
    }

    // ---- Where things go ----

    @Test fun aFolderGoesIntoAVirtualFolder() {
        val movies = onMain { vm.createVirtualSet("Movies")!! }
        select("Films/New")
        onMain { vm.mergeIntoVirtual(movies) }
        waitFor("it is added") { vm.notice == "Added 1 folder to Movies." }
        assertEquals(listOf("Films/New"), virtual(movies).folders)
        assertEquals(mapOf("Drama" to listOf("Films/New/Drama - One.mp4", "Films/New/Deep/Drama - Two.mp4")), shownIn(virtual(movies)))
        assertEquals("the selection is done with", emptySet<String>(), vm.selectedPaths)
    }

    @Test fun whatAVirtualFolderHasStaysInIt() {
        val movies = onMain { vm.createVirtualSet("Movies")!!.also { vm.setVirtualSetMembers(it, FolderMembers(emptyList(), emptyList()), FolderMembers(listOf("Films/Old"), emptyList())) } }
        select("Films/Comedy - Top.mp4")
        onMain { vm.mergeIntoVirtual(movies) }
        waitFor("it is added") { vm.notice == "Added 1 video to Movies." }
        assertEquals(setOf("Action", "Comedy"), shownIn(virtual(movies)).keys)
    }

    @Test fun aVideoGoesIntoTheNameFolderChosen() {
        val movies = onMain { vm.createVirtualSet("Movies")!!.also { vm.setVirtualSetMembers(it, FolderMembers(emptyList(), emptyList()), FolderMembers(listOf("Films/Old"), emptyList())) } }
        select("Films/Comedy - Top.mp4")
        onMain { vm.mergeIntoVirtual(movies, "Action") }
        waitFor("it is added") { vm.notice == "Added 1 video to Movies › Action. Your other folders file it under Action too." }
        assertEquals(mapOf("Action" to listOf("Films/Old/Action - Three.mp4", "Films/Comedy - Top.mp4")), shownIn(virtual(movies)))
    }

    /** A Custom folder shows its drive folders as cards, so a folder's videos go into a name folder one by one. */
    @Test fun aFoldersVideosGoIntoANameFolderOfACustomFolder() {
        val mine = onMain { vm.createOwnFolder("Mine")!!.also { vm.setOwnFolderMembers(it, FolderMembers(emptyList(), emptyList()), FolderMembers(emptyList(), listOf("Films/Old/Action - Three.mp4"))) } }
        select("Films/New")
        onMain { vm.mergeIntoCustom(mine, "Action") }
        waitFor("it is added") { vm.notice == "Added 1 folder to Mine › Action. Your other folders file them under Action too." }
        val groups = runBlocking { groupByNames(vm.ownFolderFiles(own(mine)), vm.customGrouping) }
        assertEquals(
            mapOf("action" to setOf("Films/Old/Action - Three.mp4", "Films/New/Drama - One.mp4", "Films/New/Deep/Drama - Two.mp4")),
            groups.mapValues { (_, videos) -> videos.map { it.relativePath }.toSet() },
        )
    }

    /** Nothing can be filed under a name for videos the library doesn't know yet: it says so and changes nothing. */
    @Test fun aNameFolderNeedsVideosTheLibraryKnows() {
        val movies = onMain { vm.createVirtualSet("Movies")!!.also { vm.setVirtualSetMembers(it, FolderMembers(emptyList(), emptyList()), FolderMembers(listOf("Films/Old"), emptyList())) } }
        select("Films/Unseen")
        onMain { vm.mergeIntoVirtual(movies, "Action") }
        waitFor("it says so") { vm.notice?.startsWith("No videos are known in there yet") == true }
        assertEquals(listOf("Films/Old"), virtual(movies).folders)
        assertEquals(setOf("Films/Unseen"), vm.selectedPaths)
    }

    @Test fun aFolderBecomesACardInACustomFolder() {
        val mine = onMain { vm.createOwnFolder("Mine")!! }
        select("Films/New", "Films/Comedy - Top.mp4")
        onMain { vm.mergeIntoCustom(mine) }
        waitFor("it is added") { vm.notice == "Added 1 folder and 1 video to Mine." }
        assertEquals(listOf("Films/New") to listOf("Films/Comedy - Top.mp4"), own(mine).let { it.folders to it.files })
    }

    /** More than a folder can hold: nothing is left out without a word, and what was ticked stays ticked. */
    @Test fun tooManyAtOnceChangesNothing() {
        val movies = onMain { vm.createVirtualSet("Movies")!!.also { vm.setVirtualSetMembers(it, FolderMembers(emptyList(), emptyList()), FolderMembers(listOf("Films/Old"), emptyList())) } }
        val many = (1..501).map { "Many/$it.mp4" }.toTypedArray()
        select(*many)
        onMain { vm.mergeIntoVirtual(movies) }
        waitFor("it says so") { vm.notice?.startsWith("Movies can hold up to") == true }
        assertEquals(listOf("Films/Old") to emptyList<String>(), virtual(movies).let { it.folders to it.files })
        assertEquals(501, vm.selectedPaths.size)
    }

    @Test fun aNewFolderTakesTheSelectionAndAnExistingNameIsThatFolder() {
        select("Films/New")
        onMain { vm.mergeIntoNewFolder(section = 1, name = "Fresh") }
        waitFor("it is added") { vm.notice == "Added 1 folder to Fresh." }
        select("Films/Old")
        onMain { vm.mergeIntoNewFolder(section = 1, name = "fresh") }
        waitFor("it is added to the same one") { sets().singleOrNull()?.folders?.size == 2 }
        val fresh = sets().single()
        select("Films/Comedy - Top.mp4")
        onMain { vm.mergeIntoNewFolder(section = 1, name = "Inside", parentId = fresh.id) }
        waitFor("a folder inside it") { sets().any { it.parentId == fresh.id && it.files == listOf("Films/Comedy - Top.mp4") } }
    }

    // ---- Original folders: the real files ----

    @Test fun originalFoldersQueueAMoveOnTheDrive() {
        select("Films/Comedy - Top.mp4")
        onMain { vm.mergeIntoOriginal("Films/Old", move = true) }
        assertEquals("1 file operation(s) queued. You can keep using the app.", vm.notice)
        assertEquals(1, WorkManager.getInstance(app).getWorkInfosForUniqueWork(TransferWorker.name(id)).get().size)
        assertEquals(emptySet<String>(), vm.selectedPaths)
    }

    @Test fun aFolderCannotGoInsideItself() {
        select("Films/New")
        for (place in listOf("Films/New", "Films/New/Deep")) {
            onMain { vm.mergeIntoOriginal(place, move = true) }
            assertEquals("A folder can't go inside itself. Choose another folder.", vm.notice)
        }
        assertEquals(0, WorkManager.getInstance(app).getWorkInfosForUniqueWork(TransferWorker.name(id)).get().size)
        assertEquals(setOf("Films/New"), vm.selectedPaths)
    }

    /** After a move on the drive the folder sections still show what they did. */
    @Test fun theFolderSectionsFollowAMove() {
        val movies = onMain { vm.createVirtualSet("Movies")!!.also { vm.setVirtualSetMembers(it, FolderMembers(emptyList(), emptyList()), FolderMembers(listOf("Films/New"), listOf("Films/Comedy - Top.mp4"))) } }
        val mine = onMain { vm.createOwnFolder("Mine")!!.also { vm.setOwnFolderMembers(it, FolderMembers(emptyList(), emptyList()), FolderMembers(listOf("Films/New/Deep"), listOf("Films/New/Drama - One.mp4"))) } }
        onMain { vm.setOriginalRoots(listOf("Films/New", "Films/Old")) }
        waitFor("both are listed") { vm.originalRoots.value.size == 2 }
        onMain { services.moveInFolderLists(drive, "Films/New", "Films/Old/New") }
        runBlocking { services.folders.later { services.folders.moved("Films/New", "Films/Old/New") }.await() }
        assertEquals(listOf("Films/Old/New") to listOf("Films/Comedy - Top.mp4"), virtual(movies).let { it.folders to it.files })
        assertEquals(listOf("Films/Old/New/Deep") to listOf("Films/Old/New/Drama - One.mp4"), own(mine).let { it.folders to it.files })
        // It lies in another folder of the list now, which shows it.
        waitFor("the page follows") { vm.originalRoots.value == listOf("Films/Old") }
    }

    // ---- The window ----

    private fun openTheWindow() {
        waitForText("Merge into…")
        rule.onNodeWithText("Merge into…").performClick()
        waitForText("Where do you want it?")
    }

    private fun waitForText(text: String) = waitFor("'$text' shows") { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun itAsksForTheSectionTheFolderAndTheFolderInside() {
        val movies = onMain { vm.createVirtualSet("Movies")!!.also { vm.setVirtualSetMembers(it, FolderMembers(emptyList(), emptyList()), FolderMembers(listOf("Films/Old"), emptyList())) } }
        onMain { vm.createVirtualSet("Best", parentId = movies) }
        rule.setContent { VideoLibraryTheme { FileClipboardBar(vm) } }
        select("Films/Comedy - Top.mp4")
        openTheWindow()
        rule.onNodeWithText("1 video selected").assertIsDisplayed()
        rule.onNodeWithText("Virtual folders").performClick()
        waitForText("2 folders inside")
        rule.onNodeWithText("Movies").performClick()
        waitForText("Action")
        rule.onNodeWithText("Put it in Movies").assertIsDisplayed()
        rule.onNodeWithText("Best").assertIsDisplayed()
        // One step back, and in again.
        rule.onNodeWithContentDescription("Back").performClick()
        waitForText("2 folders inside")
        rule.onNodeWithText("Movies").performClick()
        waitForText("Action")
        rule.onNodeWithText("Action").performClick()
        waitFor("it is added") { vm.notice == "Added 1 video to Movies › Action. Your other folders file it under Action too." }
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodesWithText("Put it in Movies").fetchSemanticsNodes().size)
    }

    @Test fun aFolderWithNothingInsideTakesItAtOnce() {
        val mine = onMain { vm.createOwnFolder("Mine")!! }
        rule.setContent { VideoLibraryTheme { FileClipboardBar(vm) } }
        select("Films/New")
        openTheWindow()
        rule.onNodeWithText("Custom folders").performClick()
        waitForText("Empty")
        rule.onNodeWithText("Mine").performClick()
        waitFor("it is added") { vm.notice == "Added 1 folder to Mine." }
        assertEquals(listOf("Films/New"), own(mine).folders)
    }

    @Test fun aNewFolderIsNamedInTheWindow() {
        rule.setContent { VideoLibraryTheme { FileClipboardBar(vm) } }
        select("Films/New")
        openTheWindow()
        rule.onNodeWithText("Virtual folders").performClick()
        rule.onNodeWithText("New folder").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("Fresh")
        rule.onNodeWithText("Create").performClick()
        waitFor("it is added") { vm.notice == "Added 1 folder to Fresh." }
        assertEquals(listOf("Fresh" to listOf("Films/New")), sets().map { it.name to it.folders })
    }

    /** The drive doesn't answer here: the window says so, and there is nothing to press that would move a file. */
    @Test fun originalFoldersWaitForTheDrive() {
        onMain { vm.setOriginalRoots(listOf("Films")) }
        rule.setContent { VideoLibraryTheme { FileClipboardBar(vm) } }
        select("Films/Comedy - Top.mp4")
        openTheWindow()
        rule.onNodeWithText("Original folders").performClick()
        waitForText("Films")
        rule.onNodeWithText("Films").performClick()
        waitForText("Try again")
        rule.onNodeWithText("Move here").assertIsNotEnabled()
        rule.onNodeWithText("Copy here").assertIsNotEnabled()
    }

    /** Away from home the files can't be moved, but the app's own folders can be filled. */
    @Test fun awayFromTheDriveOriginalFoldersAreNotOffered() {
        services.startServer()
        onMain { vm.setOriginalRoots(listOf("Films/Old")) }
        rule.setContent { VideoLibraryTheme { FileClipboardBar(vm) } }
        select("Films/New")
        openTheWindow()
        // The app finds out with the first list it asks for, as here.
        rule.onNodeWithText("Original folders").performClick()
        waitForText("Old")
        rule.onNodeWithText("Old").performClick()
        waitForText("Needs the drive: at home, or away with Remote access on")
        rule.onNodeWithText("Move here").assertIsNotEnabled()
        rule.onNodeWithText("Copy here").assertIsNotEnabled()
        repeat(2) { rule.onNodeWithContentDescription("Back").performClick() }
        rule.onNodeWithText("Original folders").assertIsNotEnabled()
        rule.onNodeWithText("Virtual folders").assertIsEnabled()
        rule.onNodeWithText("Custom folders").assertIsEnabled()
    }

    @Test fun theVideosPageAsksTheSame() {
        rule.setContent { VideoLibraryTheme { VideosScreen(vm, rememberLazyGridState(), onPlay = { _, _ -> }) } }
        onMain { vm.toggleSelected("Films/Comedy - Top.mp4") }
        waitFor("the selection's bar shows") { rule.onAllNodesWithContentDescription("More selection actions").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("More selection actions").performClick()
        openTheWindow()
    }

    /** Every theme, by day and by night. With `-e mergePictures true` each step's picture is kept for looking at. */
    @Test fun everyLookShowsEveryStep() {
        val movies = onMain { vm.createVirtualSet("Movies")!!.also { vm.setVirtualSetMembers(it, FolderMembers(emptyList(), emptyList()), FolderMembers(listOf("Films"), emptyList())) } }
        onMain { vm.createVirtualSet("Best", parentId = movies) }
        onMain { vm.createVirtualSet("Holidays") }
        onMain { vm.setOriginalRoots(listOf("Films")) }
        select("Films/Comedy - Top.mp4")
        val pictures = InstrumentationRegistry.getArguments().getString("mergePictures") == "true"
        val output = File(app.getExternalFilesDir(null), "merge-window").apply { if (pictures) mkdirs() }
        val prefs = app.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        val before = prefs.getString("theme", null) to prefs.getString("theme_mode", null)
        val look = mutableStateOf("")
        fun keep(step: String) {
            if (!pictures) return
            rule.waitForIdle()
            Thread.sleep(500)
            instrumentation.uiAutomation.takeScreenshot()?.let { picture ->
                File(output, "${look.value}-$step.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        try {
            rule.setContent { if (look.value.isNotEmpty()) key(look.value) { VideoLibraryTheme { FileClipboardBar(vm) } } }
            for (family in themeFamilies) for (day in listOf(true, false)) {
                prefs.edit().putString("theme", family.key).putString("theme_mode", if (day) "DAY" else "NIGHT").commit()
                rule.runOnIdle { look.value = family.key + if (day) "-day" else "-night" }
                openTheWindow()
                for (section in listOf("Virtual folders", "Custom folders", "Original folders")) rule.onNodeWithText(section).assertIsDisplayed()
                keep("1-section")
                rule.onNodeWithText("Virtual folders").performClick()
                waitForText("4 folders inside")
                rule.onNodeWithText("New folder").assertIsDisplayed()
                keep("2-folder")
                rule.onNodeWithText("Movies").performClick()
                waitForText("Comedy")
                for (row in listOf("Put it in Movies", "New folder inside", "Best", "Action", "Drama")) rule.onNodeWithText(row).assertIsDisplayed()
                keep("3-inside")
                repeat(2) { rule.onNodeWithContentDescription("Back").performClick() }
                rule.onNodeWithText("Original folders").performClick()
                waitForText("Films")
                rule.onNodeWithText("Films").performClick()
                waitForText("Try again")
                for (button in listOf("Move here", "Copy here")) rule.onNodeWithText(button).assertIsDisplayed()
                keep("4-original")
                rule.onNodeWithContentDescription("Close").performClick()
            }
        } finally {
            prefs.edit().apply {
                before.first?.let { putString("theme", it) } ?: remove("theme")
                before.second?.let { putString("theme_mode", it) } ?: remove("theme_mode")
            }.commit()
        }
    }
}
