package com.skywing.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.skywing.desktop.platform.KeyboardPreferences
import com.skywing.desktop.platform.KeyboardSetting

/**
 * Settings › Touch and controller (M5 spec 6.6): when Windows' touch keyboard opens for a text box. M5 Part 2 adds the
 * game controller's settings here.
 */
@Composable
internal fun TouchAndControllerPage(preferences: KeyboardPreferences = remember { KeyboardPreferences() }) {
    val theme = LocalSkyTheme.current
    var setting by remember(preferences) { mutableStateOf(preferences.setting()) }
    Text("Show touch keyboard", color = theme.ink, style = MaterialTheme.typography.titleMedium)
    Text(
        "Automatic: when you tap a box with a finger or pen, or click one on a handheld.",
        color = theme.muted, style = MaterialTheme.typography.bodySmall,
    )
    SettingAnchor("show-touch-keyboard") {
        SkySegmented(KeyboardSetting.entries.map { it.label }, KeyboardSetting.entries.indexOf(setting), { index ->
            setting = KeyboardSetting.entries[index]
            preferences.setSetting(setting)
        })
    }
}
