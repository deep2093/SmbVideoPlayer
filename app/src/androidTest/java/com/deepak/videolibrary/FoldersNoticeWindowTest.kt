package com.deepak.videolibrary

import android.app.Application
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.server.AttachmentStore
import com.deepak.videolibrary.server.FirstShare
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.AppRoot
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.WhatsNew
import com.skywing.api.LeftOut
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/** Phase 6C (D-206): the note about the folders waits until it can be read, and goes with OK. */
class FoldersNoticeWindowTest {
    @get:Rule val rule = appComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val services = ServiceLocator(app, "folders-notice-${UUID.randomUUID()}", SettingsStore(app))
    private val store = ViewModelStore()
    private val vm = LibraryViewModel(app, services).also { store.put("vm", it) }
    private val notes = app.getSharedPreferences("whats_new", Context.MODE_PRIVATE)
    private val notesSeen = notes.getString("seen", null)
    private val line = "Only on this device: Sample A."

    @After fun restore() {
        notes.edit().putString("seen", notesSeen).commit()
        services.serverAttachment.clear()
        closeAfterUse(vm, store, services)
    }

    private fun shows(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test fun theNoteWaitsUntilWhatsNewIsClosedAndGoesWithOk() {
        notes.edit().remove("seen").commit()
        services.serverAttachment.noteFolders(null, listOf(LeftOut("folder", "full", "f", "Sample A")))
        rule.setContent { MaterialTheme { AppRoot(vm) } }
        rule.waitUntil(15_000) { shows("Got it") }
        rule.waitForIdle()
        assertEquals("not behind the window", false, shows(line))
        rule.onNodeWithText("Got it").performClick()
        rule.waitUntil(15_000) { shows("Your folders") && shows(line) }
        rule.onNodeWithText("OK").performClick()
        rule.waitUntil(15_000) { !shows(line) }
        assertNull(services.serverAttachment.foldersNotice.value)
    }

    @Test fun aNoteIsShownOnceAlsoAfterARestart() {
        val prefs = app.getSharedPreferences("folders-notice-store-test", Context.MODE_PRIVATE)
        try {
            val first = AttachmentStore(prefs)
            first.noteFolders(null, emptyList())
            assertNull("no news, no note", first.foldersNotice.value)
            first.noteFolders(null, listOf(LeftOut("folder", "full", "f", "Sample A")))
            first.noteFolders(null, listOf(LeftOut("folder", "full", "g", "Sample B")))
            val both = "$line\n\nOnly on this device: Sample B."
            assertEquals("a second one stands below the first", both, first.foldersNotice.value)
            val restarted = AttachmentStore(prefs)
            assertEquals(both, restarted.foldersNotice.value)
            restarted.foldersNoticeSeen()
            assertNull(AttachmentStore(prefs).foldersNotice.value)
            restarted.noteFolders(FirstShare(1), emptyList())
            restarted.clear()
            assertNull(restarted.foldersNotice.value)
        } finally {
            app.deleteSharedPreferences("folders-notice-store-test")
        }
    }

    /** The notes have the folders in them, and are shown once more because of that. */
    @Test fun whatsNewTellsOfTheFolders() {
        assertEquals("Your folders on every device", WhatsNew.notes.first().first)
        assertEquals("2026-12-24-shared-folders", WhatsNew.RELEASE)
    }
}
