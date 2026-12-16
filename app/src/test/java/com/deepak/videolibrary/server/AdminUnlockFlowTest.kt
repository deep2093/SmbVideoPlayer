package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** How an admin action gets its unlock (Build 2, design 5.2): the phone's fingerprint or PIN first, typing always possible. */
class AdminUnlockFlowTest {
    private val keys = SoftwareKeys()
    private val store = MemoryStore()
    private val saved = SavedAdminPassword(keys, store)
    private var now = 0L

    /** The passwords as the server got them, and the very arrays, to see them wiped. */
    private val sent = mutableListOf<String>()
    private val arrays = mutableListOf<CharArray>()
    private var server: suspend (String) -> ApiResult<*> = { if (it == "right") ApiResult.Ok(Unit) else ApiResult.Refused("wrong_password") }
    private val gate = AdminGate({ chars -> arrays += chars; sent += String(chars); server(String(chars)) }, { now })

    private var available = UnlockAvailability.READY
    private val prompts = mutableListOf<PromptKind>()
    private val answers = ArrayDeque<suspend () -> PromptResult>()
    private val messages = mutableListOf<String>()
    private val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private var ran = 0
    private var cancelled = 0

    private fun flow() = AdminUnlockFlow(
        gate, saved, { available }, { kind, _ -> prompts += kind; answers.removeFirst()() },
        scope, Dispatchers.Unconfined, { messages += it },
    )

    private fun AdminUnlockFlow.askIt(why: String? = null) = ask(then = { ran++ }, onCancel = { cancelled++ }, why = why)

    private fun type(flow: AdminUnlockFlow, password: String, remember: Boolean = false) {
        val chars = password.toCharArray()
        arrays += chars
        flow.submit(chars, remember)
    }

    private fun phoneSays(vararg results: PromptResult) = results.forEach { result -> answers += { result } }

    private fun save(password: String) = assertTrue(saved.finishSave(saved.startSave()!!, password.toCharArray()))

    private fun readBack(): String? = (saved.startRead() as? ReadStart.Ready)?.let { saved.finishRead(it.cipher) }?.let { String(it) }

    /** After every test: no password is left in any array that held one. */
    @After fun passwordArraysAreZeroedOnEveryPath() {
        scope.cancel()
        arrays.forEachIndexed { index, chars -> assertTrue("array $index", chars.all { it == '\u0000' }) }
    }

    @Test fun openGateRunsAtOnce() = runBlocking {
        gate.unlock("right".toCharArray())
        sent.clear()
        flow().askIt()
        assertEquals(1, ran)
        assertTrue(sent.isEmpty() && prompts.isEmpty())
    }

    @Test fun savedCopyUsesThePhonePromptAndUnlocks() {
        save("right")
        phoneSays(PromptResult.Passed)
        val flow = flow()
        assertTrue(flow.on.value)
        flow.askIt()
        assertEquals(listOf(PromptKind.UNLOCK), prompts)
        assertEquals(listOf("right"), sent)
        assertEquals(1, ran)
        assertEquals(0, cancelled)
        assertNull(flow.typed.value)
        assertTrue(gate.isOpen() && saved.isSaved())
    }

    @Test fun phoneCancelShowsTypedDialog() {
        save("right")
        for (no in listOf(PromptResult.Cancelled, PromptResult.Failed)) {
            phoneSays(no)
            val flow = flow()
            flow.askIt()
            assertEquals(TypedAsk(TypedExtra.NONE, null), flow.typed.value)
            assertTrue(saved.isSaved())
        }
        assertEquals(0, ran)
        assertTrue(sent.isEmpty())
    }

    @Test fun typingAfterThePhoneWasCancelledKeepsTheSavedCopy() {
        save("right")
        phoneSays(PromptResult.Cancelled)
        val flow = flow()
        flow.askIt()
        type(flow, "right")
        assertEquals(1, ran)
        assertEquals("right", readBack())
    }

    @Test fun wrongSavedPasswordForgetsAndAsksToType() {
        for (code in listOf("wrong_password", "password_not_set")) {
            save("old")
            server = { ApiResult.Refused(code) }
            phoneSays(PromptResult.Passed)
            val flow = flow()
            flow.askIt()
            assertEquals(TypedAsk(TypedExtra.TICK_BOX, SAVED_NO_LONGER_WORKS), flow.typed.value)
            assertFalse(saved.isSaved() || flow.on.value)
        }
        assertEquals(0, ran)
    }

    @Test fun unreachableKeepsTheCopy() {
        save("right")
        server = { ApiResult.Unreachable }
        phoneSays(PromptResult.Passed)
        val flow = flow()
        flow.askIt()
        assertEquals(listOf("The server didn't answer. Try again."), messages)
        assertTrue(saved.isSaved() && flow.on.value)
        assertNull(flow.typed.value)
        assertEquals(0, ran)
        assertEquals("the caller hears that nothing runs", 1, cancelled)
    }

    @Test fun changedFingerprintsForgetAndAskToType() {
        save("right")
        keys.checkValid = false
        val flow = flow()
        flow.askIt()
        assertEquals(TypedAsk(TypedExtra.TICK_BOX, KEYS_CHANGED_NOTE), flow.typed.value)
        assertFalse(saved.isSaved() || flow.on.value)
        assertTrue(prompts.isEmpty())
    }

    @Test fun removedScreenLockForgets() {
        save("right")
        available = UnlockAvailability.NO_SCREEN_LOCK
        val flow = flow()
        flow.askIt()
        assertEquals(TypedAsk(TypedExtra.SCREEN_LOCK_LINE, KEYS_CHANGED_NOTE), flow.typed.value)
        assertFalse(saved.isSaved() || flow.on.value)
        assertTrue(prompts.isEmpty())
    }

    @Test fun aSensorThatIsAwayKeepsTheCopyAndAsksToType() {
        save("right")
        available = UnlockAvailability.UNAVAILABLE
        val flow = flow()
        flow.askIt()
        assertEquals(TypedAsk(TypedExtra.NONE, null), flow.typed.value)
        assertTrue(saved.isSaved() && prompts.isEmpty())
    }

    @Test fun typedWithTickSavesAfterThePhoneConfirms() {
        phoneSays(PromptResult.Passed)
        val flow = flow()
        flow.askIt()
        type(flow, "right", remember = true)
        assertEquals(listOf(PromptKind.SAVE), prompts)
        assertEquals("right", readBack())
        assertTrue(flow.on.value)
        assertEquals(1, ran)
        assertTrue(messages.isEmpty())
    }

    @Test fun typedWithoutTickSavesNothing() {
        val flow = flow()
        flow.askIt()
        type(flow, "right")
        assertEquals(1, ran)
        assertFalse(saved.isSaved())
        assertTrue(prompts.isEmpty())
    }

    @Test fun cancelledSaveLeavesNothingSaved() {
        for (no in listOf(PromptResult.Cancelled, PromptResult.Failed)) {
            gate.close()
            phoneSays(no)
            val flow = flow()
            flow.askIt()
            type(flow, "right", remember = true)
            assertFalse(saved.isSaved() || flow.on.value)
            assertNull("no key is left either", keys.passwordKey())
        }
        assertEquals(listOf(NOT_SAVED_NOTE, NOT_SAVED_NOTE), messages)
        assertEquals("the action still ran", 2, ran)
    }

    @Test fun aPhoneThatCantMakeKeysStillRunsTheAction() {
        keys.refusal = java.security.ProviderException("sample")
        val flow = flow()
        flow.askIt()
        type(flow, "right", remember = true)
        assertEquals(listOf(NOT_SAVED_NOTE), messages)
        assertEquals(1, ran)
        assertTrue(prompts.isEmpty())
    }

    @Test fun refusedPasswordKeepsTheDialogAndSaysWhy() {
        val flow = flow()
        flow.askIt()
        type(flow, "mistyped", remember = true)
        assertEquals(TypedAsk(TypedExtra.TICK_BOX, "Wrong password"), flow.typed.value)
        assertFalse(saved.isSaved())
        assertTrue(prompts.isEmpty())
        assertEquals(0, ran + cancelled)
        type(flow, "right")
        assertEquals(1, ran)
        assertNull(flow.typed.value)
    }

    @Test fun tickBoxOnlyWhenReadyAndNothingSaved() {
        flow().let { it.askIt(); assertEquals(TypedAsk(TypedExtra.TICK_BOX, null), it.typed.value) }
        save("right")
        phoneSays(PromptResult.Cancelled)
        flow().let { it.askIt(); assertEquals(TypedAsk(TypedExtra.NONE, null), it.typed.value) }
    }

    @Test fun screenLockLineWhenNoLock() {
        available = UnlockAvailability.NO_SCREEN_LOCK
        val flow = flow()
        flow.askIt()
        assertEquals(TypedAsk(TypedExtra.SCREEN_LOCK_LINE, null), flow.typed.value)
    }

    @Test fun nothingExtraOnAndroid10() {
        available = UnlockAvailability.NEEDS_ANDROID_11
        val flow = flow()
        flow.askIt()
        assertEquals(TypedAsk(TypedExtra.NONE, null), flow.typed.value)
    }

    @Test fun theReasonShowsUntilThereIsSomethingMoreUrgent() {
        val flow = flow()
        flow.askIt(why = "Changing this needs the password.")
        assertEquals(TypedAsk(TypedExtra.TICK_BOX, "Changing this needs the password."), flow.typed.value)
        type(flow, "mistyped")
        assertEquals("Wrong password", flow.typed.value?.note)
    }

    @Test fun everyEndWithoutTheActionCallsOnCancel() {
        val flow = flow()
        flow.askIt()
        flow.cancel()
        assertNull(flow.typed.value)
        assertEquals(1, cancelled)
        flow.cancel()
        assertEquals("nothing is waiting any more", 1, cancelled)
        server = { throw IOException("sample") }
        save("right")
        phoneSays(PromptResult.Passed)
        flow.askIt()
        assertEquals(2, cancelled)
        assertEquals(listOf("Something went wrong. Try again."), messages)
        assertEquals(0, ran)
    }

    @Test fun secondAskWhileWaitingIsIgnored() {
        val flow = flow()
        flow.askIt()
        flow.askIt()
        type(flow, "right")
        assertEquals(1, ran)
        assertEquals(0, cancelled)
    }

    @Test fun aDoubleTapOnUnlockSendsOnce() {
        val answer = CompletableDeferred<ApiResult<*>>()
        server = { answer.await() }
        val flow = flow()
        flow.askIt()
        type(flow, "right")
        assertTrue(flow.sending.value)
        type(flow, "right")
        answer.complete(ApiResult.Ok(Unit))
        assertEquals(listOf("right"), sent)
        assertEquals(1, ran)
        assertFalse(flow.sending.value)
    }

    @Test fun cancelWhileTheServerIsAskedDropsTheAction() {
        val answer = CompletableDeferred<ApiResult<*>>()
        server = { answer.await() }
        val flow = flow()
        flow.askIt()
        type(flow, "right")
        flow.cancel()
        answer.complete(ApiResult.Ok(Unit))
        assertEquals(0, ran)
        assertEquals(1, cancelled)
        assertNull(flow.typed.value)
        assertFalse(flow.sending.value)
    }

    @Test fun leavingThePageWhileThePhoneAsksLeavesNothingHalfDone() {
        answers += { CompletableDeferred<PromptResult>().await() }
        val flow = flow()
        flow.askIt()
        type(flow, "right", remember = true)
        assertEquals(listOf(PromptKind.SAVE), prompts)
        scope.cancel()
        assertFalse(saved.isSaved())
        assertNull("the new key goes too", keys.passwordKey())
        assertEquals("the action doesn't run", 0, ran)
    }

    @Test fun keepAfterChangeResealsOrForgets() = runBlocking {
        val changed = "changed".toCharArray()
        val flow = flow()
        flow.keepAfterChange(changed)
        assertTrue("nothing was saved, nothing to keep", prompts.isEmpty() && messages.isEmpty() && !saved.isSaved())
        save("right")
        phoneSays(PromptResult.Passed, PromptResult.Cancelled)
        flow.keepAfterChange(changed)
        assertEquals(listOf(PromptKind.KEEP_AFTER_CHANGE), prompts)
        assertEquals("changed", readBack())
        assertTrue(flow.on.value && messages.isEmpty())
        flow.keepAfterChange(changed)
        assertFalse(saved.isSaved() || flow.on.value)
        assertEquals(listOf(UNLOCK_OFF_AFTER_CHANGE), messages)
        assertEquals("the caller wipes its own", "changed", String(changed))
    }

    @Test fun forgetTurnsItOff() {
        save("right")
        val flow = flow()
        flow.forget()
        assertFalse(flow.on.value || flow.isSaved() || saved.isSaved())
    }
}
