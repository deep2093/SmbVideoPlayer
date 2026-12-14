package com.deepak.videolibrary

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.FileActionsMenu
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/** The owner's design request (2026-12-14): long-press menus show at most five lines, the rest behind "More…". */
class CompactMenuScreenTest {
    @get:Rule val rule = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val services = ServiceLocator(app, "compact-menu-${UUID.randomUUID()}", SettingsStore(app))
    private val vm = ViewModelProvider(object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
    })[LibraryViewModel::class.java]

    private fun shows(vararg lines: String) = lines.forEach { rule.onNodeWithText(it).assertExists() }
    private fun hides(vararg lines: String) = lines.forEach { rule.onNodeWithText(it).assertDoesNotExist() }

    @Test fun aVideosMenuShowsFourLinesThenMore() {
        rule.setContent {
            VideoLibraryTheme {
                FileActionsMenu(expanded = true, dismiss = {}, vm = vm, path = "Films/Sample.mp4", onPlayFromStart = {}, onChangeCover = {})
            }
        }
        shows("Play from start", "Change cover", "Download", "Select", "More…")
        hides("Play", "Details", "Rename")
        rule.onNodeWithText("More…").performClick()
        shows("Back", "Details", "Rename")
        hides("Download", "Change cover")
        rule.onNodeWithText("Back").performClick()
        shows("Download")
    }

    @Test fun anOriginalFoldersMenuHasOneRemoveLine() {
        rule.setContent {
            VideoLibraryTheme {
                FileActionsMenu(
                    expanded = true, dismiss = {}, vm = vm, path = "Films", directory = true,
                    onChangeCover = {}, onSelect = {}, onFetchPosters = {}, onFetchScenes = {}, onRemoveFromList = {},
                )
            }
        }
        shows("Change cover", "Fetch posters", "Fetch scenes", "Download", "More…")
        rule.onNodeWithText("More…").performClick()
        shows("Select", "Details", "Remove from list")
        hides("Delete (remove from this list)", "Take out of this list")
    }
}
