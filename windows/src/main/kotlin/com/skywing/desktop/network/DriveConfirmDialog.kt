package com.skywing.desktop.network

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import com.skywing.desktop.LocalSkyTheme
import com.skywing.desktop.SkyButton
import com.skywing.desktop.WindowChrome
import com.skywing.desktop.fingerScroll
import com.skywing.desktop.skyClickable
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import com.skywing.desktop.ui.theme.SkyRadius

/**
 * Asks before SkyWing forgets a drive (design 5.2 Replace, 5.4 Remove): [title] and [text] from [replaceConfirm] or
 * [removeConfirm], the danger button [action] ("Replace" or "Remove") and Cancel. A separate window, so it shows above
 * the Add network drive dialog and the video. Cancel has the focus at first; Esc and the window's ✕ cancel.
 */
@Composable
internal fun DriveConfirmDialog(title: String, text: String, action: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val theme = LocalSkyTheme.current
    DialogWindow(
        onCloseRequest = onCancel,
        title = title,
        state = rememberDialogState(width = 480.dp, height = 320.dp),
        resizable = false,
        onKeyEvent = { escapeDoes(it, onCancel) },
    ) {
        LaunchedEffect(theme) { WindowChrome.apply(window, theme) }
        DriveConfirmContent(title, text, action, onConfirm, onCancel)
    }
}

/** What [DriveConfirmDialog] shows. The text scrolls when large text doesn't fit; the buttons always show. */
@Composable
internal fun DriveConfirmContent(title: String, text: String, action: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    val cancel = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().background(c.layer3).onPreviewKeyEvent { escapeDoes(it, onCancel) }.padding(24.dp)) {
        val scroll = rememberScrollState()
        Column(
            Modifier.weight(1f).fillMaxWidth().fingerScroll(scroll).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, color = c.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(text, color = c.text, style = MaterialTheme.typography.bodyMedium)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SkyButton(CANCEL, onCancel, Modifier.focusRequester(cancel), primary = false)
            DangerButton(action, onConfirm)
        }
    }
    LaunchedEffect(Unit) { runCatching { cancel.requestFocus() } }
}

/** A button in the danger colour, for an action that can't be undone. */
@Composable
private fun DangerButton(text: String, onClick: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    Row(
        Modifier.heightIn(min = LocalAdaptive.current.minTarget).clip(shape).background(c.danger)
            .skyClickable(onClick, role = Role.Button).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = c.base, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** Esc does [action] once, as the key goes down; both its key events stop here, so nothing else acts on them. */
internal fun escapeDoes(event: KeyEvent, action: () -> Unit): Boolean {
    if (event.key != Key.Escape) return false
    if (event.type == KeyEventType.KeyDown) action()
    return true
}

private const val CANCEL = "Cancel"
