package com.skywing.desktop.network

import com.skywing.desktop.ShareHosts
import com.skywing.desktop.SignInKind
import com.skywing.desktop.WindowsShareProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Signing in again (design 5.3). At start the saved drives that sign in with a username and password are signed in to
 * once more, in the background, with what Windows Credential Manager remembers; with Remember password off there is
 * nothing to sign in with, and the drive says so when one of its videos is played ([signInNeeded]) or it is opened
 * ([needsSignInToOpen]). Nothing here ever writes or reads a password.
 */
internal object Reconnect {
    /**
     * Signs in to each saved drive in [profiles] that uses a username and password, once, off the screen thread: its
     * server is asked first ([resolve], which remembers the address that answered), and a drive whose server doesn't
     * answer is skipped without signing in. [connect] passes no user and password, so Windows uses the sign-in it
     * remembers. Failures are quiet: a sign-in that fails is in the answer, one that couldn't be made is left out, as
     * is a skipped drive. The answer is by drive name.
     */
    suspend fun all(
        profiles: List<WindowsShareProfile>,
        connect: (WindowsShareProfile) -> Connected,
        resolve: (String) -> String? = ShareHosts::resolve,
    ): Map<String, Connected> = withContext(Dispatchers.IO) {
        val answers = HashMap<String, String?>()
        val results = LinkedHashMap<String, Connected>()
        for (drive in profiles.filter { it.signIn == SignInKind.PASSWORD }.distinctBy { it.name.trim().lowercase() }) {
            ensureActive()
            val host = ShareHosts.hostOf(drive.primaryAddress) ?: continue
            // A server is asked once, however many of its drives are saved.
            val key = host.lowercase()
            val answered = if (key in answers) answers[key] else resolve(host).also { answers[key] = it }
            if (answered == null) continue
            ensureActive()
            results[drive.name] = try {
                connect(drive)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
        }
        results
    }

    /**
     * Signs [drive] in with what Windows remembers for it (no user, no password), on the address of its server that
     * answered last ([answeredOn]; its main host when that one did). Blocks on Windows: call off the screen thread.
     */
    fun connect(
        drive: WindowsShareProfile,
        connector: SmbConnector,
        answeredOn: (String) -> String? = ShareHosts::lastAnswered,
    ): Connected {
        val target = requireNotNull(DriveAddresses.parse(drive.primaryAddress)) { ADDRESS_HELP }
        return connector.connect(answeredOn(target.host) ?: target.host, target.share, null, null)
    }

    /**
     * The rows' status after [all], by drive name: "Connected via <the address that answered> · <kind>" for a drive it
     * signed in to, "Not connected" for one whose sign-in failed; a drive it skipped gets none. [kindOf] gives the
     * network an address is reached on ("Wi-Fi", "Ethernet"…) and may block.
     */
    fun statuses(
        profiles: List<WindowsShareProfile>,
        results: Map<String, Connected>,
        answeredOn: (String) -> String? = ShareHosts::lastAnswered,
        kindOf: (String) -> String,
    ): Map<String, DriveStatus> = results.mapNotNull { (name, result) ->
        val host = profiles.firstOrNull { it.name == name }?.let { ShareHosts.hostOf(it.primaryAddress) } ?: return@mapNotNull null
        val address = answeredOn(host) ?: host
        name to if (result == Connected.Ok) DriveStatus(true, connectedVia(address, kindOf(address))) else DriveStatus(false, NOT_CONNECTED)
    }.toMap()

    /**
     * The name of the saved drive at [root] (`\\mainhost\share`) when it signs in with a username and password and
     * SkyWing isn't signed in to its server ([signedInTo], on its main host or any other address); else null. Asked
     * when a drive answered but a file on it can't be read. A lookup: never a call to Windows or the drive.
     */
    fun signInNeeded(
        root: String,
        profiles: List<WindowsShareProfile>,
        signedInTo: (String) -> Boolean,
        othersOf: (String) -> List<String> = ShareHosts::othersOf,
    ): String? {
        val name = SavedDrives.alreadyADrive(root, profiles, othersOf) ?: return null
        val drive = profiles.firstOrNull { it.name == name } ?: return null
        if (drive.signIn != SignInKind.PASSWORD) return null
        val server = addressesOf(drive).let { mine -> mine + mine.flatMap(othersOf) }
        return if (server.any(signedInTo)) null else drive.name
    }

    /**
     * Before Open lists [drive] through [address] (the address of its server that answered): a drive that signs in with
     * a username and password and that SkyWing isn't signed in to signs in first, with what Windows remembers. True when
     * Windows says that sign-in is wrong or missing, so Open asks to sign in again instead (the dialog at Sign in, R15).
     * Blocks on Windows: call off the screen thread.
     */
    fun needsSignInToOpen(
        drive: WindowsShareProfile,
        address: String,
        connector: SmbConnector,
        othersOf: (String) -> List<String> = ShareHosts::othersOf,
    ): Boolean {
        if (drive.signIn != SignInKind.PASSWORD) return false
        val target = DriveAddresses.parse(drive.primaryAddress) ?: return false
        val server = addressesOf(drive) + othersOf(target.host) + address
        if (server.any(connector::signedInTo)) return false
        return asksToSignIn(connector.connect(address, target.share, null, null))
    }

    /**
     * True when Windows answered a sign-in with a wrong or missing one (86, 1326, 1244 = ERROR_NOT_AUTHENTICATED: the
     * username or password is wrong, or there is none). Then Open and Check connection open the dialog at Sign in for
     * the drive (design 5.3, R15).
     */
    fun asksToSignIn(signIn: Connected?): Boolean =
        signIn is Connected.Failed && SmbErrors.kindOf(signIn.code) == SmbErrors.Kind.WRONG_SIGN_IN
}
