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
import com.deepak.videolibrary.ui.BarShrink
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
}
