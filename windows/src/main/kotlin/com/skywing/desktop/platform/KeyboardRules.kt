package com.skywing.desktop.platform

import java.util.prefs.Preferences

/** Settings › Touch and controller › Show touch keyboard (M5 Part 1, spec 6.6). */
internal enum class KeyboardSetting(val label: String) {
    AUTOMATIC("Automatic"),
    ALWAYS("Always"),
    NEVER("Never"),
}

/** What put the cursor in a text box: a key (Tab, arrows), a finger or pen, or a mouse click. */
internal enum class FocusCause { KEY, FINGER, MOUSE }

/**
 * What Windows says about this PC. It counts as a handheld when it has a built-in touch screen, Windows' tablet-posture
 * flag is on, and either a game controller is connected or the built-in screen is under 10 inches. The flag alone
 * can't tell: a laptop with a keyboard and no touch screen has it on too (the OneXPlayer check, spec section 3).
 */
internal data class HandheldFacts(val builtInTouch: Boolean, val tabletPosture: Boolean, val controller: Boolean, val screenInches: Double?) {
    val handheld: Boolean get() = builtInTouch && tabletPosture && (controller || (screenInches ?: 99.0) < 10.0)
}

/**
 * Whether a box that got the cursor because of [cause] opens the touch keyboard (spec 6.2). Automatic opens it for a
 * finger or pen, and for a mouse click on a handheld (the controller's mouse mode); [handheld] is asked only then.
 */
internal fun shouldOpen(setting: KeyboardSetting, cause: FocusCause, handheld: () -> Boolean): Boolean = when (setting) {
    KeyboardSetting.NEVER -> false
    KeyboardSetting.ALWAYS -> true
    KeyboardSetting.AUTOMATIC -> when (cause) {
        FocusCause.FINGER -> true
        FocusCause.MOUSE -> handheld()
        FocusCause.KEY -> false
    }
}

/** Where the choice is kept: its enum name under `touchKeyboard`; anything else reads as Automatic. */
internal class KeyboardPreferences(private val node: Preferences = Preferences.userRoot().node("com/skywing/desktop/input")) {
    fun setting(): KeyboardSetting =
        KeyboardSetting.entries.firstOrNull { it.name == node.get(KEY, null) } ?: KeyboardSetting.AUTOMATIC

    fun setSetting(value: KeyboardSetting) {
        node.put(KEY, value.name)
        runCatching { node.flush() }
    }

    private companion object {
        const val KEY = "touchKeyboard"
    }
}
