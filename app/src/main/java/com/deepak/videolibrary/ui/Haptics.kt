package com.deepak.videolibrary.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Small taps of the vibration motor across the app (owner, 2026-12-15, from Pixallery): buttons, menu lines, switches,
 * tabs and two-part choices. Android plays them only when the phone's own "touch feedback" setting is on. Long presses
 * already give one through Compose.
 */
@Stable
internal class Haptics(private val feedback: HapticFeedback) {
    /** A user confirmed or rejected a pending action. Android honours the system touch setting. */
    fun confirm() = feedback.performHapticFeedback(HapticFeedbackType.Confirm)
    fun reject() = feedback.performHapticFeedback(HapticFeedbackType.Reject)

    /** A button, card or menu line pressed. */
    fun tap() = feedback.performHapticFeedback(HapticFeedbackType.ContextClick)

    /** A switch turned on or off. */
    fun toggle(on: Boolean) = feedback.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)

    /** One step: a tab, a part of a choice row, a theme tile, a new letter while fast scrolling. */
    fun tick() = feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
}

// Dialog and Popup have their own AndroidComposeView. The platform can supply a fresh
// LocalHapticFeedback in that view, so carry the app preference across this boundary too.
internal val LocalAppHapticsEnabled = staticCompositionLocalOf { true }

@Composable
internal fun appFeedback(): HapticFeedback =
    if (LocalAppHapticsEnabled.current) LocalHapticFeedback.current else SilentFeedback

@Composable
internal fun rememberHaptics(): Haptics {
    val feedback = appFeedback()
    return remember(feedback) { Haptics(feedback) }
}

/** [onClick] with the light tap every button gives. */
@Composable
internal fun hapticClick(onClick: () -> Unit): () -> Unit {
    val haptics = rememberHaptics()
    return {
        haptics.tap()
        onClick()
    }
}

/** Also covers drag steps and long-press feedback requested directly by Compose controls. */
internal object SilentFeedback : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}

/** Use the same system and in-app haptic preferences as the library. */
@Composable
internal fun rememberStudioHaptics(): Haptics? =
    if (LocalLibraryTheme.current.studio != null) rememberHaptics() else null
