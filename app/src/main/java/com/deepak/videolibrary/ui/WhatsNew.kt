package com.deepak.videolibrary.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The "What's new" notes. [RELEASE] changes whenever the notes below change, so the pop-up shows once per set of notes
 * (not on every build), and can be opened again from Settings.
 */
internal object WhatsNew {
    const val RELEASE = "2026-12-08-server"

    val notes: List<Pair<String, String>> = listOf(
        "SkyWing Server" to "Attach this library to your SkyWing Server in Settings > Connection > SkyWing Server. The server scans the drive, and this device fills its library from the server.",
        "Play from the server, at home and away" to "Videos play from the server, also away from home. If the server goes away during a film, it carries on over the drive from the same moment. A note tells you once when a large video may pause away from home.",
        "Hides follow you" to "Hiding and unhiding are sent to the server, so your other devices see them too. Taps made while the server is away are sent later.",
        "Downloads from the server" to "Downloads come from the server when it is there, and carry on where they stopped.",
        "Moving and deleting files" to "Move, copy, rename and delete work on the drive at home, or away with Remote access on. The server then rescans those places.",
        "Server settings" to "Scan now, paired devices, a pairing code and the admin password are on the SkyWing Server page. Stop using SkyWing Server keeps your library on this device.",
        "Not attached? Nothing changes" to "A library that is not attached works exactly as before.",
    )

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("whats_new", Context.MODE_PRIVATE)

    fun seen(context: Context): Boolean = prefs(context).getString("seen", null) == RELEASE

    fun markSeen(context: Context) {
        prefs(context).edit().putString("seen", RELEASE).apply()
    }
}

@Composable
internal fun WhatsNewDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("What's new") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                WhatsNew.notes.forEach { (title, body) ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Got it") } },
    )
}
