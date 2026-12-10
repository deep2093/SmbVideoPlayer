package com.deepak.videolibrary

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.deepak.videolibrary.ui.PasswordPillField
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Rule
import org.junit.Test

/** The drive login's password box: hidden at first, shown and hidden again with the eye button. */
class PasswordFieldTest {
    @get:Rule val rule = createComposeRule()

    private val isPassword = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)
    private val isNotPassword = SemanticsMatcher.keyNotDefined(SemanticsProperties.Password)

    @Test fun theEyeButtonShowsAndHidesThePassword() {
        rule.setContent {
            VideoLibraryTheme {
                var text by remember { mutableStateOf("example") }
                PasswordPillField(value = text, onValueChange = { text = it }, label = "Password")
            }
        }
        rule.onNodeWithContentDescription("Password").assert(isPassword)

        rule.onNodeWithContentDescription("Show password").performClick()
        rule.onNodeWithContentDescription("Password").assert(isNotPassword)

        rule.onNodeWithContentDescription("Hide password").performClick()
        rule.onNodeWithContentDescription("Password").assert(isPassword)
    }
}
