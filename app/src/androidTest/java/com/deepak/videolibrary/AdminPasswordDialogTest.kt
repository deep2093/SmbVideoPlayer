package com.deepak.videolibrary

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.server.REMEMBER_TICK
import com.deepak.videolibrary.server.SAVED_NO_LONGER_WORKS
import com.deepak.videolibrary.server.SCREEN_LOCK_LINE
import com.deepak.videolibrary.server.TypedAsk
import com.deepak.videolibrary.server.TypedExtra
import com.deepak.videolibrary.ui.AdminPasswordDialog
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The one dialog that asks for the server's admin password (Build 2, design 5.2). */
class AdminPasswordDialogTest {
    @get:Rule val rule = createComposeRule()
    private val unlocks = mutableListOf<Pair<String, Boolean>>()
    private var cancels = 0

    private fun show(ask: TypedAsk, sending: Boolean = false) = rule.setContent {
        VideoLibraryTheme {
            AdminPasswordDialog(ask, sending, onUnlock = { chars, remember -> unlocks += String(chars) to remember }, onCancel = { cancels++ })
        }
    }

    @Test fun tickBoxShowsWhenReady() {
        show(TypedAsk(TypedExtra.TICK_BOX, null))
        rule.onNodeWithText(REMEMBER_TICK).assertIsDisplayed().assertIsOff().assertHeightIsAtLeast(48.dp)
        rule.onAllNodesWithText(SCREEN_LOCK_LINE).assertCountEquals(0)
    }

    @Test fun screenLockLineInsteadOfTheTickBox() {
        show(TypedAsk(TypedExtra.SCREEN_LOCK_LINE, null))
        rule.onNodeWithText(SCREEN_LOCK_LINE).assertIsDisplayed()
        rule.onAllNodesWithText(REMEMBER_TICK).assertCountEquals(0)
    }

    @Test fun nothingExtraWhenThePhoneCant() {
        show(TypedAsk(TypedExtra.NONE, null))
        rule.onAllNodesWithText(REMEMBER_TICK).assertCountEquals(0)
        rule.onAllNodesWithText(SCREEN_LOCK_LINE).assertCountEquals(0)
    }

    @Test fun unlockPassesTheTick() {
        show(TypedAsk(TypedExtra.TICK_BOX, null))
        rule.onNodeWithText("Unlock").assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performTextInput("sample")
        rule.onNodeWithText(REMEMBER_TICK).performClick().assertIsOn()
        rule.onNodeWithText("Unlock").performClick()
        rule.runOnIdle { assertEquals(listOf("sample" to true), unlocks) }
        // The field is empty again: nothing typed stays on the screen.
        rule.onNodeWithText("Unlock").assertIsNotEnabled()
    }

    @Test fun noteShowsAboveTheField() {
        show(TypedAsk(TypedExtra.TICK_BOX, SAVED_NO_LONGER_WORKS))
        val note = rule.onNodeWithText(SAVED_NO_LONGER_WORKS).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val field = rule.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        assertEquals(true, note.bottom <= field.top)
    }

    @Test fun unlockWaitsWhileTheServerIsAsked() {
        show(TypedAsk(TypedExtra.NONE, null), sending = true)
        rule.onNode(hasSetTextAction()).performTextInput("sample")
        rule.onNodeWithText("Unlock").assertIsNotEnabled()
        rule.onNodeWithText("Cancel").performClick()
        rule.runOnIdle { assertEquals(1, cancels) }
    }
}
