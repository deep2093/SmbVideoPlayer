package com.deepak.videolibrary

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.AppRoot
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.deepak.videolibrary.ui.WhatsNew
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.nio.ByteBuffer
import java.util.UUID

/** When the last film of a list is over the player closes by itself, as with Back (D-178). The whole app, with films of 6 s that are stored on the device. */
class AfterTheLastFilmTest {
    @get:Rule val rule = appComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val id = "the-end-${UUID.randomUUID()}"
    private val services = ServiceLocator(app, id, SettingsStore(app))
    private val store = ViewModelStore()
    private lateinit var vm: LibraryViewModel
    private val stored = mutableListOf<Uri>()
    private val visible = mutableStateOf(true)
    private var opened = false

    /** "What's new" would open over the page: its notes count as read, and what the device had is put back after. */
    private val notes = app.getSharedPreferences("whats_new", Context.MODE_PRIVATE)
    private val notesSeen = notes.getString("seen", null)

    @Before fun aLibrary() {
        notes.edit().putString("seen", WhatsNew.RELEASE).commit()
        onMain { vm = LibraryViewModel(app, services).also { store.put("vm", it) } }
    }

    @After fun forget() {
        if (opened) {
            rule.runOnIdle { visible.value = false }
            rule.waitForIdle()
        }
        closeAfterUse(vm, store, services)
        stored.forEach { app.contentResolver.delete(it, null, null) }
        if (notesSeen == null) notes.edit().remove("seen").commit() else notes.edit().putString("seen", notesSeen).commit()
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun waitFor(what: String, condition: () -> Boolean) = rule.waitUntil(what, 40_000) { condition() }

    private fun known(path: String, name: String, size: Long) = runBlocking {
        services.db.dao().insertVideo(
            VideoEntity(relativePath = path, name = name, parentDir = "Test", size = size, modified = 1, groupKey = "Test", lastSeenSession = 1, addedAt = 1),
        )
    }

    /** A film of 6 s on the device itself, and in the library. It is an upright one: for a wide one the player turns the screen, and this page with it. */
    private fun film(name: String) {
        val bytes = instrumentation.context.assets.open("sounds/Sample-three-sounds.mp4").use { it.readBytes() }
        // The way up stands in the head of the first track, the pictures: a quarter turn.
        val head = String(bytes, Charsets.ISO_8859_1).indexOf("tkhd")
        ByteBuffer.wrap(bytes, head + 44, 20).apply { listOf(0, 0x10000, 0, -0x10000, 0).forEach { putInt(it) } }
        val uri = app.contentResolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$id $name")
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        )!!
        stored += uri
        app.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        app.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        known(uri.toString(), name, bytes.size.toLong())
    }

    private fun shown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** Only the library has the bar with its sections: the player covers all of it. */
    private fun libraryIsBack() = shown("Folders")

    private fun opensThePlayerWith(name: String) {
        opened = true
        rule.setContent { if (visible.value) VideoLibraryTheme { AppRoot(vm) } }
        waitFor("$name is listed") { libraryIsBack() && shown(name) }
        rule.onAllNodesWithText(name, substring = true).onLast().performClick()
        waitFor("the player is open") { rule.onAllNodesWithContentDescription("Back to library").fetchSemanticsNodes().isNotEmpty() }
        assertFalse("the player covers the library", libraryIsBack())
    }

    /** A film tapped on the Videos page is a list of one. */
    @Test fun afterTheOnlyFilmTheLibraryIsBack() {
        film("Ending One.mp4")
        opensThePlayerWith("Ending One")
        waitFor("the library, after the film") { libraryIsBack() }
        assertNull(vm.notice)
    }

    @Test fun afterTheLastFilmOfAListTheLibraryIsBack() {
        film("Ending One.mp4")
        film("Ending Two.mp4")
        // What a search finds plays as a list.
        onMain { vm.query.value = "Ending" }
        opensThePlayerWith("Ending One")
        waitFor("the second film") { shown("Ending Two") }
        assertFalse("it plays in the player", libraryIsBack())
        waitFor("the library, after the second film") { libraryIsBack() }
    }

    // A long list: its first 100 films are read when it starts, the others when they are needed.

    private var list = emptyList<VideoEntity>()
    private var none = 0

    /** The one that isn't read at the start. */
    private var left = ""

    private fun aListWithOneFilmMoreThanIsRead() {
        val all = List(101) { "Test/Film%03d.mp4".format(it) }
        all.forEach { known(it, it.substringAfterLast('/'), size = 1) }
        onMain { vm.playLibrary("videos") { _, films -> list = films } }
        waitFor("the first 100 films") { list.size == 100 }
        assertTrue(vm.playbackHasMore)
        left = (all - list.map { it.relativePath }.toSet()).single()
    }

    private fun theLastFilmIsOver() = vm.nextPlaybackBatch(whenNone = { none++ }) { _, films -> list = films }

    @Test fun afterTheFirst100FilmsTheOthersCome() {
        aListWithOneFilmMoreThanIsRead()
        onMain { theLastFilmIsOver() }
        waitFor("the 101st film") { list.size == 1 }
        assertEquals(left, list.single().relativePath)
        assertEquals("the list isn't over", 0, none)
        onMain { theLastFilmIsOver() }
        assertEquals("now it is", 1, none)
        assertNull(vm.notice)
    }

    @Test fun filmsThatAreGoneByThenEndTheList() {
        aListWithOneFilmMoreThanIsRead()
        runBlocking { services.db.libraryState().deletePath(left) }
        onMain { theLastFilmIsOver() }
        waitFor("the end of the list") { none == 1 }
        assertEquals("nothing else plays", 100, list.size)
    }

    /** Next was pressed a moment before the film was over, and its films are still being read. */
    @Test fun theEndWaitsForFilmsThatAreBeingRead() {
        aListWithOneFilmMoreThanIsRead()
        runBlocking { services.db.libraryState().deletePath(left) }
        var atOnce = -1
        onMain {
            vm.nextPlaybackBatch { _, films -> list = films }
            theLastFilmIsOver()
            atOnce = none
        }
        assertEquals("not yet", 0, atOnce)
        waitFor("the end of the list") { none == 1 }
    }

    /** The player closes, and the library says why nothing else played. */
    @Test fun filmsThatCantBeReadEndTheListWithAWord() {
        aListWithOneFilmMoreThanIsRead()
        services.db.openHelper.writableDatabase.execSQL("DROP TABLE videos")
        onMain { theLastFilmIsOver() }
        waitFor("the end of the list") { none == 1 }
        assertEquals("Could not load the next videos.", vm.notice)
    }

    /** The player stays, on the film that is on the screen. */
    @Test fun nextWithoutAnyFilmsLeftDoesNothing() {
        aListWithOneFilmMoreThanIsRead()
        runBlocking { services.db.libraryState().deletePath(left) }
        onMain { vm.nextPlaybackBatch { _, films -> list = films } }
        waitFor("nothing more to read") { !vm.playbackHasMore }
        assertEquals(100, list.size)
        assertEquals(0, none)
    }
}
