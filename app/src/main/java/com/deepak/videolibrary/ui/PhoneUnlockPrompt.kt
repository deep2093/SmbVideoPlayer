package com.deepak.videolibrary.ui

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.annotation.RequiresApi
import com.deepak.videolibrary.server.PhonePrompt
import com.deepak.videolibrary.server.PromptKind
import com.deepak.videolibrary.server.PromptResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.crypto.Cipher
import kotlin.coroutines.resume

/**
 * Android's own fingerprint or PIN prompt for the saved admin password (Build 2, design 4.2). [context] is the
 * activity's. Below Android 11 it is never asked (UnlockAvailability), and would say no.
 */
internal class PlatformPhonePrompt(private val context: Context) : PhonePrompt {
    override suspend fun confirm(kind: PromptKind, cipher: Cipher): PromptResult =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) PromptResult.Failed
        else withContext(Dispatchers.Main.immediate) { ask(titleOf(kind), cipher) }

    private fun titleOf(kind: PromptKind) = when (kind) {
        PromptKind.UNLOCK -> "Unlock admin actions"
        PromptKind.SAVE -> "Confirm to save"
        PromptKind.KEEP_AFTER_CHANGE -> "Confirm to keep using fingerprint or PIN"
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun ask(title: String, cipher: Cipher): PromptResult = suspendCancellableCoroutine { waiting ->
        fun answer(result: PromptResult) {
            if (waiting.isActive) waiting.resume(result)
        }
        // The page went away: the prompt goes too.
        val signal = CancellationSignal()
        waiting.invokeOnCancellation { signal.cancel() }
        try {
            // No button of our own: Android refuses one next to "Use PIN", and Back or a tap beside it cancels.
            BiometricPrompt.Builder(context)
                .setTitle(title)
                .setSubtitle("SkyWing Server")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .build()
                .authenticate(
                    BiometricPrompt.CryptoObject(cipher), signal, context.mainExecutor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = answer(PromptResult.Passed)

                        // One finger that didn't match is no answer yet (onAuthenticationFailed): the prompt says so itself.
                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = answer(
                            when (errorCode) {
                                BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, BiometricPrompt.BIOMETRIC_ERROR_CANCELED -> PromptResult.Cancelled
                                else -> PromptResult.Failed
                            },
                        )
                    },
                )
        } catch (e: RuntimeException) {
            // A phone that refuses to show it: the password can be typed instead.
            answer(PromptResult.Failed)
        }
    }
}
