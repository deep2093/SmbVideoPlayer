package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.crypto.Cipher

/** Whether this phone can unlock with its fingerprint or PIN (Build 2, design 5.2). */
enum class UnlockAvailability { READY, NEEDS_ANDROID_11, NO_SCREEN_LOCK, UNAVAILABLE }

/** What stands under the password field: the tick box, the line about a screen lock, or nothing. */
enum class TypedExtra { TICK_BOX, SCREEN_LOCK_LINE, NONE }

/** The password dialog: [extra] under the field, [note] over it (why it is asked, or what went wrong). */
data class TypedAsk(val extra: TypedExtra, val note: String?)

enum class PromptKind { UNLOCK, SAVE, KEEP_AFTER_CHANGE }

sealed interface PromptResult {
    /** The phone said yes: the cipher it was asked with works now, once. */
    data object Passed : PromptResult

    data object Cancelled : PromptResult

    data object Failed : PromptResult
}

/** The phone's own fingerprint or PIN prompt. */
fun interface PhonePrompt {
    suspend fun confirm(kind: PromptKind, cipher: Cipher): PromptResult
}

/**
 * How an admin action gets its unlock (Build 2, design 5.2), for the admin page, the artwork pages and the setup: at
 * once while [gate] is open; else with the password saved on the phone after the phone's fingerprint or PIN; else
 * typed. Typing is offered whenever the other way doesn't work out. Use it from the [scope]'s one thread.
 */
class AdminUnlockFlow(
    private val gate: AdminGate,
    private val saved: SavedAdminPassword,
    private val availability: () -> UnlockAvailability,
    private val phone: PhonePrompt,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val onMessage: (String) -> Unit,
) {
    private class Ask(val then: () -> Unit, val onCancel: () -> Unit, val why: String?)

    private var waiting: Ask? = null
    private var job: Job? = null

    private val _typed = MutableStateFlow<TypedAsk?>(null)

    /** The password dialog to show, or null. */
    val typed: StateFlow<TypedAsk?> = _typed.asStateFlow()

    private val _sending = MutableStateFlow(false)

    /** The typed password is on its way to the server. */
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    private val _on = MutableStateFlow(saved.isSaved())

    /** Fingerprint or PIN unlock is on: the password is saved on this phone. */
    val on: StateFlow<Boolean> = _on.asStateFlow()

    fun isSaved(): Boolean = saved.isSaved()

    /**
     * Runs [then] once the unlock is open, or [onCancel] when it won't be. Ignored while an earlier ask waits. [why]
     * stands over the password field until there is something more urgent to say.
     */
    fun ask(then: () -> Unit, onCancel: () -> Unit = {}, why: String? = null) {
        if (waiting != null) return
        if (gate.isOpen()) {
            then()
            return
        }
        val ask = Ask(then, onCancel, why)
        waiting = ask
        start(ask) {
            if (!withContext(io) { saved.isSaved() }) type(ask, null) else askPhone(ask)
        }
    }

    /** "Unlock" in the password dialog; [remember]: its tick box. Wipes [password]. */
    fun submit(password: CharArray, remember: Boolean) {
        val ask = waiting
        val shown = _typed.value
        if (ask == null || shown == null || _sending.value) {
            password.fill('\u0000')
            return
        }
        _sending.value = true
        start(ask) {
            val result = try {
                withContext(io) { gate.unlock(password.copyOf()) }
            } finally {
                _sending.value = false
            }
            if (result !is ApiResult.Ok) {
                _typed.value = shown.copy(note = adminProblem(result))
                return@start
            }
            _typed.value = null
            if (remember && !keep(PromptKind.SAVE, password)) onMessage(NOT_SAVED_NOTE)
            end(ask, run = true)
        }.invokeOnCompletion { password.fill('\u0000') }
    }

    /** "Cancel" in the password dialog. */
    fun cancel() {
        val ask = waiting ?: return
        job?.cancel()
        end(ask, run = false)
    }

    /**
     * The admin password is [newPassword] now: the phone's prompt seals it in place of a saved one, else the saved one
     * goes, as it no longer works. Does nothing while none is saved. The caller wipes [newPassword].
     */
    suspend fun keepAfterChange(newPassword: CharArray) {
        if (!withContext(io) { saved.isSaved() }) return
        if (!keep(PromptKind.KEEP_AFTER_CHANGE, newPassword)) onMessage(UNLOCK_OFF_AFTER_CHANGE)
    }

    fun forget() {
        saved.forget()
        _on.value = false
    }

    private suspend fun askPhone(ask: Ask) {
        when (availability()) {
            UnlockAvailability.READY -> Unit
            UnlockAvailability.NO_SCREEN_LOCK -> {
                withContext(io) { saved.forget() }
                type(ask, KEYS_CHANGED_NOTE)
                return
            }
            else -> {
                type(ask, null)
                return
            }
        }
        when (val start = withContext(io) { saved.startRead() }) {
            ReadStart.NothingSaved -> type(ask, null)
            ReadStart.Gone -> type(ask, KEYS_CHANGED_NOTE)
            is ReadStart.Ready ->
                if (phone.confirm(PromptKind.UNLOCK, start.cipher) == PromptResult.Passed) useSaved(ask, start.cipher) else type(ask, null)
        }
    }

    private suspend fun useSaved(ask: Ask, cipher: Cipher) {
        // Read and sent in one step, so the password is wiped even when this is cancelled in between.
        val result = withContext(io) { saved.finishRead(cipher)?.let { gate.unlock(it) } }
        when {
            result == null -> type(ask, KEYS_CHANGED_NOTE)
            result is ApiResult.Ok -> end(ask, run = true)
            (result as? ApiResult.Refused)?.code in NO_LONGER_THE_PASSWORD -> {
                withContext(io) { saved.forget() }
                type(ask, SAVED_NO_LONGER_WORKS)
            }
            else -> {
                onMessage(adminProblem(result) ?: SOMETHING_WRONG)
                end(ask, run = false)
            }
        }
    }

    /** Seals [password] after the phone's yes; false when nothing is saved now. */
    private suspend fun keep(kind: PromptKind, password: CharArray): Boolean {
        var kept = false
        try {
            val start = withContext(io) { saved.startSave() } ?: return false
            if (phone.confirm(kind, start.cipher) == PromptResult.Passed) kept = withContext(io) { saved.finishSave(start, password) }
        } finally {
            // Also when the page went away meanwhile: no key without its password.
            if (!kept) withContext(NonCancellable + io) { saved.forget() }
            _on.value = kept
        }
        return kept
    }

    /** Shows the password dialog, with [note] or else why it is asked. */
    private suspend fun type(ask: Ask, note: String?) {
        val isSaved = withContext(io) { saved.isSaved() }
        _on.value = isSaved
        _typed.value = TypedAsk(
            extra = when {
                isSaved -> TypedExtra.NONE
                availability() == UnlockAvailability.READY -> TypedExtra.TICK_BOX
                availability() == UnlockAvailability.NO_SCREEN_LOCK -> TypedExtra.SCREEN_LOCK_LINE
                else -> TypedExtra.NONE
            },
            note = note ?: ask.why,
        )
    }

    private fun end(ask: Ask, run: Boolean) {
        if (waiting !== ask) return
        waiting = null
        _typed.value = null
        if (run) ask.then() else ask.onCancel()
    }

    private fun start(ask: Ask, steps: suspend () -> Unit): Job = scope.launch {
        try {
            steps()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onMessage(SOMETHING_WRONG)
            end(ask, run = false)
        }
    }.also { job = it }

    private companion object {
        const val SOMETHING_WRONG = "Something went wrong. Try again."
        val NO_LONGER_THE_PASSWORD = setOf("wrong_password", "password_not_set")
    }
}
