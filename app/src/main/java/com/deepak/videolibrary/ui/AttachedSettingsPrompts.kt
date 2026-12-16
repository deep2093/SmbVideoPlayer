package com.deepak.videolibrary.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.ServiceLocator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock

/**
 * While attached, a consent or StashDB address change asks for the admin unlock first (the phone's fingerprint or PIN, or
 * the password typed; Build 2), and a change the server did not take says so (Phase 3B, D-107). Shows nothing while not
 * attached.
 */
@Composable
internal fun AttachedSettingsPrompts() {
    val context = LocalContext.current
    val services = remember(context) { ServiceLocator.get(context) }
    val attached = remember(services) { services.attachedSettings } ?: return
    val server = remember(services) { services.server } ?: return
    val asking by attached.passwordNeeded.collectAsStateWithLifecycle()
    val notice by attached.notice.collectAsStateWithLifecycle()
    val unlock = rememberAdminUnlock(server) { attached.say(it) }

    LaunchedEffect(asking, attached, unlock) {
        // Held until the change is sent or dropped, so a page that holds these prompts twice asks once.
        if (asking) attached.asking.withLock {
            if (attached.passwordNeeded.value) {
                unlock.ask(
                    then = { attached.sendWaiting() },
                    onCancel = { attached.cancelPassword() },
                    why = "Changing what may be looked up online needs SkyWing Server's admin password.",
                )
                attached.passwordNeeded.first { !it }
            }
        }
    }
    AdminUnlockDialog(unlock)
    notice?.let { text ->
        AlertDialog(
            onDismissRequest = { attached.closeNotice() },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = settingsClick { attached.closeNotice() }) { Text("OK") } },
        )
    }
}
