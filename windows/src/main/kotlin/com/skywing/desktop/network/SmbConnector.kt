package com.skywing.desktop.network

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** What a sign-in came to: connected, or Windows' error [code] with its plain [message] (null when the user cancelled). */
internal sealed interface Connected {
    data object Ok : Connected

    data class Failed(val code: Int, val message: String?) : Connected
}

/** Whether Remember password saved the password in Credential Manager. */
internal sealed interface Remembered {
    data object Saved : Remembered

    /** Windows already remembers a sign-in SkyWing didn't write, as [user]; SkyWing leaves it as it is. */
    data class NotSaved(val user: String) : Remembered {
        fun message(server: String): String = "Windows already remembers another sign-in for $server, so this password isn't saved."
    }
}

/** The sign-in Credential Manager holds for a server, and whether SkyWing wrote it. */
internal data class RememberedSignIn(val user: String, val bySkyWing: Boolean)

/** A Windows error from a sign-in call; the message is [SmbErrors]' plain text for [code]. */
internal class SmbFailure(val code: Int) : IOException(SmbErrors.message(code))

/**
 * Signs in to network drives through Windows (design 5.3). The connection is Windows' own, so Java then reads
 * `\\host\share` as before; a password is kept only in Windows Credential Manager, in entries SkyWing marks as its own
 * and is the only one to change or delete. SkyWing cancels only connections this connector made.
 *
 * Every call blocks on Windows and the network: call off the screen thread.
 */
internal class SmbConnector(private val api: SmbApi = WindowsSmbApi) {
    /** The connections this connector made, by their name in lower case, with the name they were made with. */
    private val own = ConcurrentHashMap<String, String>()

    /** Every connection a sign-in through this connector answered Ok for (its own, and those Windows already had), in lower case. */
    private val signedIn = ConcurrentHashMap.newKeySet<String>()

    /**
     * Signs in to `\\host\share` for this Windows session (CONNECT_TEMPORARY, no drive letter), or to `\\host\IPC$`
     * when [share] is null, to list the server's shares.
     *
     * The three kinds of sign-in: Username and password passes both; Guest is [user] "guest" with an empty [password]
     * (`CharArray(0)`); the Windows sign-in is [user] and [password] null, and Windows uses the PC's own sign-in or the
     * one it remembers for that server.
     *
     * Windows allows one account per server (1219): then the connections this connector made to that server are
     * cancelled and the sign-in is tried once more; a connection SkyWing didn't make is never cancelled. For 1208 the
     * network provider's own code is the answer. [password] is cleared when this returns, whatever happens.
     *
     * Windows answers 0 for a connection it already has (Explorer's `\\host\IPC$`, one the user made), and cancelling
     * a remote name cancels every connection to it; so a connection that was there before, or that Windows can't say
     * about, never becomes this connector's own.
     */
    fun connect(host: String, share: String?, user: String?, password: CharArray?): Connected {
        val remote = "\\\\$host\\${share ?: "IPC$"}"
        try {
            val existed = own[key(remote)] == null && api.findConnection(remote) != ERROR_NOT_CONNECTED
            var code = attempt(remote, user, password)
            if (code == ERROR_SESSION_CREDENTIAL_CONFLICT) {
                val prefix = "\\\\${host.lowercase()}\\"
                own.keys.filter { it.startsWith(prefix) }.forEach(::cancelOwn)
                code = attempt(remote, user, password)
            }
            if (code != NO_ERROR) return Connected.Failed(code, SmbErrors.message(code))
            if (!existed) own[key(remote)] = remote
            signedIn += key(remote)
            return Connected.Ok
        } finally {
            password?.fill('\u0000')
        }
    }

    private fun attempt(remote: String, user: String?, password: CharArray?): Int {
        val code = api.addConnection(remote, user, password)
        if (code != ERROR_EXTENDED_ERROR) return code
        return api.lastProviderError().takeIf { it != NO_ERROR } ?: ERROR_EXTENDED_ERROR
    }

    /**
     * Cancels the connection to [remote] if this connector made it; any other name is left alone. Windows keeps a
     * connection that still has open files, and it stays this connector's, so a later call can try again.
     */
    fun cancelOwn(remote: String) {
        val key = key(remote)
        val name = own[key] ?: return
        val code = api.cancelConnection(name)
        if (code == NO_ERROR || code == ERROR_NOT_CONNECTED) {
            own.remove(key)
            signedIn.remove(key)
        }
    }

    /**
     * True when a sign-in through this connector to a share (or `IPC$`) on [host] answered Ok and that connection
     * wasn't cancelled since. Windows keeps one sign-in per server, so the server's other shares use it too. A lookup:
     * never blocks, never asks Windows.
     */
    fun signedInTo(host: String): Boolean {
        val prefix = "\\\\${host.trim().lowercase()}\\"
        return signedIn.any { it.startsWith(prefix) }
    }

    /** The disk shares of [host] that people open: no printers, no IPC, no admin or hidden shares (names ending in "$"). */
    fun listShares(host: String): Result<List<String>> {
        val listing = api.shares(host)
        if (listing.code != NO_ERROR) return Result.failure(SmbFailure(listing.code))
        return Result.success(
            listing.shares
                .filter { (it.type and STYPE_MASK) == STYPE_DISKTREE && (it.type and STYPE_SPECIAL) == 0 && !it.name.endsWith("$") }
                .map { it.name },
        )
    }

    /** The sign-in Credential Manager remembers for [host]; null when it remembers none or it can't be read now. */
    fun rememberedSignIn(host: String): RememberedSignIn? {
        val read = api.readCredential(host)
        if (read.code != NO_ERROR) return null
        return RememberedSignIn(read.user.orEmpty(), bySkyWing = read.comment == MARK)
    }

    /**
     * Remembers [user] and [password] in Credential Manager for every address in [targets] (the host and each other
     * address): CRED_TYPE_DOMAIN_PASSWORD, kept on this PC, marked as SkyWing's. When Windows already remembers a
     * sign-in SkyWing didn't write for any of them, nothing is written. [password] is cleared when this returns.
     *
     * @throws SmbFailure when Credential Manager can't be read or won't save the entry.
     */
    fun remember(targets: List<String>, user: String, password: CharArray): Remembered {
        try {
            for (target in targets) {
                val read = api.readCredential(target)
                when {
                    read.code == ERROR_NOT_FOUND -> Unit
                    read.code != NO_ERROR -> throw SmbFailure(read.code)
                    read.comment != MARK -> return Remembered.NotSaved(read.user.orEmpty())
                }
            }
            for (target in targets) {
                val code = api.writeCredential(target, user, password, MARK)
                if (code != NO_ERROR) throw SmbFailure(code)
            }
            return Remembered.Saved
        } finally {
            password.fill('\u0000')
        }
    }

    /**
     * Deletes the Credential Manager entries for [targets] that SkyWing wrote; any other entry stays. Every target is
     * tried before a failure is reported.
     *
     * @throws SmbFailure when an entry can't be read or deleted.
     */
    fun forget(targets: List<String>) {
        var failure: SmbFailure? = null
        for (target in targets) {
            val read = api.readCredential(target)
            val code = when {
                read.code != NO_ERROR -> read.code
                read.comment != MARK -> NO_ERROR
                else -> api.deleteCredential(target)
            }
            if (code != NO_ERROR && code != ERROR_NOT_FOUND && failure == null) failure = SmbFailure(code)
        }
        failure?.let { throw it }
    }

    private fun key(remote: String) = remote.trimEnd('\\').lowercase()

    private companion object {
        const val MARK = "SkyWing"
        const val NO_ERROR = 0
        const val ERROR_EXTENDED_ERROR = 1208
        const val ERROR_SESSION_CREDENTIAL_CONFLICT = 1219
        const val ERROR_NOT_FOUND = 1168
        const val ERROR_NOT_CONNECTED = 2250
        const val STYPE_MASK = 0xFF
        const val STYPE_DISKTREE = 0
        const val STYPE_SPECIAL = 0x80000000.toInt()
    }
}
