package com.deepak.videolibrary.server

import com.skywing.client.connect.ConnectionState

/** What the player does after a server stream fails (D-083). */
sealed interface AfterServerError {
    /** Rebuild the queue over SMB at the same film and moment, with no message. */
    data object SwitchToSmb : AfterServerError
    /** The player's existing retry, worded for the server. */
    data object RetryServer : AfterServerError
}

fun afterServerError(stateAfterCheck: ConnectionState?): AfterServerError =
    if (stateAfterCheck.isUsableServer()) AfterServerError.RetryServer else AfterServerError.SwitchToSmb
