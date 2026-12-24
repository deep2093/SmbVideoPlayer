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

/** What the player says away from home about a film that only the drive has, when the drive isn't in reach (D-174). */
const val PLAYS_ONLY_AT_HOME = "This video isn't on SkyWing Server, so it plays only at home."

/**
 * A film that only the drive has, while the device may be away from home: the server answers from outside, or nobody knows yet. The
 * drive may not be in reach there, so it is asked before the film is tried over it (D-174).
 */
fun asksTheDriveFirst(source: PlaySource, serverId: String?, state: ConnectionState?): Boolean =
    source == PlaySource.Smb && serverId == null && when (state) {
        null, ConnectionState.Offline -> true
        is ConnectionState.Server -> state.address == Address.OUTSIDE
        ConnectionState.Fallback, is ConnectionState.AppTooOld -> false
    }

/**
 * The drive didn't answer for such a film. With the server at its outside address that means: away from home, and the film can't be had
 * there. Not for a device the server [removed], and not before its list has come over once ([listed]): what it has isn't known then.
 */
fun playsOnlyAtHome(state: ConnectionState?, removed: Boolean, listed: Boolean): Boolean =
    listed && !removed && (state as? ConnectionState.Server)?.address == Address.OUTSIDE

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
    !removed && serverId != null && state is ConnectionState.Server -> PlaySource.Server(state.address)
    serverOnly -> PlaySource.Unavailable
    else -> PlaySource.Smb
}
