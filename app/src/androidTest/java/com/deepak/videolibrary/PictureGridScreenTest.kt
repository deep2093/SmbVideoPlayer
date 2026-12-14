package com.deepak.videolibrary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.deepak.videolibrary.ui.POSTER_MIN_WIDTH
import com.deepak.videolibrary.ui.PictureGrid
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Change cover's results (design phase, owner 2026-12-14): tap a picture to choose it; one short line under each. */
class PictureGridScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun tappingAPictureChoosesIt() {
        var chosen: String? = null
        rule.setContent {
            VideoLibraryTheme {
                PictureGrid(
                    items = listOf("First", "Second", "Third"), minWidth = POSTER_MIN_WIDTH, aspect = 2f / 3f, enabled = true,
                    picture = { _, modifier -> Box(modifier.background(Color.Gray)) },
                    caption = { "$it · ThePornDB" }, onChoose = { chosen = it },
                )
            }
        }
        rule.onNodeWithText("Second · ThePornDB").assertExists()
        rule.onNodeWithText("Choose").assertDoesNotExist()
        rule.onNodeWithContentDescription("Use this picture: Second · ThePornDB").performClick()
        rule.runOnIdle { assertEquals("Second", chosen) }
    }

    // Review finding 2: a result with no picture can't be chosen, as the old disabled button did.
    @Test fun aResultWithNoPictureCannotBeChosen() {
        rule.setContent {
            VideoLibraryTheme {
                PictureGrid(
                    items = listOf("First", "Second"), minWidth = POSTER_MIN_WIDTH, aspect = 2f / 3f, enabled = true,
                    picture = { _, modifier -> Box(modifier.background(Color.Gray)) },
                    caption = { it }, onChoose = {}, isChoosable = { it != "Second" },
                )
            }
        }
        rule.onNodeWithContentDescription("Use this picture: First").assertIsEnabled()
        rule.onNodeWithContentDescription("Use this picture: Second").assertIsNotEnabled()
    }
}
