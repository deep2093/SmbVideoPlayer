package com.skywing.desktop

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Asks before the window closes while artwork loads (owner, 2026-12-01: "if aRWORKS LOADING AND USER CLICK CLOSE
 * BUTTON POP UP should comes to tell if you quit it will going to stop the fetching of artwork"). Closing stops the
 * lookup; the next start goes on with what is left when automatic lookup is on.
 */
@Stable
internal class CloseGuard {
    /** What is loading now as (done, total), read when the window is asked to close. */
    var loading: () -> Pair<Int, Int>? = { null }

    /** Stops what is loading and waits until its last results are saved; every close runs it first. */
    var stopLoading: suspend () -> Unit = {}

    /** The loading the question shows, while it is asked. */
    var asking by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** True when the window may close now; otherwise the question is asked first. */
    fun mayClose(): Boolean {
        val now = loading() ?: return true
        asking = now
        return false
    }

    /** The question was answered, either way. */
    fun answered() {
        asking = null
    }
}

/** The question itself, in the owner's approved words. Esc and a click outside keep SkyWing open. */
@Composable
internal fun CloseWhileLoadingDialog(progress: Pair<Int, Int>, onKeepOpen: () -> Unit, onCloseAnyway: () -> Unit) {
    val theme = LocalSkyTheme.current
    AlertDialog(
        onDismissRequest = onKeepOpen,
        containerColor = theme.menu,
        titleContentColor = theme.ink,
        textContentColor = theme.ink,
        title = { Text("Artwork is still loading (${progress.first} of ${progress.second})") },
        text = { Text("If you close SkyWing now, loading stops.", color = theme.muted) },
        confirmButton = { SkyButton("Keep open", onKeepOpen) },
        dismissButton = { SkyButton("Close anyway", onCloseAnyway, primary = false) },
    )
}
