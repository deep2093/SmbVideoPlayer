package com.skywing.desktop.network

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.skywing.desktop.ShareHosts
import com.skywing.desktop.SignInKind
import com.skywing.desktop.WindowsShareProfile
import java.util.Locale
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** The steps of the Add network drive dialog, in order (design 5.2). [title] is what the step bar shows and screen readers hear. */
internal enum class AddStep(val title: String) {
    WHERE("Where"),
    SIGN_IN("Sign in"),
    CHOOSE_SHARE("Choose share"),
    NEW_OR_REPLACE("New or replace"),
}

/**
 * What the dialog hands over on Add drive, or Save in Edit (ruling R14): the drive; the user name and a fresh copy of
 * the password, only when Remember password is on for a username-and-password sign-in (else null); the drive it
 * replaces (null is Add as another drive); and whether Remember password is on, which [signIn] alone can't tell when no
 * new password was typed (final review F2). Whoever takes it clears the password once it is used.
 */
internal class AddDriveRequest(
    val drive: WindowsShareProfile,
    val signIn: Pair<String, CharArray>?,
    val replacing: ReplaceChoice?,
    val remember: Boolean = true,
)

/** The dialog's steps, and the old drive the new one replaces (design 5.2 step 4, design 7). */
internal class AddDriveFlow(val choices: List<ReplaceChoice>) {
    /** New or replace only when there is a drive to replace: the first drive skips it. */
    val steps: List<AddStep> =
        listOf(AddStep.WHERE, AddStep.SIGN_IN, AddStep.CHOOSE_SHARE) + if (choices.isEmpty()) emptyList() else listOf(AddStep.NEW_OR_REPLACE)

    /** The drive to replace; null is "Add as another drive", the default: the dialog never picks one for the user. */
    var replacing: ReplaceChoice? by mutableStateOf(null)

    fun after(step: AddStep): AddStep? = steps.indexOf(step).takeIf { it >= 0 }?.let { steps.getOrNull(it + 1) }

    fun before(step: AddStep): AddStep? = steps.indexOf(step).takeIf { it > 0 }?.let { steps[it - 1] }
}

internal const val ADD_AS_ANOTHER = "Add as another drive"

/** A New or replace choice's name ("Replace USB"). */
internal fun replaceLabel(choice: ReplaceChoice): String = "Replace " + choice.name

/** The line under a choice: its address and its videos in the library ("\\192.0.2.250\USB · 1,240 videos"). */
internal fun choiceDetail(choice: ReplaceChoice): String = choice.address + " · " + videoCount(choice.videos)

/** The Replace confirm's title and text (design 5.2), exact. */
internal fun replaceConfirm(c: ReplaceChoice): Pair<String, String> = "Replace ${c.name}?" to forgetText(c.name, c.videos)

/** The Remove confirm's title and text (design 5.4): Replace's text. */
internal fun removeConfirm(name: String, videos: Int): Pair<String, String> = "Remove $name?" to forgetText(name, videos)

private fun forgetText(name: String, videos: Int): String =
    "SkyWing forgets $name and everything about it: its ${videoCount(videos)} in the library, where you stopped, " +
        "watched marks, pictures and folder names. The files on the drive itself aren't touched. This can't be undone."

/** "1,240 videos", "1 video", "0 videos". */
private fun videoCount(n: Int): String = String.format(Locale.US, "%,d %s", n, if (n == 1) "video" else "videos")

/** Why the chosen share can't be added as it is (design 5.2; ruling R16). */
internal sealed interface ShareProblem {
    val text: String

    /** The share is already the saved drive [name]: Open or Edit it instead. */
    data class AlreadyADrive(val name: String) : ShareProblem {
        override val text: String get() = "This is already $name in your library."
    }

    /** A saved drive is already called [name]. */
    data class NameTaken(val name: String) : ShareProblem {
        override val text: String get() = "There's already a drive called $name. Choose another name."
    }
}

/**
 * What stops `root` (`\\host\share`) named [name] from being added: already a drive, or a taken name. In Edit the
 * edited drive is neither (its share is fixed and it may keep its own name). The name of the drive [replacing] removes
 * is free (final review F4: Replace keeps the old drive's name); [checkName] false leaves the name for a later step.
 */
internal fun shareProblem(
    root: String,
    name: String,
    profiles: List<WindowsShareProfile>,
    othersOf: (String) -> List<String>,
    editing: WindowsShareProfile?,
    replacing: ReplaceChoice? = null,
    checkName: Boolean = true,
): ShareProblem? {
    val others = if (editing == null) profiles else profiles.filterNot { it.name.equals(editing.name, ignoreCase = true) }
    if (editing == null) SavedDrives.alreadyADrive(root, others, othersOf)?.let { return ShareProblem.AlreadyADrive(it) }
    if (!checkName) return null
    return takenName(name, others, replacing)?.let(ShareProblem::NameTaken)
}

/** The saved drive's name [name] takes (spaces and case don't matter), or null; the drive [replacing] removes doesn't count. */
internal fun takenName(name: String, profiles: List<WindowsShareProfile>, replacing: ReplaceChoice?): String? =
    profiles.firstOrNull { SavedDrives.nameTaken(name, listOf(it)) && !(replacing != null && it.name.equals(replacing.name, ignoreCase = true)) }
        ?.name?.trim()

/** What the Sign in step says when [drive], on the same server, already signs in there (design 5.3: one sign-in per server). */
internal fun sameServerNote(drive: WindowsShareProfile, user: String?): String? = when (drive.signIn) {
    SignInKind.GUEST -> "Signs in as guest, like ${drive.name}"
    SignInKind.PASSWORD -> user?.let { "Signs in as $it, like ${drive.name}" }
    SignInKind.WINDOWS -> "$WINDOWS_SIGN_IN, like ${drive.name}"
}

/** The user name Windows gets: `DOMAIN\user` when a domain or workgroup is given. */
internal fun fullUser(user: String, domain: String): String = if (domain.isBlank()) user.trim() else domain.trim() + "\\" + user.trim()

internal const val WINDOWS_SIGN_IN = "Uses this PC's Windows sign-in"
internal const val ADDRESS_HELP = "Type the drive's address: its number, its computer name, or \\\\computer\\share."
private const val GUEST_USER = "guest"
private const val SIGNING_IN = "Signing in…"
private const val CHECKING = "Checking the connection…"
private const val FINDING = "Looking for drives on this network…"
private const val NO_NETWORK = "This PC isn't on a network."
private const val NO_DRIVES = "No drives answered on this network."
private const val NO_SHARES = "The drive answered but shares nothing SkyWing can open."
private const val SHARES_UNREAD = "SkyWing couldn't read the drive's shares."
private const val FAILED = "SkyWing couldn't reach the drive."

/**
 * Everything the Add network drive dialog shows and decides (design 5.2, 5.3, 5.5; rulings R14, R15). Call it on the
 * screen thread; every Windows and network call runs on [io] and its answer comes back on [scope]. Signing in,
 * Check connection and Find drives run only when pressed. Nothing is written to Credential Manager here: Add drive
 * hands an [AddDriveRequest] to [onAdd], which saves the drive (and closes the dialog); Cancel leaves nothing behind.
 *
 * Building it launches nothing: [start] begins the first step's work once the dialog shows, and [close] stops all of
 * it when the dialog goes; after [close] every call is ignored and [onAdd] is never called.
 *
 * [startAt] is [AddStep.WHERE] for a new drive, [AddStep.CHOOSE_SHARE] for a drive Windows has mapped ("Add Y:", with
 * [signIn] Windows sign-in and [address] its `\\server\share`), and [AddStep.SIGN_IN] for Edit and for signing in again.
 * In Edit ([editing]) the main address and the share are fixed, the name and Other addresses can change, there is no
 * New or replace, and the last button is Save. [onOpen] and [onEdit] take the name of the drive a share already is.
 * [othersOf] (a saved host's other addresses) is called on the screen thread, so it must not block.
 */
internal class AddDriveDialogState(
    private val scope: CoroutineScope,
    private val connector: SmbConnector,
    private val profiles: List<WindowsShareProfile>,
    choices: List<ReplaceChoice>,
    private val onAdd: (AddDriveRequest) -> Unit,
    private val onOpen: (String) -> Unit,
    private val onEdit: (String) -> Unit,
    startAt: AddStep = AddStep.WHERE,
    val editing: WindowsShareProfile? = null,
    address: String = editing?.primaryAddress.orEmpty(),
    signIn: SignInKind = editing?.signIn ?: SignInKind.PASSWORD,
    private val othersOf: (String) -> List<String> = { emptyList() },
    private val io: CoroutineContext = Dispatchers.IO,
    private val network: (String?) -> NetworkInfo = ::currentNetwork,
    private val port: (String) -> Long? = ::probeSmbPort,
    private val find: suspend (List<String>) -> List<String> = { candidates ->
        DriveFinder.find(candidates) { ip -> runInterruptible(Dispatchers.IO) { DriveFinder.answers(ip) } }
    },
) {
    val flow = AddDriveFlow(if (editing == null) choices else emptyList())
    val title: String = if (editing == null) "Add network drive" else "Edit network drive"

    var step by mutableStateOf(startAt)

    // Where
    var address by mutableStateOf(address)
    var others by mutableStateOf(editing?.alternateAddress.orEmpty())
    var othersOpen by mutableStateOf(editing != null)
    var found by mutableStateOf(emptyList<String>())
        private set
    var foundNote by mutableStateOf<String?>(null)
        private set

    // Sign in
    var kind by mutableStateOf(signIn)
        private set
    var user by mutableStateOf("")
    var password by mutableStateOf("")
    var showPassword by mutableStateOf(false)
    private var rememberNow by mutableStateOf(true)
    private var rememberChosen = false

    /**
     * Remember password: on for a new drive (design 5.3); in Edit and sign in again it starts as the server's
     * password is saved by SkyWing (final review F2), until the user sets it.
     */
    var remember: Boolean
        get() = rememberNow
        set(value) {
            rememberNow = value
            rememberChosen = true
        }
    var domain by mutableStateOf("")
    var domainOpen by mutableStateOf(false)
    var signInNote by mutableStateOf<String?>(null)
        private set
    var report by mutableStateOf<CheckReport?>(null)

    /** The user Credential Manager remembers for the server, when it remembers one. */
    private var savedUser by mutableStateOf<String?>(null)
    private var kindChosen = false

    // Choose share
    var shares by mutableStateOf(emptyList<String>())
        private set
    var share by mutableStateOf<String?>(null)
        private set
    var name by mutableStateOf(editing?.name.orEmpty())
        private set
    private var nameEdited = editing != null

    // Every step
    var message by mutableStateOf<String?>(null)
        private set

    /** What runs now ("Signing in…"); null when nothing does. */
    var progress by mutableStateOf<String?>(null)
        private set

    /** The drive Add drive is about to replace, while its confirm shows. */
    var confirming by mutableStateOf<ReplaceChoice?>(null)
        private set

    private var work: Job? = null
    private var lookup: Job? = null
    private var runs = 0
    private var started = false
    private var closed = false

    /** Set once the request is handed over, so a second click doesn't add the drive twice. */
    private var handedOver = false

    init {
        val typed = target?.share
        if (typed != null && (startAt == AddStep.CHOOSE_SHARE || editing != null)) showShares(listOf(typed), typed)
    }

    /** The drive's address: the edited drive's own, else what was typed; null while it isn't an address. */
    val target: DriveAddress? get() = DriveAddresses.parse(editing?.primaryAddress ?: address)

    /** The help under Drive address, shown as a problem once something typed isn't an address. */
    val addressProblem: String? get() = if (editing == null && address.isNotBlank() && DriveAddresses.parse(address) == null) ADDRESS_HELP else null

    val busy: Boolean get() = progress != null

    /** The other addresses typed under Advanced, without the main one. */
    val alsoTries: List<String> get() = target?.let { otherHosts(it.host) }.orEmpty()

    /** A username-and-password sign-in with no new password, for the user Windows already remembers for the server. */
    private val reusesSavedSignIn: Boolean
        get() = kind == SignInKind.PASSWORD && password.isEmpty() && savedUser?.equals(fullUser(user, domain), ignoreCase = true) == true

    private val signInReady: Boolean
        get() = kind != SignInKind.PASSWORD || (user.isNotBlank() && (password.isNotEmpty() || reusesSavedSignIn))

    /**
     * Why the chosen share and name can't be added; null when they can. When New or replace follows Choose share, a
     * taken name is asked about there: Replace of the drive that has the name may keep it (final review F4).
     */
    val problem: ShareProblem?
        get() {
            val host = target?.host ?: return null
            val chosen = share ?: return null
            val nameLater = step != AddStep.NEW_OR_REPLACE && AddStep.NEW_OR_REPLACE in flow.steps
            return shareProblem("\\\\$host\\$chosen", name, profiles, othersOf, editing, flow.replacing, checkName = !nameLater)
        }

    /** Whether the step's main button works now. */
    val canGoOn: Boolean
        get() = !busy && !handedOver && target != null && when (step) {
            AddStep.WHERE -> true
            AddStep.SIGN_IN -> signInReady
            AddStep.CHOOSE_SHARE -> share != null && name.isNotBlank() && problem == null
            AddStep.NEW_OR_REPLACE -> problem == null
        }

    val canCheck: Boolean get() = !busy && target != null && signInReady

    /** False on the first step, where the dialog offers Cancel instead of Back. */
    val canGoBack: Boolean get() = flow.before(step) != null

    val primaryLabel: String
        get() = when {
            step == AddStep.WHERE -> "Continue"
            step == AddStep.SIGN_IN -> "Sign in and continue"
            flow.after(step) != null -> "Continue"
            editing != null -> "Save"
            else -> "Add drive"
        }

    /** Once the dialog shows: starts what its first step needs (Sign in reads what Credential Manager remembers). */
    fun start() {
        if (closed || started) return
        started = true
        if (step == AddStep.SIGN_IN) enterSignIn()
    }

    /**
     * The dialog went: what runs is cancelled and its answer dropped (a sign-in that Windows is still doing lists no
     * shares afterwards), and every later call does nothing.
     */
    fun close() {
        closed = true
        stopWork()
    }

    /** The step's main button: Continue, Sign in and continue, Add drive or Save. */
    fun primary() {
        if (closed || !canGoOn) return
        when (step) {
            AddStep.WHERE -> go(AddStep.SIGN_IN)
            AddStep.SIGN_IN -> signIn()
            AddStep.CHOOSE_SHARE -> flow.after(step)?.let(::go) ?: add()
            AddStep.NEW_OR_REPLACE -> add()
        }
    }

    /** Back a step; what was running for this step is dropped. */
    fun back() {
        if (closed) return
        flow.before(step)?.let(::go)
    }

    private fun go(next: AddStep) {
        stopWork()
        show(next)
        if (next == AddStep.SIGN_IN) enterSignIn()
    }

    private fun show(next: AddStep) {
        message = null
        report = null
        step = next
    }

    fun pickFound(found: String) {
        if (closed) return
        address = found
        message = null
    }

    fun chooseKind(choice: SignInKind) {
        if (closed) return
        kind = choice
        kindChosen = true
        message = null
    }

    fun pickShare(chosen: String) {
        if (closed || editing != null) return
        share = chosen
        if (!nameEdited) name = chosen
    }

    fun editName(text: String) {
        if (closed) return
        name = text
        nameEdited = true
    }

    fun choose(choice: ReplaceChoice?) {
        if (closed) return
        flow.replacing = choice
    }

    fun openDrive() {
        if (closed) return
        (problem as? ShareProblem.AlreadyADrive)?.let { onOpen(it.name) }
    }

    fun editDrive() {
        if (closed) return
        (problem as? ShareProblem.AlreadyADrive)?.let { onEdit(it.name) }
    }

    /** Replace in the confirm: hands the request over. */
    fun confirmReplace() {
        if (closed || confirming == null || handedOver) return
        confirming = null
        handOver()
    }

    /** Cancel in the confirm: back to New or replace, nothing handed over. */
    fun cancelReplace() {
        if (closed) return
        confirming = null
    }

    /** What Add drive (or Save) hands over now; null until there is an address and a share. */
    fun request(): AddDriveRequest? {
        val host = target?.host ?: return null
        val chosen = share ?: return null
        val drive = WindowsShareProfile(
            name.trim(), editing?.primaryAddress ?: "\\\\$host\\$chosen", otherHosts(host).joinToString(", "), kind,
        )
        val signIn = if (kind == SignInKind.PASSWORD && remember && password.isNotEmpty()) fullUser(user, domain) to password.toCharArray() else null
        return AddDriveRequest(drive, signIn, if (editing == null) flow.replacing else null, remember)
    }

    private fun add() {
        val choice = flow.replacing
        if (choice != null) confirming = choice else handOver()
    }

    private fun handOver() {
        // The choice may have changed since Add drive asked: a taken name is still never handed over.
        if (closed || problem != null) return
        val request = request() ?: return
        handedOver = true
        onAdd(request)
    }

    /** Find drives: port 445 on this PC's own /24. */
    fun findDrives() {
        if (closed || busy || editing != null) return
        found = emptyList()
        foundNote = null
        run(FINDING) {
            val net = withContext(io) { network(null) }
            val ipv4 = net.ipv4
            val list = if (ipv4 == null) emptyList() else find(DriveFinder.candidates(ipv4, net.prefix ?: 24))
            found = list
            foundNote = when {
                ipv4 == null -> NO_NETWORK
                list.isEmpty() -> NO_DRIVES
                else -> null
            }
        }
    }

    /** Check connection on the Sign in step (design 5.6): the report never holds the user name or password. */
    fun check() {
        val target = target ?: return
        if (closed || !canCheck) return
        val credentials = credentialSource()
        val addresses = listOf(target.host) + otherHosts(target.host)
        report = null
        run(CHECKING) {
            report = withContext(io) {
                // Back or closing stops the check before its next call to Windows or the network.
                ConnectionCheck(
                    network = { network(target.host) },
                    port = { at ->
                        ensureActive()
                        port(at)
                    },
                    signIn = { at ->
                        ensureActive()
                        credentials().let { (who, secret) -> connector.connect(at, target.share, who, secret) }
                    },
                    shares = { at ->
                        ensureActive()
                        connector.listShares(at)
                    },
                ).run(addresses)
            }
        }
    }

    /** Sign in and continue: signs in to the share (or `IPC$`), then lists the shares to choose from. */
    private fun signIn() {
        val target = target ?: return
        val typed = target.share
        val credentials = credentialSource()
        val fixed = editing != null && typed != null
        run(SIGNING_IN) {
            val listed = withContext(io) {
                val (who, secret) = credentials()
                when (val signed = connector.connect(target.host, typed, who, secret)) {
                    is Connected.Failed -> Listed.Failed(signed.message)
                    Connected.Ok -> {
                        // Back or closing while Windows signed in: no share listing after it.
                        ensureActive()
                        if (fixed) Listed.Shares(listOfNotNull(typed)) else listing(target.host, typed)
                    }
                }
            }
            when (listed) {
                is Listed.Failed -> message = listed.why
                is Listed.Shares -> {
                    showShares(listed.names, typed)
                    show(AddStep.CHOOSE_SHARE)
                }
            }
        }
    }

    private sealed interface Listed {
        data class Shares(val names: List<String>) : Listed

        /** [why] is null when the user cancelled: nothing to say. */
        data class Failed(val why: String?) : Listed
    }

    /** The server's shares, with the one typed in the address first when the list leaves it out (a hidden share). */
    private fun listing(host: String, typed: String?): Listed {
        val result = connector.listShares(host)
        val names = result.getOrNull()
            ?: return if (typed != null) Listed.Shares(listOf(typed)) else Listed.Failed(result.exceptionOrNull()?.message ?: SHARES_UNREAD)
        val all = if (typed == null || names.any { it.equals(typed, ignoreCase = true) }) names else listOf(typed) + names
        return if (all.isEmpty()) Listed.Failed(NO_SHARES) else Listed.Shares(all)
    }

    private fun showShares(names: List<String>, typed: String?) {
        shares = names
        share = names.firstOrNull { it.equals(typed, ignoreCase = true) } ?: names.singleOrNull() ?: share?.takeIf { it in names }
        if (!nameEdited) name = share.orEmpty()
    }

    /** Reads what Credential Manager remembers for the server (this PC only, no network) for the notes and the user name. */
    private fun enterSignIn() {
        if (closed) return
        val host = target?.host ?: return
        lookup?.cancel()
        lookup = scope.launch {
            val remembered = try {
                withContext(io) { connector.rememberedSignIn(host) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            savedUser = remembered?.user?.takeIf { it.isNotBlank() }
            if (editing != null && !rememberChosen) rememberNow = remembered?.bySkyWing == true
            val other = SavedDrives.sameServer(host, profiles.filterNot { editing != null && it.name.equals(editing.name, ignoreCase = true) })
            signInNote = when {
                other == null -> null
                editing != null -> "This changes the sign-in for every drive on $host"
                else -> sameServerNote(other, savedUser)
            }
            if (editing == null && other != null && !kindChosen) kind = other.signIn
            val saved = savedUser
            if (kind == SignInKind.PASSWORD && saved != null && user.isBlank()) {
                domain = saved.substringBefore('\\', "")
                user = saved.substringAfter('\\')
                if (domain.isNotEmpty()) domainOpen = true
            }
        }
    }

    /**
     * The sign-in as chosen now, as a source of fresh copies: every call makes a new password array, which the
     * connector clears. Guest is "guest" with no password; Windows sign-in, and a remembered sign-in with no new
     * password, pass nothing so Windows uses what it holds.
     */
    private fun credentialSource(): () -> Pair<String?, CharArray?> {
        val chosen = kind
        val who = fullUser(user, domain)
        val typed = password
        val reuse = reusesSavedSignIn
        return {
            when {
                chosen == SignInKind.GUEST -> GUEST_USER to CharArray(0)
                chosen == SignInKind.WINDOWS || reuse -> null to null
                else -> who to typed.toCharArray()
            }
        }
    }

    private fun otherHosts(host: String): List<String> = ShareHosts.parse(others).filterNot { it.equals(host, ignoreCase = true) }

    /** Runs [block] on [scope] while [progress] says [doing]; one at a time, and a newer step drops its answer. */
    private fun run(doing: String, block: suspend () -> Unit) {
        if (closed || busy) return
        val token = ++runs
        message = null
        progress = doing
        work = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == runs) message = e.message ?: FAILED
            } finally {
                if (token == runs) progress = null
            }
        }
    }

    private fun stopWork() {
        work?.cancel()
        lookup?.cancel()
        work = null
        runs++
        progress = null
    }
}
