package com.deepak.videolibrary.server

import com.skywing.client.connect.ConnectionState

/** What the player does after a server stream fails (D-083). */
sealed interface AfterServerError {
    /** Rebuild the queue over SMB at the same film and moment, with no message. */
    data object SwitchToSmb : AfterServerError
    /** The player's existing retry, worded for the server. */
    data object RetryServer : AfterServerError
}

/**
 * After a server stream failed. An HTTP reply ([httpStatus]) is an answer, not "no answer": the film goes on over SMB,
 * which plays it or says why as today; so does a device the server [removed]. Otherwise the check decides.
 */
fun afterServerError(stateAfterCheck: ConnectionState?, removed: Boolean = false, httpStatus: Int? = null): AfterServerError =
    if (httpStatus == null && !removed && stateAfterCheck.isUsableServer()) AfterServerError.RetryServer else AfterServerError.SwitchToSmb
