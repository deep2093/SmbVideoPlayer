package com.deepak.videolibrary.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.vpn.DisconnectResult
import com.deepak.videolibrary.vpn.ImportResult
import com.deepak.videolibrary.vpn.VpnState
import com.deepak.videolibrary.vpn.WireGuardManager
import kotlinx.coroutines.launch

/**
 * Settings > Remote access: the WireGuard switch with its state, the configuration (import, replace, remove) in a
 * sheet, and how the VPN behaves (connect by itself, disconnect on exit, this app only).
 */
@Composable
fun VpnSettings() {
    val context = LocalContext.current
    val vpn = remember(context) { WireGuardManager.get(context) }
    val state by vpn.state.collectAsState()
    val playing by vpn.playbackActive.collectAsState()
    val scope = rememberCoroutineScope()

    var autoConnect by remember { mutableStateOf(vpn.prefs.autoConnect) }
    var appOnly by remember { mutableStateOf(vpn.prefs.appOnly) }
    var autoDisconnect by remember { mutableStateOf(vpn.prefs.autoDisconnect) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var askDisconnectAnyway by remember { mutableStateOf(false) }
    var askRemove by remember { mutableStateOf(false) }
    var showConfig by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                when (val result = vpn.importConfig(uri)) {
                    is ImportResult.Success -> {
                        messageIsError = false
                        message = "Configuration imported (${result.peerCount} peer${if (result.peerCount == 1) "" else "s"}). " +
                            "The private key is stored encrypted on this device."
                    }
                    is ImportResult.Failure -> {
                        messageIsError = true
                        message = result.message
                    }
                }
            }
        }
    }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            scope.launch { vpn.connect() }
        } else {
            vpn.consentDenied()
        }
    }

    fun connect() {
        message = null
        vpn.cancelPendingDisconnect()
        val consentIntent = vpn.consentIntent()
        if (consentIntent != null) consent.launch(consentIntent) else scope.launch { vpn.connect() }
    }

    fun disconnect() {
        message = null
        scope.launch {
            if (vpn.disconnect() == DisconnectResult.DEFERRED_PLAYBACK) askDisconnectAnyway = true
        }
    }

    val hasConfig = state != VpnState.NoConfig
    val busy = state == VpnState.Connecting
    val active = state is VpnState.Connected
    val status = describe(state)

    // The switch is today's Connect and Disconnect: on while connected (and while connecting, when it can't be
    // tapped), off otherwise. The line under it says what is really going on.
    SettingsGroup(footer = if (playing && active) "Video is playing. The VPN stays on until playback ends." else null) {
        SwitchRow(
            title = "WireGuard",
            note = "Reach your drive away from home",
            checked = active || busy,
            enabled = active || (hasConfig && !busy),
            onChange = { on -> if (on) connect() else disconnect() },
        )
        RowState(status.title, status.detail, ok = status.ok, busy = busy)
    }

    SettingsGroup {
        RowGo("Configuration", value = if (hasConfig) "Imported" else "None") { showConfig = true }
        // What the last import or removal said.
        message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 10.dp),
            )
        }
    }

    SettingsGroup("Behaviour", footer = "\"This app only\" applies the next time the VPN connects.") {
        SwitchRow(
            title = "Connect automatically",
            note = "When the drive can't be reached directly",
            checked = autoConnect,
            enabled = hasConfig,
            onChange = {
                autoConnect = it
                vpn.prefs.autoConnect = it
            },
        )
        SwitchRow(
            title = "Disconnect on exit",
            note = "Also 5 minutes after you leave the app or lock the phone. Waits for playback to end.",
            checked = autoDisconnect,
            onChange = {
                autoDisconnect = it
                vpn.prefs.autoDisconnect = it
            },
        )
        SwitchRow(
            title = "This app only",
            note = "Other apps stay off the VPN",
            checked = appOnly,
            onChange = {
                appOnly = it
                vpn.prefs.appOnly = it
            },
        )
        if (!appOnly) {
            Text(
                "With this off, the VPN follows the routes in your WireGuard file and may carry other apps' traffic.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 10.dp),
            )
        }
    }

    if (showConfig) {
        SettingsSheet("Configuration", onDismiss = { showConfig = false }) {
            SettingsRows {
                RowDo(
                    title = if (hasConfig) "Replace configuration" else "Import configuration",
                    note = if (hasConfig) "Turns the VPN off and stores the new file" else "Choose your WireGuard .conf file",
                    enabled = !busy,
                ) {
                    showConfig = false
                    picker.launch(arrayOf("*/*"))
                }
                if (hasConfig) {
                    RowDo(
                        title = "Remove configuration",
                        note = "Deletes the stored file and its private key from this device",
                        enabled = !busy,
                        danger = true,
                    ) {
                        showConfig = false
                        askRemove = true
                    }
                }
            }
        }
    }

    if (askDisconnectAnyway) {
        AlertDialog(
            onDismissRequest = { askDisconnectAnyway = false },
            title = { SettingsDialogTitle("Video is playing") },
            text = { Text("Disconnecting now may stop playback. Otherwise the VPN will disconnect when playback ends.") },
            confirmButton = {
                TextButton(onClick = settingsClick {
                    askDisconnectAnyway = false
                    scope.launch { vpn.disconnect(force = true) }
                }) { Text("Disconnect now") }
            },
            dismissButton = {
                TextButton(onClick = settingsClick { askDisconnectAnyway = false }) { Text("After playback") }
            },
        )
    }

    if (askRemove) {
        AlertDialog(
            onDismissRequest = { askRemove = false },
            title = { SettingsDialogTitle("Remove WireGuard configuration?") },
            text = { Text("This disconnects the VPN and deletes the stored configuration and its private key from this device. Your WireGuard server is not changed.") },
            confirmButton = {
                TextButton(onClick = settingsClick {
                    askRemove = false
                    scope.launch {
                        if (vpn.removeConfig()) {
                            messageIsError = false
                            message = "Configuration removed."
                        } else {
                            messageIsError = true
                            message = "Stop playback before removing the configuration."
                        }
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = settingsClick { askRemove = false }) { Text("Cancel") } },
        )
    }
}

/** The state line under the switch: a few words, an optional longer line, and the dot (green, red, or grey for null). */
private class VpnStatus(val title: String, val detail: String? = null, val ok: Boolean? = null)

private fun describe(state: VpnState): VpnStatus = when (state) {
    VpnState.NoConfig -> VpnStatus("No configuration", "Import your WireGuard .conf file under Configuration.")
    VpnState.Disconnected -> VpnStatus("Disconnected")
    VpnState.Connecting -> VpnStatus("Connecting…")
    is VpnState.Connected -> when (state.serverReachable) {
        true -> VpnStatus("Connected", "Your drive answers through the VPN.", ok = true)
        false -> VpnStatus(
            "Connected, but your drive did not answer",
            "Check that the drive is on and that AllowedIPs in your WireGuard file include its address.",
            ok = false,
        )
        null -> VpnStatus("Connected", ok = true)
    }
    VpnState.NeedsPermission -> VpnStatus(
        "Permission needed",
        "Android needs your permission to create a VPN. Turn WireGuard on and accept the request.",
        ok = false,
    )
    is VpnState.Error -> VpnStatus("VPN problem", state.message, ok = false)
}
