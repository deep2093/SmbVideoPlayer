package com.deepak.videolibrary

import android.content.res.Configuration
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.deepak.videolibrary.ui.AdaptiveToolbarActions
import com.deepak.videolibrary.ui.IconAction
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Rule
import org.junit.Test

/** The owner's design request (2026-12-14): a top bar shows its main action and ⋮, on tablets too. */
class ToolbarFoldTest {
    @get:Rule val rule = createComposeRule()

    @Test fun aTabletFoldsTheExtraButtonsIntoMore() {
        rule.setContent {
            val tablet = Configuration(LocalConfiguration.current).apply { screenWidthDp = 1000 }
            CompositionLocalProvider(LocalConfiguration provides tablet) {
                VideoLibraryTheme {
                    Row {
                        AdaptiveToolbarActions {
                            IconAction(Icons.Filled.Add, "Add folders", primary = true, onClick = {})
                            IconAction(Icons.Filled.PlayArrow, "Play all", onClick = {})
                        }
                    }
                }
            }
        }
        rule.onNodeWithContentDescription("Add folders").assertExists()
        rule.onNodeWithContentDescription("Play all").assertDoesNotExist()
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Play all").assertExists()
    }
}
