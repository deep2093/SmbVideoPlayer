package com.deepak.videolibrary

import android.app.Application
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.AppRoot
import com.deepak.videolibrary.ui.LibraryViewModel
import com.skywing.client.skywing.ImportSummary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/**
 * "Your watch history is on the server: 214 films." shows once, where it can be read. The rehearsal (2026-12-17) showed it
 * behind the "What's new" window, gone after eight seconds: just what the first start after the update would do.
 */
class HistoryNoticeTest {
    @get:Rule val rule = createComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val services = ServiceLocator(app, "notice-${UUID.randomUUID()}", SettingsStore(app))
    private val store = ViewModelStore()
    private val notes = app.getSharedPreferences("whats_new", Context.MODE_PRIVATE)
    private val notesSeen = notes.getString("seen", null)
    private val line = "Your watch history is on the server: 214 films."

    @After fun restore() {
        notes.edit().putString("seen", notesSeen).commit()
        services.serverAttachment.clear()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }
        services.db.close()
    }

    @Test fun theHistoryLineWaitsUntilWhatsNewIsClosed() {
        notes.edit().remove("seen").commit()
        services.serverAttachment.noteHistorySent(ImportSummary(214, 0, 0, emptyList()))
        val vm = LibraryViewModel(app, services).also { store.put("vm", it) }
        rule.setContent { MaterialTheme { AppRoot(vm) } }
        rule.waitUntil(15_000) { rule.onAllNodesWithText("Got it").fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        assertNull("not behind the window", vm.notice)
        assertEquals(line, services.serverAttachment.historyNotice.value)
        rule.onNodeWithText("Got it").performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithText(line).fetchSemanticsNodes().isNotEmpty() }
        assertNull("once", services.serverAttachment.historyNotice.value)
    }
}
