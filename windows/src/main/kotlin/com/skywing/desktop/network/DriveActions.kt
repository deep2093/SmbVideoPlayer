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
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** What the page says when a change to the drives is asked for while another one runs. */
internal const val DRIVES_BUSY = "Another change to your drives is still running. Try again when it's done."

/**
 * What the Network shares page does to saved drives (design 5.2–5.5; rulings R17–R19): add one (Keep or Replace),
 * remove one, save an Edit, and update an opened drive in the library. Each call runs off the screen thread and
 * answers with the page's message; nothing it calls ends in a crash. A password handed in is cleared once used,
 * whatever happens.
 *
 * One change runs at a time, for as long as the app runs (Main makes this once): a change asked for meanwhile is
 * refused with [DRIVES_BUSY], whichever page asks. [running] says what runs; [changes] goes up when one ends.
 *
 * [scan] is today's Add to library of the whole share, never under one of the library source ids it is given (null
 * when done, else its problem); [signOut] collects a server's addresses before [forget] clears them; [index] is the
 * library, for a rename and for the ids a replaced drive had.
 */
internal class DriveActions(
    val profiles: WindowsShareProfileStore,
    private val forget: DriveForget,
    private val remember: (targets: List<String>, user: String, password: CharArray) -> Remembered,
    private val scan: suspend (root: String, name: String, retired: Set<String>) -> String?,
    private val signOut: DriveSignOut? = null,
    private val index: WindowsMediaIndex? = null,
    private val othersOf: (String) -> List<String> = ShareHosts::othersOf,
) {
    private val busy = AtomicBoolean(false)
    private val runningNow = MutableStateFlow<String?>(null)
    private val changesNow = MutableStateFlow(0)

    /** What runs now ("Adding USB…"), or null. */
    val running: StateFlow<String?> = runningNow.asStateFlow()

    /** Goes up each time an add, replace, remove, edit or library update ends, so a page reads the drives again. */
    val changes: StateFlow<Int> = changesNow.asStateFlow()

    private val statusesNow = MutableStateFlow<Map<String, DriveStatus>>(emptyMap())

    /**
     * Each saved drive's row status, by its name in lower case: written by Check connection and by the reconnect at
     * start (Main), so it lasts as long as the app and the page only reads it.
     */
    val statuses: StateFlow<Map<String, DriveStatus>> = statusesNow.asStateFlow()

    /** Shows [status] on the row of the saved drive [name]. */
    fun showStatus(name: String, status: DriveStatus) = statusesNow.update { it + (name.lowercase() to status) }

    /** Drops the status of every drive not among [names] (one removed or renamed since). */
    fun keepStatuses(names: Collection<String>) {
        val kept = names.mapTo(HashSet()) { it.lowercase() }
        statusesNow.update { now -> now.filterKeys { it in kept } }
    }

    /**
     * Adds [drive]: Keep saves it, remembers [signIn] and scans it in; Replace first forgets [replacing] (refused while
     * its video is [playing]; a forget that stops adds nothing). A drive that can't be scanned stays saved.
     */
    suspend fun add(drive: WindowsShareProfile, signIn: Pair<String, CharArray>?, replacing: ReplaceChoice?, playing: File?): String =
        try {
            alone("Adding ${drive.name}…", DRIVES_BUSY) { withContext(Dispatchers.IO) { addNow(drive, signIn, replacing, playing) } }
        } finally {
            signIn?.second?.fill('\u0000')
        }

    private suspend fun addNow(drive: WindowsShareProfile, signIn: Pair<String, CharArray>?, replacing: ReplaceChoice?, playing: File?): String {
        try {
            val saved = profiles.load()
            // Saving under a taken name would silently replace that drive; only the drive Replace removes gives up its name.
            takenName(drive.name, saved, replacing)?.let { return ShareProblem.NameTaken(it).text }
            var signedOut: String? = null
            var retired = emptySet<String>()
            if (replacing != null) {
                val old = saved.firstOrNull { it.name.equals(replacing.name, ignoreCase = true) }
                    ?: WindowsShareProfile(replacing.name, replacing.address, "")
                forget.blockedBy(playing, rootOf(old.primaryAddress), old.name)?.let { return it }
                // The new drive never takes a library source the old one had, even under its name: a sync that scanned
                // the old drive (replaceSource onlyIfPresent) then can't put the old videos back (final review F4).
                retired = sourceIdsUnder(rootOf(old.primaryAddress))
                // The new drive's addresses stay signed in, whichever server the old one was on.
                val gone = forgetDrive(old, saved, keepFor = addressesOf(drive))
                if (gone.stop != null) return gone.stop
                signedOut = gone.note
                // Nothing of the old drive is shown on the new drive's row, under a reused name either.
                statusesNow.update { now -> now - setOf(old.name.lowercase(), drive.name.lowercase()) }
            }
            val host = ShareHosts.hostOf(drive.primaryAddress) ?: return ADDRESS_HELP
            val all = profiles.save(drive)
            registerServer(host, all)
            val note = signIn?.let { rememberSignIn(host, serverTargets(drive, all, othersOf), it) }
            val done = scanned(rootOf(drive.primaryAddress), drive.name, retired)
                ?: if (replacing != null) "${drive.name} replaced ${replacing.name}." else "${drive.name} was added."
            return listOfNotNull(done, signedOut, note).joinToString(" ")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return e.message ?: "SkyWing couldn't save ${drive.name}."
        }
    }

    /** Forgets the saved drive [name] and everything about it; refused while its video is [playing]. */
    suspend fun remove(name: String, playing: File?): String = alone("Removing $name…", DRIVES_BUSY) {
        withContext(Dispatchers.IO) {
            val all = try {
                profiles.load()
            } catch (_: Exception) {
                return@withContext stopText(name)
            }
            val drive = all.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return@withContext "$name was removed."
            forget.blockedBy(playing, rootOf(drive.primaryAddress), drive.name)?.let { return@withContext it }
            val gone = forgetDrive(drive, all, keepFor = emptyList())
            gone.stop ?: listOfNotNull("${drive.name} was removed.", gone.note).joinToString(" ")
        }
    }

    /**
     * Saves an Edit of [old] (design 5.5, R17). The main address stays; a rename keeps the drive's videos (its library
     * source is renamed in place). One sign-in per server: only a new kind or a newly typed password changes it, and
     * then for every saved drive on the server (its main host or an other address); a new password is remembered for
     * every address of the server, and a kind without a password drops the ones SkyWing saved that no drive needs.
     * Remember password off drops the password SkyWing saved for the server (only entries it marked).
     */
    suspend fun edit(old: WindowsShareProfile, request: AddDriveRequest): String =
        try {
            alone("Saving ${request.drive.name.trim()}…", DRIVES_BUSY) { withContext(Dispatchers.IO) { editNow(old, request) } }
        } finally {
            request.signIn?.second?.fill('\u0000')
        }

    private fun editNow(old: WindowsShareProfile, request: AddDriveRequest): String {
        try {
            val signIn = request.signIn
            val drive = request.drive.copy(name = request.drive.name.trim(), primaryAddress = old.primaryAddress)
            val host = ShareHosts.hostOf(old.primaryAddress) ?: return ADDRESS_HELP
            // A drive that shares its data with another (no share of its own, or another drive on its share) has no source to rename.
            val ownsData = !forgetsOnlyTheEntry(old, profiles.load())
            if (drive.name != old.name && ownsData && !renameInLibrary(rootOf(old.primaryAddress), drive.name)) {
                return "SkyWing couldn't rename ${old.name} in your library. Try again."
            }
            val signInChanges = drive.signIn != old.signIn || signIn != null
            val server = addressesOf(drive)
            val all = profiles.change { list ->
                list.map {
                    when {
                        it.name.equals(old.name, ignoreCase = true) -> drive
                        signInChanges && onServer(it, server) -> it.copy(signIn = drive.signIn)
                        else -> it
                    }
                }
            }
            registerServer(host, all)
            val targets = serverTargets(drive, all, othersOf)
            val note = when {
                signIn != null -> rememberSignIn(host, targets, signIn)
                // Remember password off: the password SkyWing saved for the server goes, for every drive on it (F2).
                drive.signIn == SignInKind.PASSWORD && !request.remember -> forgetPassword(targets)
                signInChanges && drive.signIn != SignInKind.PASSWORD ->
                    forgetPassword(targets.filterNot { at -> all.any { it.signIn == SignInKind.PASSWORD && onServer(it, listOf(at)) } })
                else -> null
            }
            return listOfNotNull("${drive.name} was saved.", note).joinToString(" ")
        } catch (e: Exception) {
            return e.message ?: "SkyWing couldn't save ${old.name}."
        }
    }

    /** Add/Update library of an opened drive: today's scan of the whole share [root] as [name]. Null when done. */
    suspend fun update(root: String, name: String): String? = alone("Adding this share to your library…", DRIVES_BUSY) { scanned(root, name, emptySet()) }

    /** Runs [block] when no other change runs, saying [doing] meanwhile; else answers [refused] at once. */
    private suspend fun <T> alone(doing: String, refused: T, block: suspend () -> T): T {
        if (!busy.compareAndSet(false, true)) return refused
        runningNow.value = doing
        try {
            return block()
        } finally {
            runningNow.value = null
            busy.set(false)
            changesNow.update { it + 1 }
        }
    }

    private suspend fun scanned(root: String, name: String, retired: Set<String>): String? = try {
        scan(root, name, retired)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: SCAN_FAILED
    }

    private class Gone(val stop: String?, val note: String? = null)

    /**
     * Forgets [drive], one of [all]; [Gone.stop] is the page's text when it stopped with the drive still saved. A
     * drive that shares its data with another ([forgetsOnlyTheEntry]) loses only its saved entry; [keepFor] are
     * addresses that stay signed in (the drive Replace adds).
     */
    private suspend fun forgetDrive(drive: WindowsShareProfile, all: List<WindowsShareProfile>, keepFor: List<String>): Gone {
        try {
            signOut?.prepare(drive, all, keepFor)
            if (forgetsOnlyTheEntry(drive, all)) return Gone(null, forgetEntry(drive))
            return when (val result = forget.forget(rootOf(drive.primaryAddress), drive.name, keepFor.firstOrNull())) {
                is ForgetResult.Stopped -> Gone(result.message)
                is ForgetResult.Done -> Gone(null, result.note)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Signing out fails into a note before the saved drive goes; whatever else failed, a drive still listed is a stop.
            val stillSaved = runCatching { profiles.load().any { it.name.equals(drive.name, ignoreCase = true) } }.getOrDefault(true)
            return if (stillSaved) Gone(stopText(drive.name)) else Gone(null, e.message)
        }
    }

    /**
     * Only the saved entry of [drive] goes, after its sign-in where no other drive uses it; its share's data stays.
     * Returns why signing out failed, or null: as in [DriveForget], the saved entry goes last, and anyway.
     */
    private fun forgetEntry(drive: WindowsShareProfile): String? {
        val note = try {
            signOut?.signOut(rootOf(drive.primaryAddress), keepServerSignIn = false)
            null
        } catch (e: Exception) {
            e.message ?: "SkyWing couldn't sign out of ${drive.name}."
        }
        val remaining = profiles.delete(drive.name)
        val host = ShareHosts.hostOf(drive.primaryAddress)
        if (host != null && remaining.none { sameHost(it, host) }) {
            ShareHosts.register(drive.primaryAddress, "")
            ShareHosts.remember(host, host)
        } else if (host != null) {
            registerServer(host, remaining)
        }
        return note
    }

    /** The library source ids of the videos under [root] (none without a library). */
    private fun sourceIdsUnder(root: String): Set<String> =
        index?.load()?.filter { it.sourceType == "SMB" && DrivePaths.isUnder(it.path, root) }?.mapTo(HashSet()) { it.sourceId }.orEmpty()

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
        if (targets.isNotEmpty()) signOut?.forgetPasswords(targets)
        null
    } catch (e: Exception) {
        e.message
    }

    private fun stopText(name: String) = "SkyWing couldn't finish forgetting $name. Try again."
}

/** Learns the other addresses of every saved drive's server, once per server (at start). */
internal fun registerServers(profiles: List<WindowsShareProfile>) {
    profiles.map(::mainHostOf).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.forEach { registerServer(it, profiles) }
}

/**
 * The other addresses kept for the main host [host] are those of every one of [profiles] with that main host
 * together (final review F1): ShareHosts keeps one list per server, so registering drive by drive let the last one
 * win. With no drive left on [host], its other addresses are cleared.
 */
internal fun registerServer(host: String, profiles: List<WindowsShareProfile>) {
    val onHost = profiles.filter { mainHostOf(it).equals(host, ignoreCase = true) }
    // The first drive's spelling of the host is the one paths are turned back to, as before.
    ShareHosts.register(onHost.firstOrNull()?.primaryAddress ?: host, onHost.flatMap { ShareHosts.parse(it.alternateAddress) }.joinToString(", "))
}

/** The host ShareHosts keeps [profile]'s other addresses under: the host of `\\host\share`, else the address itself. */
private fun mainHostOf(profile: WindowsShareProfile): String = ShareHosts.hostOf(profile.primaryAddress) ?: profile.primaryAddress.trim()

/** The addresses of [profile]'s server as the drive knows them: its main host and its other addresses. */
internal fun addressesOf(profile: WindowsShareProfile): List<String> =
    (listOfNotNull(ShareHosts.hostOf(profile.primaryAddress)) + ShareHosts.parse(profile.alternateAddress)).distinctBy { it.lowercase() }

/** True when [profile] is on the server reached at one of [addresses]: its main host or an other address (as [SavedDrives.sameServer]). */
internal fun onServer(profile: WindowsShareProfile, addresses: Collection<String>): Boolean =
    addressesOf(profile).any { mine -> addresses.any { it.equals(mine, ignoreCase = true) } }

/**
 * Every address Credential Manager may hold [drive]'s server sign-in under (design 5.3, rulings R18 and fix round 1):
 * the drive's own addresses, those of every saved drive on the same server, and those [othersOf] knows.
 */
internal fun serverTargets(drive: WindowsShareProfile, profiles: List<WindowsShareProfile>, othersOf: (String) -> List<String>): List<String> {
    val addresses = addressesOf(drive)
    return (addresses + profiles.filter { onServer(it, addresses) }.flatMap(::addressesOf) + addresses.flatMap(othersOf))
        .map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
}

/**
 * True when forgetting [drive] must take only its saved entry, never its share's data: its address names no share
 * (`\\nas`), or another of [profiles] is on the same share (`\\h\Movies` next to `\\h\Movies\Sub`).
 */
internal fun forgetsOnlyTheEntry(drive: WindowsShareProfile, profiles: List<WindowsShareProfile>): Boolean {
    val share = shareOf(rootOf(drive.primaryAddress)) ?: return true
    val server = addressesOf(drive)
    return profiles.any { other ->
        !other.name.equals(drive.name, ignoreCase = true) && shareOf(rootOf(other.primaryAddress)).equals(share, ignoreCase = true) && onServer(other, server)
    }
}

/** How many library videos Remove or Replace of [drive] forgets: 0 when it forgets only its entry. */
internal fun videosToForget(drive: WindowsShareProfile, profiles: List<WindowsShareProfile>, entries: List<WindowsMediaEntry>): Int {
    if (forgetsOnlyTheEntry(drive, profiles)) return 0
    val root = rootOf(drive.primaryAddress)
    return entries.count { it.sourceType == "SMB" && DrivePaths.isUnder(it.path, root) }
}

/** New or replace's choices: every saved drive, with the videos Replace would forget. */
internal fun driveChoices(profiles: List<WindowsShareProfile>, entries: List<WindowsMediaEntry>): List<ReplaceChoice> =
    profiles.map { ReplaceChoice(it.name, it.primaryAddress, videosToForget(it, profiles, entries)) }

/**
 * Signs out of a drive SkyWing forgets (rulings R18 and fix round 1). [prepare] runs before [DriveForget] clears the
 * server's addresses and saved drive; [signOut] is DriveForget's. It cancels SkyWing's own connections to the share on
 * each address of the server (unless another saved drive is on that share) and, unless the server's sign-in is kept,
 * to its `IPC$`, and deletes the passwords SkyWing saved for those addresses. An address that a remaining saved drive
 * uses (its main host or an other address), or that the drive Replace adds uses, is never signed out. Connections and
 * entries SkyWing didn't make stay. Blocks on Windows: call off the screen thread.
 */
internal class DriveSignOut(
    private val connector: SmbConnector,
    private val othersOf: (String) -> List<String> = ShareHosts::othersOf,
) {
    private class Plan(val targets: List<String>, val inUse: List<String>, val remaining: List<WindowsShareProfile>)

    private val pending = ConcurrentHashMap<String, Plan>()

    /** Before [drive], one of [profiles], is forgotten; [keepFor] are addresses that stay signed in. */
    fun prepare(drive: WindowsShareProfile, profiles: List<WindowsShareProfile>, keepFor: List<String> = emptyList()) {
        val remaining = profiles.filterNot { it.name.equals(drive.name, ignoreCase = true) }
        pending[key(rootOf(drive.primaryAddress))] = Plan(serverTargets(drive, profiles, othersOf), remaining.flatMap(::addressesOf) + keepFor, remaining)
    }

    /** @throws SmbFailure when Credential Manager won't delete an entry SkyWing saved. */
    fun signOut(root: String, keepServerSignIn: Boolean) {
        val host = ShareHosts.hostOf(root) ?: return
        val share = shareOf(root)
        val plan = pending.remove(key(root)) ?: Plan(listOf(host), emptyList(), emptyList())
        fun inUse(address: String) = plan.inUse.any { it.equals(address, ignoreCase = true) }
        plan.targets.forEach { address ->
            val shareStays = plan.remaining.any { onServer(it, listOf(address)) && shareOf(rootOf(it.primaryAddress)).equals(share, ignoreCase = true) }
            if (share != null && !shareStays) connector.cancelOwn("\\\\$address\\$share")
            if (!keepServerSignIn && !inUse(address)) connector.cancelOwn("\\\\$address\\IPC$")
        }
        if (!keepServerSignIn) plan.targets.filterNot(::inUse).takeIf { it.isNotEmpty() }?.let(connector::forget)
    }

    /** Deletes the passwords SkyWing saved for [targets]. @throws SmbFailure as [SmbConnector.forget]. */
    fun forgetPasswords(targets: List<String>) = connector.forget(targets)

    private fun key(root: String) = root.trim().trimEnd('\\').lowercase()
}

/**
 * Today's Add to library (design 5.2): scans the whole share [root] through the address that answers and keeps its
 * videos under the main address, as [name]. Null when done, else the problem to show.
 */
internal suspend fun scanDrive(
    index: WindowsMediaIndex,
    root: String,
    name: String,
    retired: Set<String> = emptySet(),
    browser: WindowsShareBrowser = WindowsShareBrowser(),
): String? = try {
    val share = rootOf(root)
    val host = ShareHosts.hostOf(share) ?: throw IllegalArgumentException(ADDRESS_HELP)
    val answering = withContext(Dispatchers.IO) { ShareHosts.resolve(host) } ?: host
    val path = browser.shareRoot(ShareHosts.withHost(share, answering))
    val result = browser.scan(path, path)
    withContext(Dispatchers.IO) {
        index.replaceSource(sourceIdFor(index.load(), share, name, retired), "SMB", name.trim(), result.files, ShareHosts::canonical)
    }
    null
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    e.message ?: SCAN_FAILED
}

/**
 * The library source id of the drive [name] at [root]: the one its videos already have, else `SMB:<name>`, made
 * different from every other source's so one drive never takes another's videos, and from every [retired] one (the
 * sources of the drive it replaces).
 */
internal fun sourceIdFor(entries: List<WindowsMediaEntry>, root: String, name: String, retired: Set<String> = emptySet()): String {
    entries.firstOrNull { it.sourceType == "SMB" && DrivePaths.isUnder(it.path, root) }?.let { return it.sourceId }
    val base = SOURCE_PREFIX + name.trim().lowercase()
    val taken = entries.mapTo(HashSet()) { it.sourceId.lowercase() } + retired.map { it.lowercase() }
    var id = base
    var number = 2
    while (id.lowercase() in taken) id = "$base (${number++})"
    return id
}

/** A drive is always a whole share: `\\host\share` of [address], or [address] when it has no share. */
internal fun rootOf(address: String): String = LibrarySync.shareRootOf(address.trim().trimEnd('\\')) ?: address.trim()

/** The share name of `\\host\share[\…]`, or null when there is none. */
private fun shareOf(root: String): String? = root.trim().removePrefix("\\\\").split('\\').getOrNull(1)?.ifEmpty { null }

private fun sameHost(profile: WindowsShareProfile, host: String) = ShareHosts.hostOf(profile.primaryAddress).equals(host, ignoreCase = true)

private const val SOURCE_PREFIX = "SMB:"
private const val SCAN_FAILED = "Could not scan this share"
