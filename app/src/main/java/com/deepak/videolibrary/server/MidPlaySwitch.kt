package com.deepak.videolibrary.server

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState

/** What the player does after a server stream fails (D-083). */
sealed interface AfterServerError {
    /** Rebuild the queue over SMB at the same film and moment, with no message. */
    data object SwitchToSmb : AfterServerError

    /**
     * Neither the server nor the drive was found: on over SMB all the same, as a VPN may reach it, but not for the rest of this
     * play. The server may be the one that comes back first, and Retry asks it again (D-173).
     */
    data object TryTheDrive : AfterServerError

    /** The player's existing retry, worded for the server. */
    data object RetryServer : AfterServerError

    /** A server-only library has no drive to go on from: the player says why, and Retry asks the server again (D-132). */
    data object Stop : AfterServerError

    /** The server answers at its other address (the phone left home or came back): start again there, same moment (D-153). */
    data object AskAgain : AfterServerError

    /** The server is there but not with this smaller copy: on with the film's own file, same moment (D-153). */
    data object BackToOriginal : AfterServerError
}

/** How often a film may follow the server to its other address without a picture in between. */
private const val MOST_MOVES = 2

/**
 * After a server stream failed. An HTTP reply of the server ([httpStatus]) is an answer, not "no answer": the film goes on
 * over SMB, which plays it or says why as today; so does a device the server [removed]. Otherwise the check decides.
 * A [serverOnly] library never switches to SMB: it stops instead (Phase 4C).
 *
 * Phase 5B (D-153) comes first: [playedVia] is the address the film played from, [moves] how often it has followed the
 * server already, [converted] whether it was a smaller copy, and [retries] how often it has been tried again since the
 * last picture. A copy that is refused gives way to the original, and so does one that drops, or can't be had now ([forNow]), twice.
 */
fun afterServerError(
    stateAfterCheck: ConnectionState?,
    removed: Boolean = false,
    httpStatus: Int? = null,
    serverOnly: Boolean = false,
    playedVia: Address? = null,
    converted: Boolean = false,
    retries: Int = 0,
    moves: Int = 0,
    forNow: Boolean = false,
): AfterServerError = when {
    httpStatus == null && !removed && playedVia != null && moves < MOST_MOVES &&
        stateAfterCheck is ConnectionState.Server && stateAfterCheck.address != playedVia -> AfterServerError.AskAgain
    converted && !removed && forNow && retries == 0 -> AfterServerError.RetryServer
    converted && !removed && httpStatus != null && httpStatus != 401 && httpStatus != 403 -> AfterServerError.BackToOriginal
    converted && !removed && httpStatus == null && stateAfterCheck.isUsableServer() && retries >= 1 -> AfterServerError.BackToOriginal
    httpStatus == null && !removed && stateAfterCheck.isUsableServer() -> AfterServerError.RetryServer
    serverOnly -> AfterServerError.Stop
    httpStatus == null && !removed && stateAfterCheck is ConnectionState.Offline -> AfterServerError.TryTheDrive
    else -> AfterServerError.SwitchToSmb
}

/**
 * Whether Retry asks the server anew (D-173): the film is one of its own and plays over the drive only because the server was
 * away when it was opened. Not after a switch to the drive for the rest of this play ([serverOff]).
 */
fun retryAsksTheServer(source: PlaySource?, serverId: String?, serverOff: Boolean): Boolean =
    source is PlaySource.Smb && serverId != null && !serverOff

/** The last moments of a film. One that hasn't said its length yet ([C.TIME_UNSET]) is only starting. */
fun atItsEnd(positionMs: Long, durationMs: Long): Boolean = durationMs != C.TIME_UNSET && durationMs - positionMs <= 2_000

/** Who deals with an error of the player. */
enum class ErrorRoute { SMOOTHING, SERVER, BACK_TO_ORIGINAL, SAY_SO }

/**
 * The order in which the player's errors are asked: the smoothing engine's own, then a server stream that doesn't load, then
 * anything else about a smaller copy (its pieces or their decoder), which the original may well play. Not the copy's
 * fault, so said as before: a decoder another app took away, and the sound output.
 */
@OptIn(UnstableApi::class)
fun errorRoute(errorCode: Int, smoothing: Boolean, fromServer: Boolean, converted: Boolean): ErrorRoute = when {
    smoothing && (
        errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED ||
            errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED
        ) -> ErrorRoute.SMOOTHING
    fromServer && (errorCode in 2000..2999 || errorCode == PlaybackException.ERROR_CODE_TIMEOUT) -> ErrorRoute.SERVER
    converted && errorCode != PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED && errorCode !in 5000..5999 -> ErrorRoute.BACK_TO_ORIGINAL
    else -> ErrorRoute.SAY_SO
}
