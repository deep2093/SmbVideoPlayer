package com.deepak.videolibrary.server

import com.deepak.videolibrary.ui.PHONE_URI_PREFIX
import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState

/** Where one queue item plays from (D-083). */
sealed interface PlaySource {
    data object Phone : PlaySource
    data object Smb : PlaySource
    data class Server(val via: Address) : PlaySource

    /** A server-only library whose server can't be used now: there is no drive to play from (Phase 4C, D-132). */
    data object Unavailable : PlaySource
}

/** What the player says when a server-only library can't reach its server (D-132). */
const val SERVER_UNREACHABLE = "SkyWing Server can't be reached right now."

/** What the player says when the server answered but couldn't play the film, on a server-only library (D-132). */
const val SERVER_COULD_NOT_PLAY = "SkyWing Server couldn't play this video."

/**
 * A phone file stays on the phone; a linked row plays from a usable server; anything else plays over SMB as today.
 * A device the server [removed] plays over SMB. A [serverOnly] library has no SMB: it is [PlaySource.Unavailable].
 */
fun choosePlaySource(
    relativePath: String,
    serverId: String?,
    state: ConnectionState?,
    removed: Boolean = false,
    serverOnly: Boolean = false,
): PlaySource = when {
    relativePath.startsWith(PHONE_URI_PREFIX) -> PlaySource.Phone
    !removed && serverId != null && state is ConnectionState.Server && !state.serverTooOld -> PlaySource.Server(state.address)
    serverOnly -> PlaySource.Unavailable
    else -> PlaySource.Smb
}
