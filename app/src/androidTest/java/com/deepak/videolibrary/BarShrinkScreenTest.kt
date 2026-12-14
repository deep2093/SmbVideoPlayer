package com.deepak.videolibrary

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.AppRoot
import com.deepak.videolibrary.ui.BarShrink
import com.deepak.videolibrary.ui.LibraryViewModel
import kotlinx.coroutines.runBlocking
import java.util.UUID
import com.deepak.videolibrary.ui.FloatingLibraryNavigation
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The shrinking bottom bar (owner, 2026-12-15): a page scrolled down shrinks it to one pill; a tap brings it back. */
class BarShrinkScreenTest {
    @get:Rule val rule = createComposeRule()

    private val labels = listOf("Phone", "Folders", "Videos")
    private val icons = listOf(Icons.Outlined.PhoneAndroid, Icons.Outlined.Folder, Icons.Outlined.VideoLibrary)

    @Test fun shrunkShowsOnlyThePageYouAreOnAndATapBringsTheWholeBarBack() {
        var shrunk by mutableStateOf(true)
        rule.setContent {
            VideoLibraryTheme {
                FloatingLibraryNavigation(1, labels, icons, shrunk = shrunk, onExpand = { shrunk = false }) {}
            }
        }
        rule.onAllNodesWithText("Folders").assertCountEquals(1)
        rule.onAllNodesWithText("Phone").assertCountEquals(0)
        rule.onNodeWithText("Folders").performClick()
        rule.waitForIdle()
        assertFalse(shrunk)
        labels.forEach { rule.onAllNodesWithText(it).assertCountEquals(1) }
    }

    @Test fun scrollingAListDownShrinksItAndBackUpRestoresIt() {
        val bar = BarShrink(threshold = 40f)
        rule.setContent {
            Box(Modifier.fillMaxSize().nestedScroll(bar.connection)) {
                LazyColumn(Modifier.fillMaxSize().testTag("list")) {
                    items(200) { Text("Row $it", Modifier.height(48.dp)) }
                }
            }
        }
        rule.onNodeWithTag("list").performTouchInput { swipeUp() }
        rule.runOnIdle { assertTrue(bar.shrunk) }
        rule.onNodeWithTag("list").performTouchInput { swipeDown() }
        rule.runOnIdle { assertFalse(bar.shrunk) }
    }

    @Test fun theWholeBarComesBackWhenAnotherPageOpens() = runBlocking<Unit> {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val services = ServiceLocator(app, "bar-shrink-test-${UUID.randomUUID()}", SettingsStore(app))
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
        })[LibraryViewModel::class.java]
        val visible = mutableStateOf(true)
        try {
            repeat(80) { i ->
                services.db.dao().insertVideo(VideoEntity(relativePath = "Test/Clip%03d.mp4".format(i), name = "Clip%03d.mp4".format(i),
                    parentDir = "Test", size = 1, modified = 1, groupKey = "x", lastSeenSession = 1, addedAt = 1))
            }
            rule.setContent { if (visible.value) MaterialTheme { AppRoot(vm) } }
            rule.onAllNodesWithText("Videos").onLast().performClick()
            rule.waitUntil(15000) { rule.onAllNodesWithText("Clip000", substring = true).fetchSemanticsNodes().isNotEmpty() }
            mainWindow().performTouchInput { swipeUp(startY = height * 0.7f, endY = height * 0.3f) }
            rule.waitForIdle()
            rule.onAllNodesWithText("Phone").assertCountEquals(0)
            // Another page in the same section (Downloads here; a folder or a Folders tab alike): the whole bar is back.
            rule.runOnIdle { vm.downloadsOpen = true }
            rule.waitForIdle()
            rule.onAllNodesWithText("Phone").assertCountEquals(1)
        } finally {
            rule.runOnIdle { visible.value = false }
            rule.waitForIdle()
            owner.viewModelStore.clear()
            services.db.close()
        }
    }

    /** The app's own window: on a fresh install a first-start pop-up is a second window over it. */
    private fun mainWindow() = rule.onAllNodes(isRoot()).onFirst()
}
