package com.deepak.videolibrary.server

import com.skywing.client.connect.ApiResult

/**
 * The server's admin unlock as this device sees it, one for the whole app (Build 2, design 5.1): the admin page, the
 * artwork pages and the artwork setup ask it, so one password covers them all, as it does on the server.
 */
class AdminGate(
    private val unlockCall: suspend (CharArray) -> ApiResult<*>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Volatile private var openUntil = 0L

    /** The server took the password less than [OPEN_MS] ago. */
    fun isOpen(): Boolean = clock() < openUntil

    /** Sends [password] to the server and opens on its yes. [password] is all zeroes afterwards, whatever happens. */
    suspend fun unlock(password: CharArray): ApiResult<*> {
        val result = try {
            unlockCall(password)
        } finally {
            password.fill('\u0000')
        }
        if (result is ApiResult.Ok) openUntil = clock() + OPEN_MS
        return result
    }

    /** The server wants the password again, the password changed, or this library left the server. */
    fun close() {
        openUntil = 0
    }

    companion object {
        /** The unlock lasts 10 minutes on the server; this device asks again a minute early. */
        const val OPEN_MS = 9 * 60_000L
    }
}
