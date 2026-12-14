package com.deepak.videolibrary

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.*
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.AppRoot
import com.deepak.videolibrary.ui.LibraryViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/** No side swipe between sections or Folders tabs (owner, 2026-12-15): only the tabs and the bottom bar change page. */
class SideSwipeTest {
    @get:Rule val rule = createComposeRule()

    @Test fun swipingSidewaysLeavesThePageAsItWas() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val services = ServiceLocator(app, "side-swipe-test-${UUID.randomUUID()}", SettingsStore(app))
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
        })[LibraryViewModel::class.java]
        val visible = mutableStateOf(true)
        try {
            rule.setContent { if (visible.value) MaterialTheme { AppRoot(vm) } }
            rule.waitForIdle()
            rule.onAllNodesWithText("Folders").onLast().performClick()
            rule.waitForIdle()
            val before = chosenTabs() to vm.foldersTab
            // Right from the first Folders tab used to go to Phone; left, to the next Folders tab.
            mainWindow().performTouchInput { swipeRight(startX = width * 0.15f, endX = width * 0.85f, durationMillis = 250) }
            rule.waitForIdle()
            assertEquals(before, chosenTabs() to vm.foldersTab)
            mainWindow().performTouchInput { swipeLeft(startX = width * 0.85f, endX = width * 0.15f, durationMillis = 250) }
            rule.waitForIdle()
            assertEquals(before, chosenTabs() to vm.foldersTab)
        } finally {
            rule.runOnIdle { visible.value = false }
            rule.waitForIdle()
            owner.viewModelStore.clear()
            services.db.close()
        }
    }

    /** The names of the chosen tabs on screen (the bottom bar's). */
    private fun chosenTabs(): List<String> = rule.onAllNodes(isSelected(), useUnmergedTree = false).fetchSemanticsNodes()
        .mapNotNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text } ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() }
        .sorted()

    /** The app's own window: on a fresh install a first-start pop-up is a second window over it. */
    private fun mainWindow() = rule.onAllNodes(isRoot()).onFirst()
}
