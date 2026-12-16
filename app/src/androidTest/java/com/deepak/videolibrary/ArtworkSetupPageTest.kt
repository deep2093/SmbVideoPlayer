package com.deepak.videolibrary

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.deepak.videolibrary.server.AdminGate
import com.deepak.videolibrary.server.AdminUnlockFlow
import com.deepak.videolibrary.server.PromptResult
import com.deepak.videolibrary.server.SavedAdminPassword
import com.deepak.videolibrary.server.SettingsWrite
import com.deepak.videolibrary.server.SetupActions
import com.deepak.videolibrary.server.SetupChoices
import com.deepak.videolibrary.server.SetupStep
import com.deepak.videolibrary.server.UnlockAvailability
import com.deepak.videolibrary.server.UnlockKeys
import com.deepak.videolibrary.ui.ArtworkSetupPage
import com.deepak.videolibrary.ui.ArtworkSetupState
import com.deepak.videolibrary.ui.LeaveGuard
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.skywing.api.KeyTestResult
import com.skywing.client.android.ByteStore
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import javax.crypto.SecretKey

/** The guided artwork setup on screen (Build 2, design 5.3 and 0), over a pretend server. */
class ArtworkSetupPageTest {
    @get:Rule val rule = createComposeRule()

    private val calls = mutableListOf<String>()
    private val keys = mutableSetOf("stashdb")
    private var startAnswers = ArrayDeque<SetupChoices?>()
    private var allowAnswers = ArrayDeque<SettingsWrite>()
    private var finishAnswers = ArrayDeque<SettingsWrite>()
    private var saveAnswers = ArrayDeque<ApiResult<*>>()
    private var testAnswer: ApiResult<KeyTestResult> = ApiResult.Ok(KeyTestResult(true, "Connected successfully."))
    private val finished = mutableListOf<SetupChoices>()
    private var finishHeld: CompletableDeferred<Unit>? = null
    private val start = SetupChoices(SceneMetadataSettings.STASHDB, true, setOf("original"), emptySet())

    private val actions = object : SetupActions {
        override suspend fun start(): SetupChoices? = if (startAnswers.isEmpty()) this@ArtworkSetupPageTest.start else startAnswers.removeFirst()
        override fun keySaved(provider: String) = provider in keys
        override suspend fun allow(): SettingsWrite {
            calls += "allow"
            return closing(allowAnswers.removeFirstOrNull() ?: SettingsWrite.Saved)
        }
        override suspend fun saveKey(provider: String, key: String): ApiResult<*> {
            calls += "save $provider $key"
            val answer = saveAnswers.removeFirstOrNull() ?: ApiResult.Ok(Unit)
            if (answer is ApiResult.Ok) keys += provider
            if (answer == ApiResult.UnlockRequired) gate.close()
            return answer
        }
        override suspend fun testKey(provider: String): ApiResult<KeyTestResult> = testAnswer.also { calls += "test $provider" }
        override suspend fun finish(choices: SetupChoices): SettingsWrite {
            finished += choices
            finishHeld?.await()
            return closing(finishAnswers.removeFirstOrNull() ?: SettingsWrite.Saved)
        }

        /** The app's own write closes the gate when the server wants the password again. */
        private fun closing(result: SettingsWrite) = result.also { if (it == SettingsWrite.NeedsPassword) gate.close() }
    }

    private val gate = AdminGate({ chars -> if (String(chars) == "right") ApiResult.Ok(Unit) else ApiResult.Refused("wrong_password") })

    /** No fingerprint or PIN here: the password is typed. */
    private val noKeys = object : UnlockKeys {
        override fun makeKeys(withCheck: Boolean): SecretKey = throw IllegalStateException()
        override fun passwordKey(): SecretKey? = null
        override fun checkKeyValid() = false
        override fun strongBiometricEnrolled() = false
        override fun delete() = Unit
    }
    private val noStore = object : ByteStore {
        override fun read(): ByteArray? = null
        override fun write(bytes: ByteArray) = Unit
        override fun clear() = Unit
    }
    private val guard = LeaveGuard()
    private val setup = ArtworkSetupState()
    private var left = 0

    private val page: @androidx.compose.runtime.Composable () -> Unit = {
        VideoLibraryTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ArtworkSetupPage(
                    actions,
                    unlock = { say ->
                        val scope = rememberCoroutineScope()
                        remember {
                            AdminUnlockFlow(
                                gate, SavedAdminPassword(noKeys, noStore), { UnlockAvailability.NEEDS_ANDROID_11 },
                                { _, _ -> PromptResult.Failed }, scope, onMessage = say,
                            )
                        }
                    },
                    state = setup,
                    guard = guard,
                    onLeave = { left++ },
                )
            }
        }
    }

    private fun show() {
        rule.setContent(page)
        waitFor("Step 1 of 4 · Permission")
    }

    private fun waitFor(text: String) {
        rule.waitUntil(5_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun tap(text: String) = rule.onNodeWithText(text).performScrollTo().performClick()

    private fun typePassword(password: String = "right") {
        waitFor("Unlock")
        // The dialog's field: the only one while the page behind it has none, the last one otherwise.
        rule.onNodeWithContentDescription("Admin password").performTextInput(password)
        rule.onNodeWithText("Unlock").performClick()
    }

    private fun toKeys() {
        show()
        tap("Allow and continue")
        typePassword()
        waitFor("Step 2 of 4 · Keys")
    }

    private fun toPlaces() {
        toKeys()
        tap("Next")
        waitFor("Step 3 of 4 · Which service first")
        tap("Next")
        waitFor("Step 4 of 4 · Where pictures go")
    }

    @Test fun walksFourStepsAndSavesOnce() {
        toPlaces()
        rule.onNodeWithContentDescription("Original folders, movie poster").performScrollTo().assertIsOn()
        rule.onNodeWithContentDescription("Virtual folders, portraits").performScrollTo().assertIsOff()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick().assertIsOn()
        tap("Save and finish")
        waitFor("All set")
        rule.runOnIdle { assertEquals(listOf(start.copy(portraitSections = setOf("virtual"))), finished) }
        // Saved: leaving another way asks nothing.
        var gone = 0
        rule.runOnIdle { guard.leave { gone++ } }
        rule.runOnIdle { assertEquals(1, gone) }
        tap("Done")
        rule.runOnIdle { assertEquals(1, left) }
    }

    @Test fun thePermissionIsSavedBeforeTheKeys() {
        allowAnswers += SettingsWrite.Failed("This needs SkyWing Server. Try again when it answers.")
        show()
        tap("Allow and continue")
        typePassword()
        waitFor("This needs SkyWing Server. Try again when it answers.")
        rule.onNodeWithText("Step 1 of 4 · Permission").assertIsDisplayed()
        tap("Allow and continue")
        waitFor("Step 2 of 4 · Keys")
        rule.runOnIdle { assertEquals("no second password while it is open", listOf("allow", "allow"), calls) }
    }

    @Test fun aCancelledUnlockKeepsTheFirstStep() {
        show()
        tap("Allow and continue")
        waitFor("Unlock")
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Step 1 of 4 · Permission").assertIsDisplayed()
        rule.runOnIdle { assertTrue(calls.isEmpty()) }
    }

    @Test fun keyIsSavedThenTested() {
        toKeys()
        rule.onNodeWithText("No key yet").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("ThePornDB key").performScrollTo().performTextInput("sample-key")
        tap("Save and test")
        waitFor("Key saved · Works ✓")
        rule.runOnIdle { assertEquals(listOf("allow", "save tpdb sample-key", "test tpdb"), calls) }
        rule.onAllNodesWithText("No key yet").assertCountEquals(0)
        // The key is out of the field: nothing to save, only to test again.
        rule.onAllNodesWithText("Save and test").assertCountEquals(0)
        rule.onAllNodesWithText("Test").assertCountEquals(2)
    }

    @Test fun aKeyTheServiceRefusesSaysWhy() {
        testAnswer = ApiResult.Ok(KeyTestResult(false, "Provider error: The provider rejected the API key (401). Check or replace the key."))
        toKeys()
        // StashDB's, the one with a saved key.
        rule.onAllNodesWithText("Test")[0].performScrollTo().performClick()
        waitFor("Provider error: The provider rejected the API key (401). Check or replace the key.")
    }

    @Test fun savingAKeyAsksAgainWhenTheUnlockRanOut() {
        saveAnswers += ApiResult.UnlockRequired
        toKeys()
        rule.onNodeWithContentDescription("ThePornDB key").performScrollTo().performTextInput("sample-key")
        tap("Save and test")
        typePassword()
        waitFor("Key saved · Works ✓")
        rule.runOnIdle { assertEquals(listOf("allow", "save tpdb sample-key", "save tpdb sample-key", "test tpdb"), calls) }
    }

    @Test fun tpdbNoteOnlyWhileItsKeyIsMissing() {
        val note = "Without a ThePornDB key there are no scene pictures or movie posters."
        toKeys()
        rule.onNodeWithText(note).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("ThePornDB key").performScrollTo().performTextInput("sample-key")
        tap("Save and test")
        waitFor("Key saved · Works ✓")
        rule.onAllNodesWithText(note).assertCountEquals(0)
    }

    @Test fun theOrderIsForPortraitsOnly() {
        toKeys()
        tap("Next")
        waitFor("Step 3 of 4 · Which service first")
        rule.onNodeWithText("StashDB").assertIsSelected()
        rule.onNodeWithText("Scene pictures and movie posters").performScrollTo().assertIsDisplayed()
        tap("Next")
        waitFor("Step 4 of 4 · Where pictures go")
        tap("Save and finish")
        waitFor("All set")
        rule.runOnIdle { assertEquals(SceneMetadataSettings.STASHDB, finished.single().portraitsFirst) }
    }

    @Test fun leavingAfterChangesAsksFirst() {
        toPlaces()
        rule.onNodeWithContentDescription("Custom folders, portraits").performScrollTo().performClick()
        var gone = 0
        rule.runOnIdle { guard.leave { gone++ } }
        waitFor("Leave without saving your choices?")
        rule.onNodeWithText("Stay").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Step 4 of 4 · Where pictures go").assertIsDisplayed()
        rule.runOnIdle { assertEquals(0, gone); guard.leave { gone++ } }
        waitFor("Leave without saving your choices?")
        rule.onNodeWithText("Leave").performClick()
        rule.runOnIdle { assertEquals(1, gone) }
        assertTrue(finished.isEmpty())
    }

    @Test fun leavingWithoutChangesJustLeaves() {
        show()
        tap("Back")
        rule.runOnIdle { assertEquals(1, left) }
        rule.onAllNodesWithText("Leave without saving your choices?").assertCountEquals(0)
    }

    @Test fun thePhonesBackGoesOneStepBack() {
        toPlaces()
        Espresso.pressBack()
        waitFor("Step 3 of 4 · Which service first")
        Espresso.pressBack()
        waitFor("Step 2 of 4 · Keys")
        rule.runOnIdle { assertEquals(0, left) }
    }

    @Test fun finishAsksAgainWhenTheUnlockRanOut() {
        finishAnswers += SettingsWrite.NeedsPassword
        toPlaces()
        rule.onNodeWithContentDescription("Virtual folders, portraits").performScrollTo().performClick()
        tap("Save and finish")
        typePassword()
        waitFor("All set")
        rule.runOnIdle { assertEquals(List(2) { start.copy(portraitSections = setOf("virtual")) }, finished) }
    }

    @Test fun aFailedFinishStaysWithItsChoices() {
        finishAnswers += SettingsWrite.Failed("This needs SkyWing Server. Try again when it answers.")
        toPlaces()
        rule.onNodeWithContentDescription("Virtual folders, portraits").performScrollTo().performClick()
        tap("Save and finish")
        waitFor("This needs SkyWing Server. Try again when it answers.")
        rule.onNodeWithContentDescription("Virtual folders, portraits").performScrollTo().assertIsOn()
        tap("Save and finish")
        waitFor("All set")
    }

    @Test fun noAnswerSaysSoAndTriesAgain() {
        startAnswers += null
        rule.setContent(page)
        waitFor("This needs SkyWing Server. Try again when it answers.")
        rule.onAllNodesWithText("Allow and continue").assertCountEquals(0)
        tap("Try again")
        waitFor("Step 1 of 4 · Permission")
    }

    /** Turning a tablet or a phone rebuilds the page: Settings has a layout of its own from 840 dp up (final review 1). */
    @Test fun theStepAndTheChoicesSurviveTurningTheScreen() {
        val turned = mutableStateOf(false)
        rule.setContent { if (turned.value) Column { page() } else page() }
        waitFor("Step 1 of 4 · Permission")
        tap("Allow and continue")
        typePassword()
        waitFor("Step 2 of 4 · Keys")
        tap("Next")
        waitFor("Step 3 of 4 · Which service first")
        tap("Next")
        waitFor("Step 4 of 4 · Where pictures go")
        rule.onNodeWithContentDescription("Virtual folders, portraits").performScrollTo().performClick()
        rule.runOnIdle { turned.value = true }
        waitFor("Step 4 of 4 · Where pictures go")
        rule.onNodeWithContentDescription("Virtual folders, portraits").performScrollTo().assertIsOn()
        // Still asked: the choices are not saved yet.
        var gone = 0
        rule.runOnIdle { guard.leave { gone++ } }
        waitFor("Leave without saving your choices?")
        rule.runOnIdle { assertEquals(0, gone) }
    }

    /** What is sent is what the page shows while it is sent (final review, minor 3). */
    @Test fun theChoicesStandStillWhileTheyAreSaved() {
        finishHeld = CompletableDeferred()
        toPlaces()
        tap("Save and finish")
        rule.waitUntil(5_000) { finished.isNotEmpty() }
        rule.onNodeWithContentDescription("Virtual folders, portraits").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Scene posters on videos").performScrollTo().assertIsNotEnabled()
        finishHeld!!.complete(Unit)
        waitFor("All set")
    }

    /** Left for good or finished, it starts over; another server starts over too. */
    @Test fun openedAgainAfterLeavingItStartsOver() {
        val server = Any()
        setup.open(server)
        toKeys()
        setup.open(server)
        assertEquals("a tab away and back", SetupStep.KEYS, setup.step)
        rule.runOnIdle { guard.leave {} }
        setup.open(server)
        assertEquals(SetupStep.PERMISSION to null, setup.step to setup.choices)
        setup.step = SetupStep.ORDER
        setup.open(Any())
        assertEquals("another server", SetupStep.PERMISSION, setup.step)
    }

    /** The phone's text size at 1.5: no button loses a word and no heading breaks inside one. */
    @Test fun largeTextStaysWhole() {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.5f)) { page() }
        }
        waitFor("Step 1 of 4 · Permission")
        assertWhole("Allow and continue")
        tap("Allow and continue")
        typePassword()
        waitFor("Step 2 of 4 · Keys")
        tap("Next")
        waitFor("Step 3 of 4 · Which service first")
        tap("Next")
        waitFor("Step 4 of 4 · Where pictures go")
        assertWhole("Save and finish")
        assertWhole("Portraits", lines = 1)
    }

    private fun assertWhole(text: String, lines: Int? = null) {
        val layouts = mutableListOf<TextLayoutResult>()
        val node = rule.onNodeWithText(text, useUnmergedTree = true).performScrollTo().fetchSemanticsNode()
        rule.runOnIdle { node.config[SemanticsActions.GetTextLayoutResult].action!!(layouts) }
        val layout = layouts.single()
        // Not hasVisualOverflow: it compares the box with the room a centred text could have had.
        assertEquals("$text loses its end", text.length, layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
        val widest = (0 until layout.lineCount).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
        assertTrue("$text is wider than its place", widest <= layout.size.width + 1)
        assertFalse("$text is higher than its place", layout.didOverflowHeight)
        if (lines != null) assertEquals("$text breaks", lines, layout.lineCount)
    }

    @Test fun aTestNeedsASavedKey() {
        keys.clear()
        toKeys()
        rule.onAllNodesWithText("Test").assertCountEquals(2)[0].assertIsNotEnabled()
        rule.onAllNodesWithText("No key yet").assertCountEquals(2)
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(2)
    }
}
