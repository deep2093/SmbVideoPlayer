package com.deepak.videolibrary.server

import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState

/** The one-line connection state for Settings (doc 06 section 5). */
fun serverStatusLine(state: ConnectionState?, removed: Boolean): String = when {
    removed -> "This device was removed from the server. Stop using SkyWing Server, then attach again."
    state is ConnectionState.Server && state.serverTooOld -> "The server needs an update"
    state is ConnectionState.Server && state.address == Address.HOME -> "Connected at home"
    state is ConnectionState.Server -> "Connected away from home"
    state is ConnectionState.AppTooOld -> "Update SkyWing to use this server"
    state is ConnectionState.Fallback -> "Using the drive directly"
    state is ConnectionState.Offline -> "Server offline"
    else -> "Checking…"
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
        SyncAction.SUCCESS -> "done"
        SyncAction.RETRY -> "will try again"
        SyncAction.REMOVED -> "this device was removed"
        null -> "running"
    }
    return "Last sync: ${time(at)}, $result"
}
