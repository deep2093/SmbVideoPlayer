package com.deepak.videolibrary.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.ServiceLocator
import kotlinx.coroutines.launch

/**
 * While attached, a consent or StashDB address change asks for the admin password first, and a change the server did
 * not take says so (Phase 3B, D-107). Shows nothing while not attached.
 */
@Composable
internal fun AttachedSettingsPrompts() {
    val context = LocalContext.current
    val attached = remember(context) { ServiceLocator.get(context).attachedSettings } ?: return
    val scope = rememberCoroutineScope()
    val asking by attached.passwordNeeded.collectAsStateWithLifecycle()
    val notice by attached.notice.collectAsStateWithLifecycle()
    var password by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    if (asking) {
        AlertDialog(
            onDismissRequest = { password = ""; problem = null; attached.cancelPassword() },
            title = { SettingsDialogTitle("Admin password") },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text("Changing what may be looked up online needs SkyWing Server's admin password.")
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Admin password") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    problem?.let { Text(it) }
                }
            },
            confirmButton = {
                TextButton(enabled = password.isNotEmpty() && !busy, onClick = settingsClick {
                    val chars = password.toCharArray()
                    password = ""
                    busy = true
                    scope.launch {
                        problem = attached.unlockAndSend(chars)
                        busy = false
                    }
                }) { Text("Unlock") }
            },
            dismissButton = { TextButton(onClick = settingsClick { password = ""; problem = null; attached.cancelPassword() }) { Text("Cancel") } },
        )
    }
    notice?.let { text ->
        AlertDialog(
            onDismissRequest = { attached.closeNotice() },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = settingsClick { attached.closeNotice() }) { Text("OK") } },
        )
    }
}
