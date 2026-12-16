package com.deepak.videolibrary.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.server.AdminUnlockFlow
import com.deepak.videolibrary.server.REMEMBER_TICK
import com.deepak.videolibrary.server.SCREEN_LOCK_LINE
import com.deepak.videolibrary.server.ServerServices
import com.deepak.videolibrary.server.TypedAsk
import com.deepak.videolibrary.server.TypedExtra
import com.deepak.videolibrary.server.unlockAvailability

/**
 * How this screen gets the server's admin unlock (Build 2): ask it with [AdminUnlockFlow.ask], and place
 * [AdminUnlockDialog] on the same screen. It ends with the screen: a prompt still open then goes, and nothing runs.
 */
@Composable
internal fun rememberAdminUnlock(server: ServerServices, onMessage: (String) -> Unit): AdminUnlockFlow {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val say by rememberUpdatedState(onMessage)
    return remember(server, context) {
        AdminUnlockFlow(
            gate = server.gate,
            saved = server.savedPassword,
            availability = { unlockAvailability(context) },
            phone = PlatformPhonePrompt(context),
            scope = scope,
            onMessage = { say(it) },
        )
    }
}

/** The password dialog while [flow] needs one. Place it last on a screen, so it opens over a sheet that asked for it. */
@Composable
internal fun AdminUnlockDialog(flow: AdminUnlockFlow) {
    val ask by flow.typed.collectAsStateWithLifecycle()
    val sending by flow.sending.collectAsStateWithLifecycle()
    ask?.let { AdminPasswordDialog(it, sending, onUnlock = flow::submit, onCancel = flow::cancel) }
}

/** Asks for the server's admin password. [onUnlock] gets it, and the tick box, and wipes it. */
@Composable
internal fun AdminPasswordDialog(ask: TypedAsk, sending: Boolean, onUnlock: (CharArray, Boolean) -> Unit, onCancel: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var remember by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { SettingsDialogTitle("Admin password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ask.note?.let { Text(it) }
                PasswordPillField(password, { password = it }, "Admin password", Modifier.fillMaxWidth())
                when (ask.extra) {
                    TypedExtra.TICK_BOX -> TickRow(REMEMBER_TICK, remember) { remember = it }
                    TypedExtra.SCREEN_LOCK_LINE ->
                        Text(SCREEN_LOCK_LINE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TypedExtra.NONE -> Unit
                }
            }
        },
        confirmButton = {
            TextButton(enabled = password.isNotEmpty() && !sending, onClick = settingsClick {
                val chars = password.toCharArray()
                password = ""
                onUnlock(chars, remember && ask.extra == TypedExtra.TICK_BOX)
            }) { Text("Unlock") }
        },
        dismissButton = { TextButton(onClick = settingsClick(onCancel)) { Text("Cancel") } },
    )
}

/** A tick box with its words: the whole line takes the tap. */
@Composable
private fun TickRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Checkbox) { on -> haptics.toggle(on); onChange(on) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SkyCheckbox(checked = checked, onCheckedChange = null)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
