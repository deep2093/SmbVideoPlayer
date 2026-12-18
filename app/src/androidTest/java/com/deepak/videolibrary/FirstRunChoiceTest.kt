package com.deepak.videolibrary

import android.app.Application
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.deepak.videolibrary.ui.VideosScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/** Phase 4C: a new device's empty Videos page offers the two ways to set up; saved drive settings keep today's words. */
class FirstRunChoiceTest {
    @get:Rule val rule = appComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val id = "first-run-${UUID.randomUUID()}"
    private val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    private var services: ServiceLocator? = null
    private var model: LibraryViewModel? = null

    /** A library of this test's own, with [drive] saved as its drive settings. */
    private fun library(drive: SmbSettings): LibraryViewModel {
        val settings = SettingsStore(object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = app.getSharedPreferences("$id-$name", mode)
        }).apply { save(drive) }
        val located = ServiceLocator(app, id, settings).also { services = it }
        return ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, located) as T
        })[LibraryViewModel::class.java].also { model = it }
    }

    @After fun forget() {
        val located = services ?: return
        closeAfterUse(model!!, owner.viewModelStore, located)
        app.deleteSharedPreferences("$id-smb_settings")
    }

    private fun shows(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test fun aNewDeviceIsOfferedBothWays() {
        val vm = library(SmbSettings())
        val opened = mutableListOf<String>()
        rule.setContent { VideoLibraryTheme { VideosScreen(vm, rememberLazyGridState(), onPlay = { _, _ -> }, onOpenSettings = { opened += it }) } }
        rule.waitUntil("the choice shows", 30_000) { shows("Set up SkyWing") }
        rule.onNodeWithText("Pair at home, on the same Wi-Fi as the server.").assertIsDisplayed()
        rule.onNodeWithText("Use a SkyWing Server").performClick()
        rule.onNodeWithText("Use a drive (SMB)").performClick()
        assertEquals(listOf("Server", "Drive"), opened)
        assertTrue("today's words are not shown with it", !shows("No videos yet. Add your server in Settings, then run a scan."))
    }

    @Test fun savedDriveSettingsKeepTodaysWords() {
        val vm = library(SmbSettings(host = "127.0.0.1", share = id))
        rule.setContent { VideoLibraryTheme { VideosScreen(vm, rememberLazyGridState(), onPlay = { _, _ -> }) } }
        rule.waitUntil("today's words show", 30_000) { shows("No videos yet. Add your server in Settings, then run a scan.") }
        assertTrue("no choice for a drive library", !shows("Set up SkyWing"))
    }
}
