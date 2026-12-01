package com.skywing.desktop.network

import com.skywing.desktop.LibrarySync
import com.skywing.desktop.ShareHosts
import com.skywing.desktop.SignInKind
import com.skywing.desktop.WindowsMediaEntry
import com.skywing.desktop.WindowsMediaIndex
import com.skywing.desktop.WindowsShareBrowser
import com.skywing.desktop.WindowsShareProfile
import com.skywing.desktop.WindowsShareProfileStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the Network shares page does to saved drives (design 5.2–5.5; rulings R17–R19): add one (Keep or Replace),
 * remove one, and save an Edit. Each call runs off the screen thread and answers with the page's message; nothing
 * it calls ends in a crash. A password handed in is cleared once used, whatever happens.
 *
 * [scan] is today's Add to library of the whole share (null when done, else its problem); [signOut] collects a
 * server's addresses before [forget] clears them; [index] is the library, for a rename.
 */
internal class DriveActions(
    val profiles: WindowsShareProfileStore,
    private val forget: DriveForget,
    private val remember: (targets: List<String>, user: String, password: CharArray) -> Remembered,
    private val scan: suspend (root: String, name: String) -> String?,
    private val signOut: DriveSignOut? = null,
    private val index: WindowsMediaIndex? = null,
    private val othersOf: (String) -> List<String> = ShareHosts::othersOf,
) {
    /**
     * Adds [drive]: Keep saves it, remembers [signIn] and scans it in; Replace first forgets [replacing] (refused while
     * its video is [playing]; a forget that stops adds nothing). A drive that can't be scanned stays saved.
     */
    suspend fun add(drive: WindowsShareProfile, signIn: Pair<String, CharArray>?, replacing: ReplaceChoice?, playing: File?): String =
        withContext(Dispatchers.IO) {
            try {
                var signedOut: String? = null
                if (replacing != null) {
                    val oldRoot = rootOf(replacing.address)
                    forget.blockedBy(playing, oldRoot, replacing.name)?.let { return@withContext it }
                    val gone = forgetDrive(oldRoot, replacing.name, nextHost = ShareHosts.hostOf(drive.primaryAddress))
                    if (gone.stop != null) return@withContext gone.stop
                    signedOut = gone.note
                }
                val host = ShareHosts.hostOf(drive.primaryAddress) ?: return@withContext ADDRESS_HELP
                val all = profiles.save(drive)
                registerServer(host, all)
                val note = signIn?.let { rememberSignIn(host, serverTargets(host, all, othersOf), it) }
                val done = scanned(rootOf(drive.primaryAddress), drive.name)
                    ?: if (replacing != null) "${drive.name} replaced ${replacing.name}." else "${drive.name} was added."
                listOfNotNull(done, signedOut, note).joinToString(" ")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: "SkyWing couldn't save ${drive.name}."
            } finally {
                signIn?.second?.fill('\u0000')
            }
        }

    /** Forgets the saved drive [name] and everything about it; refused while its video is [playing]. */
    suspend fun remove(name: String, playing: File?): String = withContext(Dispatchers.IO) {
        val drive = try {
            profiles.load().firstOrNull { it.name.equals(name, ignoreCase = true) }
        } catch (_: Exception) {
            return@withContext stopText(name)
        } ?: return@withContext "$name was removed."
        val root = rootOf(drive.primaryAddress)
        forget.blockedBy(playing, root, drive.name)?.let { return@withContext it }
        val gone = forgetDrive(root, drive.name, nextHost = null)
        gone.stop ?: listOfNotNull("${drive.name} was removed.", gone.note).joinToString(" ")
    }

    /**
     * Saves an Edit of [old] (design 5.5, R17). The main address stays; a rename keeps the drive's videos (its library
     * source is renamed in place); a new sign-in kind applies to every saved drive on the server; a new password is
     * remembered for every address of the server, and a kind without a password drops the one SkyWing saved.
     */
    suspend fun edit(old: WindowsShareProfile, request: AddDriveRequest): String = withContext(Dispatchers.IO) {
        val signIn = request.signIn
        try {
            val drive = request.drive.copy(name = request.drive.name.trim(), primaryAddress = old.primaryAddress)
            val host = ShareHosts.hostOf(old.primaryAddress) ?: return@withContext ADDRESS_HELP
            if (drive.name != old.name && !renameInLibrary(rootOf(old.primaryAddress), drive.name)) {
                return@withContext "SkyWing couldn't rename ${old.name} in your library. Try again."
            }
            val all = profiles.change { list ->
                list.map {
                    when {
                        it.name.equals(old.name, ignoreCase = true) -> drive
                        sameHost(it, host) -> it.copy(signIn = drive.signIn)
                        else -> it
                    }
                }
            }
            registerServer(host, all)
            val targets = serverTargets(host, all, othersOf)
            val note = when {
                signIn != null -> rememberSignIn(host, targets, signIn)
                drive.signIn != SignInKind.PASSWORD -> forgetPassword(targets)
                else -> null
            }
            listOfNotNull("${drive.name} was saved.", note).joinToString(" ")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "SkyWing couldn't save ${old.name}."
        } finally {
            signIn?.second?.fill('\u0000')
        }
    }

    /** Today's Add to library of the saved drive at [root] as [name]: null when done, else its problem. */
    suspend fun scanned(root: String, name: String): String? = try {
        scan(root, name)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: SCAN_FAILED
    }

    private class Gone(val stop: String?, val note: String? = null)

    /** Forgets the drive at [root]; [Gone.stop] is the page's text when it stopped with the drive still saved. */
    private suspend fun forgetDrive(root: String, name: String, nextHost: String?): Gone {
        try {
            signOut?.prepare(root, profiles.load())
            return when (val result = forget.forget(root, name, nextHost)) {
                is ForgetResult.Stopped -> Gone(result.message)
                is ForgetResult.Done -> Gone(null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Signing out comes after the saved drive went: then the drive is forgotten and only that part failed.
            val stillSaved = runCatching { profiles.load().any { DrivePaths.isUnder(it.primaryAddress, root) } }.getOrDefault(true)
            return if (stillSaved) Gone(stopText(name)) else Gone(null, e.message)
        }
    }

    /** The library source(s) of the drive at [root] take [name]; false when the library can't be read now. */
    private fun renameInLibrary(root: String, name: String): Boolean {
        val library = index ?: return true
        val ids = library.load().filter { it.sourceType == "SMB" && DrivePaths.isUnder(it.path, root) }.map { it.sourceId }.distinct()
        if (library.notice == WindowsMediaIndex.UNREADABLE) return false
        val newId = SOURCE_PREFIX + name.lowercase()
        // An id another source already has stays as it is: the drive's videos keep their place either way.
        ids.filterNot { it == newId }.forEach { library.renameSource(it, newId, name) }
        return true
    }

    private fun rememberSignIn(host: String, targets: List<String>, signIn: Pair<String, CharArray>): String? = try {
        when (val saved = remember(targets, signIn.first, signIn.second)) {
            Remembered.Saved -> null
            is Remembered.NotSaved -> saved.message(host)
        }
    } catch (e: Exception) {
        e.message ?: "Windows Credential Manager didn't save the password."
    }

    private fun forgetPassword(targets: List<String>): String? = try {
        signOut?.forgetPasswords(targets)
        null
    } catch (e: Exception) {
        e.message
    }

    /** The other addresses of the server [host] are those of every saved drive on it. */
    private fun registerServer(host: String, all: List<WindowsShareProfile>) {
        val onHost = all.filter { sameHost(it, host) }
        val first = onHost.firstOrNull() ?: return
        ShareHosts.register(first.primaryAddress, onHost.flatMap { ShareHosts.parse(it.alternateAddress) }.joinToString(", "))
    }

    private fun stopText(name: String) = "SkyWing couldn't finish forgetting $name. Try again."
}

/**
 * Every address Credential Manager may hold the server [host]'s sign-in under (design 5.3, ruling R18): the host, the
 * other addresses of every saved drive on it, and those [othersOf] knows.
 */
internal fun serverTargets(host: String, profiles: List<WindowsShareProfile>, othersOf: (String) -> List<String>): List<String> =
    (listOf(host) + profiles.filter { sameHost(it, host) }.flatMap { ShareHosts.parse(it.alternateAddress) } + othersOf(host))
        .map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

/**
 * Signs out of a drive SkyWing forgets (ruling R18). [prepare] runs before [DriveForget] clears the server's addresses
 * and saved drive; [signOut] is DriveForget's: it cancels SkyWing's own connections to the share on each address and,
 * unless the server's sign-in is kept for another drive, to its `IPC$` too, and deletes the passwords SkyWing saved
 * for every address. Connections and entries SkyWing didn't make stay. Blocks on Windows: call off the screen thread.
 */
internal class DriveSignOut(
    private val connector: SmbConnector,
    private val othersOf: (String) -> List<String> = ShareHosts::othersOf,
) {
    private val pending = ConcurrentHashMap<String, List<String>>()

    fun prepare(root: String, profiles: List<WindowsShareProfile>) {
        val host = ShareHosts.hostOf(root) ?: return
        pending[key(root)] = serverTargets(host, profiles, othersOf)
    }

    /** @throws SmbFailure when Credential Manager won't delete an entry SkyWing saved. */
    fun signOut(root: String, keepServerSignIn: Boolean) {
        val host = ShareHosts.hostOf(root) ?: return
        val share = root.trim().removePrefix("\\\\").split('\\').getOrNull(1)?.ifEmpty { null }
        val targets = pending.remove(key(root)) ?: listOf(host)
        targets.forEach { address ->
            if (share != null) connector.cancelOwn("\\\\$address\\$share")
            if (!keepServerSignIn) connector.cancelOwn("\\\\$address\\IPC$")
        }
        if (!keepServerSignIn) connector.forget(targets)
    }

    /** Deletes the passwords SkyWing saved for [targets]. @throws SmbFailure as [SmbConnector.forget]. */
    fun forgetPasswords(targets: List<String>) = connector.forget(targets)

    private fun key(root: String) = root.trim().trimEnd('\\').lowercase()
}

/**
 * Today's Add to library (design 5.2): scans the whole share [root] through the address that answers and keeps its
 * videos under the main address, as [name]. Null when done, else the problem to show.
 */
internal suspend fun scanDrive(index: WindowsMediaIndex, root: String, name: String, browser: WindowsShareBrowser = WindowsShareBrowser()): String? = try {
    val share = rootOf(root)
    val host = ShareHosts.hostOf(share) ?: throw IllegalArgumentException(ADDRESS_HELP)
    val answering = withContext(Dispatchers.IO) { ShareHosts.resolve(host) } ?: host
    val path = browser.shareRoot(ShareHosts.withHost(share, answering))
    val result = browser.scan(path, path)
    withContext(Dispatchers.IO) {
        index.replaceSource(sourceIdFor(index.load(), share, name), "SMB", name.trim(), result.files, ShareHosts::canonical)
    }
    null
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    e.message ?: SCAN_FAILED
}

/**
 * The library source id of the drive [name] at [root]: the one its videos already have, else `SMB:<name>`, made
 * different from every other source's so one drive never takes another's videos.
 */
internal fun sourceIdFor(entries: List<WindowsMediaEntry>, root: String, name: String): String {
    entries.firstOrNull { it.sourceType == "SMB" && DrivePaths.isUnder(it.path, root) }?.let { return it.sourceId }
    val base = SOURCE_PREFIX + name.trim().lowercase()
    val taken = entries.mapTo(HashSet()) { it.sourceId.lowercase() }
    var id = base
    var number = 2
    while (id.lowercase() in taken) id = "$base (${number++})"
    return id
}

/** A drive is always a whole share: `\\host\share` of [address], or [address] when it has no share. */
internal fun rootOf(address: String): String = LibrarySync.shareRootOf(address.trim().trimEnd('\\')) ?: address.trim()

private fun sameHost(profile: WindowsShareProfile, host: String) = ShareHosts.hostOf(profile.primaryAddress).equals(host, ignoreCase = true)

private const val SOURCE_PREFIX = "SMB:"
private const val SCAN_FAILED = "Could not scan this share"
