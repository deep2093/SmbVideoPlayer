package com.deepak.videolibrary.server

/** What a server-only library's failed download says when the server answered but couldn't send the file (D-132). */
const val SERVER_COULD_NOT_SEND = "SkyWing Server couldn't send this file."

/**
 * The download job runs when a drive is saved (today's gate), or when the library is server-only (Phase 4C, D-132): it
 * has no drive settings, and its films come from the server.
 */
fun downloadsCanRun(driveSaved: Boolean, serverOnly: Boolean): Boolean = driveSaved || serverOnly

/** What one download does when its file can't come from the server now. */
sealed interface WithoutServer {
    /** A drive library: over SMB, as before. */
    data object OverSmb : WithoutServer

    /** Server-only and the server is away: the file waits in the queue, and the job runs again later. */
    data object Wait : WithoutServer

    /** Server-only, with nothing more to try: the file fails with [reason]. */
    data class Fail(val reason: String) : WithoutServer
}

/**
 * A drive library goes on over SMB. A server-only library has no drive: when the server answered but can't send the
 * file it fails at once; while the server is away it waits, until [maxAttempts] runs of the job have gone by.
 */
fun withoutServer(serverOnly: Boolean, serverAnswered: Boolean, attempt: Int, maxAttempts: Int): WithoutServer = when {
    !serverOnly -> WithoutServer.OverSmb
    serverAnswered -> WithoutServer.Fail(SERVER_COULD_NOT_SEND)
    attempt < maxAttempts -> WithoutServer.Wait
    else -> WithoutServer.Fail(SERVER_UNREACHABLE)
}
