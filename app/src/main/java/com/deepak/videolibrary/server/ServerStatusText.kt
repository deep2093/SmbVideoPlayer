package com.deepak.videolibrary.server

import com.skywing.client.skywing.SharedFolderSyncResult
import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState

/** The one-line connection state for Settings (doc 06 section 5). */
fun serverStatusLine(state: ConnectionState?, removed: Boolean): String = when {
    removed -> "This device was removed from the server. Stop using SkyWing Server, then attach again."
    state is ConnectionState.Server && state.address == Address.HOME -> "Connected at home"
    state is ConnectionState.Server -> "Connected away from home"
    state is ConnectionState.AppTooOld -> "Update SkyWing to use this server"
    state is ConnectionState.Fallback -> "Using the drive directly"
    state is ConnectionState.Offline -> "Server offline"
    else -> "Checking…"
}

/** Under "Connected": where this device is, the server's last scan, and that a server older than the kit lacks something (D-149). */
fun connectedDetail(state: ConnectionState.Server, scanLine: String?): String = listOfNotNull(
    if (state.address == Address.HOME) "At home" else "Away from home",
    scanLine,
    "Update the server for this app's newest features".takeIf { state.serverTooOld },
).joinToString(" · ")

/** What "Stop using SkyWing Server" asks first, and says once done. */
data class LeaveWords(val question: String, val done: String)

/** The words for leaving the server. A server-only device has no drive to go back to, and leaving clears its library (D-133). */
fun leaveWords(serverOnly: Boolean): LeaveWords = if (serverOnly) {
    LeaveWords(
        question = "This device leaves the server and its library is cleared. Pair again to get it back.",
        done = "Stopped using SkyWing Server. Set this device up again on the Videos page.",
    )
} else {
    LeaveWords(
        question = "This device leaves the server. Your library, hidden items and progress stay on this device, and it reads the drive directly again.",
        done = "Stopped using SkyWing Server. The library is back on the drive.",
    )
}

/** The Home note shows only while offline, unless it was closed in this same state. */
fun showOfflineNote(state: ConnectionState?, dismissedFor: ConnectionState?): Boolean =
    state is ConnectionState.Offline && dismissedFor != state

/** A closed note stays closed only while the state is the one it was closed in. */
fun keptDismissal(state: ConnectionState?, dismissedFor: ConnectionState?): ConnectionState? =
    dismissedFor.takeIf { it == state }

/** Diagnostics' "Last sync" line: when, and what the job did. */
fun lastSyncLine(status: SyncStatus, time: (Long) -> String): String {
    val at = status.at ?: return "Last sync: not yet"
    val result = when (status.action) {
        SyncAction.SUCCESS -> if (status.folders == null) "done" else "done, but not your folders"
        SyncAction.RETRY -> "will try again"
        SyncAction.REMOVED -> "this device was removed"
        null -> "running"
    }
    return "Last sync: ${time(at)}, $result"
}

/** What Diagnostics says when the folders could not be shared in [run] (Phase 6C); null when they were, or an older server has none. */
fun foldersProblem(run: SyncRun): String? {
    val failed = run.folders is SharedFolderSyncResult.Failed && !run.folders.serverTooOld() && !run.folders.isRemoved()
    if (!failed && run.foldersStopped == null) return null
    val space = if (run.foldersStopped in setOf("IOException", "SQLiteFullException")) " Check the free space on this device." else ""
    return "Your folders could not be shared with your other devices yet. The next sync tries again.$space"
}
