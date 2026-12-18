package com.deepak.videolibrary.server

import com.skywing.client.connect.ConnectionState

/** What the player does after a server stream fails (D-083). */
sealed interface AfterServerError {
    /** Rebuild the queue over SMB at the same film and moment, with no message. */
    data object SwitchToSmb : AfterServerError
    /** The player's existing retry, worded for the server. */
    data object RetryServer : AfterServerError

    /** A server-only library has no drive to go on from: the player says why, and Retry asks the server again (D-132). */
    data object Stop : AfterServerError
}

/**
 * After a server stream failed. An HTTP reply ([httpStatus]) is an answer, not "no answer": the film goes on over SMB,
 * which plays it or says why as today; so does a device the server [removed]. Otherwise the check decides.
 * A [serverOnly] library never switches to SMB: it stops instead (Phase 4C).
 */
fun afterServerError(
    stateAfterCheck: ConnectionState?,
    removed: Boolean = false,
    httpStatus: Int? = null,
    serverOnly: Boolean = false,
): AfterServerError = when {
    httpStatus == null && !removed && stateAfterCheck.isUsableServer() -> AfterServerError.RetryServer
    serverOnly -> AfterServerError.Stop
    else -> AfterServerError.SwitchToSmb
}
