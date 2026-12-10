package com.deepak.videolibrary

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.deepak.videolibrary.ui.PasswordPillField
import com.deepak.videolibrary.ui.VideoLibraryTheme
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test

/** The drive login's password box: hidden at first, shown and hidden again with the eye button. */
class PasswordFieldTest {
    @get:Rule val rule = createComposeRule()

    /** The text as drawn on screen (after the dots, if any), not the text typed. */
    private fun shownText(): String {
        val node = rule.onNodeWithContentDescription("Password").fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single().layoutInput.text.text
    }

    @Test fun aLongPasswordShowsWholeInANarrowBox() {
        val long = "a-long-password-with-many-characters-1234567890"
        rule.setContent {
            VideoLibraryTheme {
                var text by remember { mutableStateOf(long) }
                PasswordPillField(value = text, onValueChange = { text = it }, label = "Password", modifier = Modifier.width(160.dp))
            }
        }
        rule.onNodeWithContentDescription("Show password").performClick()
        rule.waitForIdle()
        val node = rule.onNodeWithContentDescription("Password").fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        assertEquals(long, layout.layoutInput.text.text)
        assertFalse("the shown password is cut off", layout.hasVisualOverflow)
    }

    @Test fun theEyeButtonShowsAndHidesThePassword() {
        rule.setContent {
            VideoLibraryTheme {
                var text by remember { mutableStateOf("example") }
                PasswordPillField(value = text, onValueChange = { text = it }, label = "Password")
            }
        }
        rule.waitForIdle()
        assertNotEquals("example", shownText())

        rule.onNodeWithContentDescription("Show password").performClick()
        rule.waitForIdle()
        assertEquals("example", shownText())

        rule.onNodeWithContentDescription("Hide password").performClick()
        rule.waitForIdle()
        assertNotEquals("example", shownText())
    }
}
