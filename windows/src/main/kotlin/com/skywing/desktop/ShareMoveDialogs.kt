package com.skywing.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import kotlinx.coroutines.launch

/**
 * Change address of a saved share (M4 item 5, spec 5.4). Check looks for a sample of the share's videos at the new
 * place; Save works after a check that reached it. Cancel, Esc or closing changes nothing; while saving they wait.
 * [otherAddresses] are the saved share's other addresses, emptied when the server changes.
 */
@Composable
internal fun ChangeAddressDialog(
    name: String,
    current: String,
    otherAddresses: String,
    onCheck: suspend (String) -> PlaceCheck,
    onSave: suspend (String) -> String?,
    onClose: () -> Unit,
) {
    val theme = LocalSkyTheme.current
    val scope = rememberCoroutineScope()
    var place by remember { mutableStateOf(current) }
    var checked by remember { mutableStateOf<PlaceCheck?>(null) }
    var checking by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val close = { if (!saving) onClose() }
    val title = "Change address of $name"
    MoveDialog(title, DpSize(580.dp, 420.dp), close) {
        Text("Use this when the drive moved to a new address or its share was renamed. Its history, pictures, folders and settings stay.", color = theme.ink)
        SkyField(place, {
            place = it
            checked = null
            problem = null
        }, "\\\\server\\share or \\\\server\\share\\folder", Modifier.fillMaxWidth())
        val result = checked
        val line = problem ?: result?.line ?: if (checking) "Checking…" else null
        if (line != null) Text(line, color = theme.muted, style = MaterialTheme.typography.bodySmall)
        if (result != null && result.reached && !result.clears) {
            Text("Few videos match. Save only if this is the same drive.", color = theme.colors.warning, style = MaterialTheme.typography.bodySmall)
        }
        if (result?.joins != null) {
            Text(
                "${result.joins} is in your library at this place. Save joins them: $name keeps its history, pictures, " +
                    "folders and settings, and ${result.joins} leaves the library.",
                color = theme.colors.warning, style = MaterialTheme.typography.bodySmall,
            )
        }
        if (otherAddresses.isNotBlank() && serverChanged(current, place)) {
            Text("Other addresses were for the old server.", color = theme.muted, style = MaterialTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkyButton("Check", {
                checking = true
                problem = null
                val asked = place
                scope.launch {
                    try {
                        val found = onCheck(asked)
                        if (asked == place) checked = found
                    } finally {
                        checking = false
                    }
                }
            }, enabled = !checking && !saving && place.isNotBlank(), primary = false)
            SkyButton("Save", {
                saving = true
                scope.launch {
                    try {
                        problem = onSave(place)
                    } finally {
                        saving = false
                    }
                    if (problem == null) onClose()
                }
            }, enabled = !checking && !saving && result?.reached == true)
            SkyButton("Cancel", close, enabled = !saving, primary = false)
        }
    }
}

/**
 * The offer (spec 5.5): the opened share at [place] looks like [offer]'s share, shown at [key] (where it lives now).
 * Esc or closing keeps them apart, like the button.
 */
@Composable
internal fun MoveOfferDialog(offer: OpenedShare.Offer, key: String, place: String, onUse: () -> Unit, onApart: () -> Unit) {
    val theme = LocalSkyTheme.current
    MoveDialog("Is this ${offer.name}?", DpSize(560.dp, 300.dp), onApart) {
        Text(
            "${offer.result.found} of ${offer.result.sampled} sample videos from ${offer.name} ($key) are here, with the same " +
                "names, sizes and dates. Use $place for ${offer.name}? Its history, pictures, folders and settings stay.",
            color = theme.ink,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkyButton("Use the new place", onUse)
            SkyButton("Keep them apart", onApart, primary = false)
        }
    }
}

/**
 * The join (spec 5.5a): the library share [join].copyName at [copyRoot] looks like [join].name. Esc or closing keeps
 * them apart, like the button.
 */
@Composable
internal fun JoinDialog(join: OpenedShare.Join, copyRoot: String, onJoin: () -> Unit, onApart: () -> Unit) {
    val theme = LocalSkyTheme.current
    MoveDialog("Is ${join.copyName} the same drive as ${join.name}?", DpSize(580.dp, 330.dp), onApart) {
        Text(
            "${join.result.found} of ${join.result.sampled} sample videos from ${join.name} (${join.key}) are in ${join.copyName} " +
                "($copyRoot), with the same names, sizes and dates. Join them? ${join.name} keeps its history, pictures, " +
                "folders and settings at the new place. Where you were in videos you watched in ${join.copyName} is kept too.",
            color = theme.ink,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkyButton("Join them", onJoin)
            SkyButton("Keep them apart", onApart, primary = false)
        }
    }
}

/** True when [typed] names a server and it isn't the one in [current]. */
private fun serverChanged(current: String, typed: String): Boolean {
    val now = ShareHosts.hostOf(typed) ?: return false
    return !now.equals(ShareHosts.hostOf(current), ignoreCase = true)
}

/**
 * A window above the video, like [PlaybackProblemDialog], with [title] at the top. Esc and closing call [onDismiss].
 * Its content scrolls when long names or large Windows scaling make it taller than the window.
 */
@Composable
private fun MoveDialog(title: String, size: DpSize, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val theme = LocalSkyTheme.current
    DialogWindow(onCloseRequest = onDismiss, title = title,
        state = rememberDialogState(width = size.width, height = size.height), resizable = false,
        onKeyEvent = { event ->
            val dismiss = event.type == KeyEventType.KeyUp && event.key == Key.Escape
            if (dismiss) onDismiss()
            dismiss
        }) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().background(theme.background).fingerScroll(scroll).verticalScroll(scroll).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(title, color = theme.ink, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
