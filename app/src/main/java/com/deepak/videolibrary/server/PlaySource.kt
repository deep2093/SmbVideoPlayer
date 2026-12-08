package com.deepak.videolibrary.server

import com.deepak.videolibrary.ui.PHONE_URI_PREFIX
import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState

/** Where one queue item plays from (D-083). */
sealed interface PlaySource {
    data object Phone : PlaySource
    data object Smb : PlaySource
    data class Server(val via: Address) : PlaySource
}

/**
 * A phone file stays on the phone; a linked row plays from a usable server; anything else plays over SMB as today.
 * A device the server [removed] plays over SMB.
 */
fun choosePlaySource(relativePath: String, serverId: String?, state: ConnectionState?, removed: Boolean = false): PlaySource = when {
    relativePath.startsWith(PHONE_URI_PREFIX) -> PlaySource.Phone
    !removed && serverId != null && state is ConnectionState.Server && !state.serverTooOld -> PlaySource.Server(state.address)
    else -> PlaySource.Smb
}
