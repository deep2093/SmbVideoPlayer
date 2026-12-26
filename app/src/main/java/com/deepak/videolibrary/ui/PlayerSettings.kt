package com.deepak.videolibrary.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.deepak.videolibrary.player.GpuLabRunner
import com.deepak.videolibrary.player.NativeSvpStream
import com.deepak.videolibrary.player.NativeSvpTuning
import com.deepak.videolibrary.player.SmoothingState
import com.deepak.videolibrary.player.SmoothingWatch

private val HOLD_SPEEDS = listOf(1.5f, 1.75f, 2f)

/**
 * Settings, Player (owner, 2026-12-21): what left the player's three-dot menu. The same saved settings as before, so
 * nobody loses one; the player reads them when it opens. [smoothing]: this app file has the smoothing engine in it.
 */
@Composable
internal fun PlayerSettings(
    smoothing: Boolean = NativeSvpStream.available,
    check: suspend (Context, (String) -> Unit) -> String = { context, onStatus -> GpuLabRunner.runLevels(context, onStatus) },
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE) }
    var hold by remember { mutableFloatStateOf(prefs.getFloat("hold_speed", 1.5f)) }
    SettingsGroup {
        RowPick("Hold to speed up", HOLD_SPEEDS.map { "$it×".replace(".0×", "×") }, HOLD_SPEEDS.indexOf(hold)) {
            hold = HOLD_SPEEDS[it]
            prefs.edit().putFloat("hold_speed", hold).apply()
        }
        PlayerSwitch(prefs, "Picture in picture when you leave", "pip_enabled")
        PlayerSwitch(prefs, "Show frame rate", "show_fps_indicator", unset = true)
    }
    SettingsGroup("Smoothing (60)") {
        if (smoothing) {
            // The highest size this device kept up with in its check; the top one (1440p) is offered from 1080p on, as
            // 1080p smoothing enlarged and sharpened to the screen. Not checked yet: as after a check that passed 1080p.
            var allowed by remember { mutableIntStateOf(SmoothingWatch.allowedByCheck(GpuQualityStore.read(context))) }
            val top = if (allowed >= 2) 3 else allowed
            var quality by remember { mutableIntStateOf(SmoothingState.size(context)) }
            RowPick(
                "Smoothing quality", NativeSvpTuning.LEVEL_NAMES.take(top + 1), quality.coerceAtMost(top),
                note = if (top < 3) "Higher sizes are too heavy for this device" else null,
            ) {
                quality = it
                SmoothingState.pick(context, it)
            }
            var power by remember { mutableIntStateOf(prefs.getInt("native_power_mode", 1).coerceIn(0, 2)) }
            RowPick("Smoothing power", listOf("Battery", "Balanced", "Quality"), power) {
                power = it
                prefs.edit().putInt("native_power_mode", it).apply()
            }
            DeviceCheckRow(onChecked = { allowed = SmoothingWatch.allowedByCheck(GpuQualityStore.read(context)) }, check = check)
        }
    }
}

/** One of the player's switches, saved under [key]; [unset]: what it is before anyone touched it. */
@Composable
private fun PlayerSwitch(prefs: SharedPreferences, title: String, key: String, unset: Boolean = false) {
    var on by remember { mutableStateOf(prefs.getBoolean(key, unset)) }
    SwitchRow(title, null, on) {
        on = it
        prefs.edit().putBoolean(key, it).apply()
    }
}
