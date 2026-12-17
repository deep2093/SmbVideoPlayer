package com.deepak.videolibrary

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.AppRoot
import com.deepak.videolibrary.ui.GlassSettings
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.LocalGlassSettings
import com.deepak.videolibrary.ui.LocalLibraryTheme
import com.deepak.videolibrary.ui.TOP_LINE_START_TAG
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.deepak.videolibrary.ui.rememberSleeves
import com.deepak.videolibrary.ui.themeFamilies
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/**
 * Owner, 2026-12-16, of the five handoff themes: "when scrolling up top header show scrolling doesnt take full screen
 * fix this too", of Videos in every theme "remove skywing logo in videos section on top left corner", and of Sugar Pop's
 * folder pocket "check this if its flicker fix it".
 */
class StudioFullScreenTest {
    @get:Rule val rule = createComposeRule()

    /** The search button, on Videos' top line in every theme. */
    private val searchButton = hasContentDescription("Search")

    /** The app's mark, which Videos carried at its top left until the owner had it taken away. */
    private val appMark = hasContentDescription("SkyWing icon")
    private val aVideo = hasText("Film", substring = true)

    /** The whole app in [key]'s night look over a library of 60 videos of its own. */
    private fun appIn(key: String, body: () -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val services = ServiceLocator(app, "studio-top-${UUID.randomUUID()}", SettingsStore(app))
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
        })[LibraryViewModel::class.java]
        // An unseen "What's new" would open over the page; what the device had is put back after.
        val notes = app.getSharedPreferences("whats_new", android.content.Context.MODE_PRIVATE)
        val notesSeen = notes.getString("seen", null)
        notes.edit().putString("seen", com.deepak.videolibrary.ui.WhatsNew.RELEASE).commit()
        val visible = mutableStateOf(true)
        try {
            runBlocking {
                repeat(60) { i ->
                    val name = "Film %03d.mp4".format(i)
                    services.db.dao().insertVideo(
                        VideoEntity(relativePath = "Films/$name", name = name, parentDir = "Films", size = 1, modified = 1, groupKey = "x", lastSeenSession = 1, addedAt = 1),
                    )
                }
            }
            val look = themeFamilies.first { it.key == key }.night
            rule.setContent {
                if (visible.value) VideoLibraryTheme {
                    CompositionLocalProvider(LocalLibraryTheme provides (lookNow ?: look), LocalGlassSettings provides GlassSettings()) { AppRoot(vm) }
                }
            }
            rule.waitUntil(15_000) {
                rule.onAllNodes(searchButton).fetchSemanticsNodes().isNotEmpty() && rule.onAllNodes(aVideo).fetchSemanticsNodes().isNotEmpty()
            }
            rule.waitForIdle()
            body()
        } finally {
            rule.runOnIdle { visible.value = false }
            rule.waitForIdle()
            if (notesSeen == null) notes.edit().remove("seen").commit() else notes.edit().putString("seen", notesSeen).commit()
            owner.viewModelStore.clear()
            services.db.close()
        }
    }

    /** With `-e studioShot true`: the screen as it is, kept in the app's own files for a look by eye. */
    private fun shot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("studioShot") != "true") return
        Thread.sleep(600)
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { bitmap ->
            File(app.getExternalFilesDir(null), "studio-$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** Another look in place of the one the app was opened in, for the pictures below. */
    private var lookNow by mutableStateOf<com.deepak.videolibrary.ui.LibraryTheme?>(null)

    /** Opt-in (`-e studioShot true`): the top of Videos in every look, to see by eye. */
    @Test fun theTopOfVideosInEveryLookByEye() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("studioShot") == "true")
        appIn("OCEAN") {
            for (family in themeFamilies) for (look in listOf(family.day, family.night)) {
                lookNow = look
                rule.waitForIdle()
                shot("top-${look.id}")
            }
            lookNow = null
        }
    }

    private fun searchPlace() = rule.onAllNodes(searchButton).onFirst().fetchSemanticsNode().boundsInRoot

    /** The buttons float over the list and stay where they are; the list goes on up under them, to the top of the window. */
    private fun theListScrollsTheWholeScreenIn(key: String) = appIn(key) {
        // Nothing at the top left: no mark, and no empty glass where it was.
        assertEquals("$key: no mark", 0, rule.onAllNodes(appMark).fetchSemanticsNodes().size)
        assertEquals("$key: no empty glass", 0, rule.onAllNodes(hasTestTag(TOP_LINE_START_TAG)).fetchSemanticsNodes().size)
        val before = searchPlace()
        shot("$key-top")
        rule.onRoot().performTouchInput { swipeUp(startY = height * 0.75f, endY = height * 0.25f) }
        rule.waitForIdle()
        shot("$key-scrolled")
        rule.onAllNodes(searchButton).onFirst().assertIsDisplayed()
        assertEquals("$key: the buttons stay put", before.top, searchPlace().top, 1f)
        val highest = rule.onAllNodes(aVideo).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        assertTrue("$key: a video lies above the buttons' line ($highest, ${before.bottom})", highest < before.bottom)
    }

    /** With no title at the top left of Videos, the search field brings its glass there and takes it away again. */
    @Test fun theSearchFieldOnVideosBringsItsGlassAndTakesItAway() = appIn("CINEMA_GLASS") {
        fun glass() = rule.onAllNodes(hasTestTag(TOP_LINE_START_TAG)).fetchSemanticsNodes().size
        assertEquals("no mark", 0, rule.onAllNodes(appMark).fetchSemanticsNodes().size)
        assertEquals("none before", 0, glass())
        rule.onAllNodes(searchButton).onFirst().performClick()
        rule.onNode(hasContentDescription("Close search")).assertIsDisplayed()
        assertEquals(1, glass())
        // Fading away, not gone at a stroke.
        rule.mainClock.autoAdvance = false
        rule.onNode(hasContentDescription("Close search")).performClick()
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("on its way out", 1, glass())
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals("gone again", 0, glass())
    }

    @Test fun redlineScrollsTheWholeScreen() = theListScrollsTheWholeScreenIn("REDLINE")
    @Test fun sugarPopScrollsTheWholeScreen() = theListScrollsTheWholeScreenIn("SUGAR_POP")
    @Test fun nightwaveScrollsTheWholeScreen() = theListScrollsTheWholeScreenIn("NIGHTWAVE")
    @Test fun fiestaScrollsTheWholeScreen() = theListScrollsTheWholeScreenIn("FIESTA")

    /** The themes that were not asked about are as they were: the top bar is part of the page and goes up with it. */
    @Test fun anEarlierThemeStillSlidesItsBarAwayAndHasNoMarkAndNoNameOnVideos() = appIn("OCEAN") {
        // No mark and no name: "SkyWing" is nowhere on the page, and "Videos" only on its tab.
        assertEquals(0, rule.onAllNodes(appMark).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodes(hasText("SkyWing")).fetchSemanticsNodes().size)
        assertEquals(1, rule.onAllNodes(hasText("Videos")).fetchSemanticsNodes().size)
        val before = searchPlace()
        rule.onRoot().performTouchInput { swipeUp(startY = height * 0.75f, endY = height * 0.25f) }
        rule.waitForIdle()
        val after = rule.onAllNodes(searchButton).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
        assertTrue("the bar went up with the page", after == null || after.top < before.top - 1f)
    }

    /** Sugar Pop's pocket: its side covers stay on show while the next ones are being read. */
    @Test fun aPocketsSideCoversStayUntilTheNextOnesAreRead() {
        val cover = File("cover.jpg")
        val first = listOf(File("a.jpg"), File("b.jpg"))
        val second = listOf(File("c.jpg"), cover, File("d.jpg"))
        val gate = CompletableDeferred<List<File>>()
        var reads = 0
        var key by mutableStateOf(1)
        var shown = emptyList<File>()
        rule.setContent { shown = rememberSleeves(cover, key) { if (++reads == 1) first else gate.await() } }
        rule.waitUntil(5_000) { shown == first }
        // The grid's key moves (a thumbnail was made): the old covers stay until the new ones are in.
        key = 2
        rule.waitUntil(5_000) { reads == 2 }
        rule.waitForIdle()
        assertEquals("still the covers that were showing", first, shown)
        gate.complete(second)
        // Two at most, and never the main cover again.
        rule.waitUntil(5_000) { shown == listOf(File("c.jpg"), File("d.jpg")) }
    }
}
