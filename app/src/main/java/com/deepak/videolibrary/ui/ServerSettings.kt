package com.deepak.videolibrary.ui

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.server.AttachFlow
import com.deepak.videolibrary.server.AttachStep
import com.deepak.videolibrary.server.Attachment
import com.deepak.videolibrary.server.COPY_SETTINGS_BUTTON
import com.deepak.videolibrary.server.COPY_SETTINGS_CONFIRM
import com.deepak.videolibrary.server.NEEDS_SERVER
import com.deepak.videolibrary.server.SCREEN_LOCK_LINE
import com.deepak.videolibrary.server.STILLS_BACKFILL_CHOICES
import com.deepak.videolibrary.server.ServerServices
import com.deepak.videolibrary.server.SettingsWrite
import com.deepak.videolibrary.server.UNLOCK_OFF_AFTER_CHANGE
import com.deepak.videolibrary.server.UnlockAvailability
import com.deepak.videolibrary.server.adminProblem
import com.deepak.videolibrary.server.artworkJobLines
import com.deepak.videolibrary.server.cacheClearedText
import com.deepak.videolibrary.server.doneLines
import com.deepak.videolibrary.server.leaveWords
import com.deepak.videolibrary.server.mappingLine
import com.deepak.videolibrary.server.pairCodeLine
import com.deepak.videolibrary.server.reviewCountsText
import com.deepak.videolibrary.server.runStartedText
import com.deepak.videolibrary.server.scanNotStarted
import com.deepak.videolibrary.server.serverStatusLine
import com.deepak.videolibrary.server.unlockAvailability
import com.skywing.api.AdminStatus
import com.skywing.api.ArtworkRunStarted
import com.skywing.api.DeviceInfo
import com.skywing.client.connect.Address
import com.skywing.client.connect.ApiResult
import com.skywing.client.connect.ConnectionState
import com.skywing.client.connect.DeviceSession
import com.skywing.client.connect.LeaveResult
import com.skywing.client.connect.Pairing
import com.skywing.client.skywing.LibraryApi
import com.skywing.client.skywing.MappingProposal
import com.skywing.client.skywing.PathMapping
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.text.DateFormat
import java.time.Clock
import java.util.Date

/*
 * Settings → SkyWing Server (doc 06 section 3; D-083), as rows (owner, 2026-12-15: "too manu buttons inside setting make
 * it modern ... need a linear design with ease of understanding"). The page has one button, in its status row; everything
 * else is a row, and a job with a field or several steps opens in a sheet.
 */

/** Attach this library to a server; once attached, its status, keys, artwork, devices and the admin steps. [onSetup] opens the artwork setup. */
@Composable
internal fun SkyWingServerSettings(onSetup: () -> Unit, serverOnly: Boolean = false) {
    val context = LocalContext.current.applicationContext
    var server by remember { mutableStateOf(ServiceLocator.get(context).server) }
    var detached by remember { mutableStateOf<String?>(null) }
    val current = server
    if (current != null) {
        ServerAdminPage(current, onSetup, onDetached = { message ->
            detached = message
            server = null
        })
    } else {
        AttachServerRows(notice = detached, onSetup = onSetup, serverOnly = serverOnly, onAttached = {
            detached = null
            server = ServiceLocator.get(context).server
        })
    }
}

/** The groups of the attached page; a step's answer shows in the group it was started from. */
private const val AT_STATUS = "status"
private const val AT_KEYS = "keys"
private const val AT_ARTWORK = "artwork"
private const val AT_DEVICES = "devices"
private const val AT_ADMIN = "admin"
private const val AT_STOP = "stop"

/** What the attached page's parts share: whether a step runs, what the last one said and where, and how to run one. */
private class AdminSteps(
    val busy: Boolean,
    val message: String?,
    val messageAt: String,
    /** Names the group the next step starts from and clears the last answer. */
    val from: (String) -> Unit,
    val start: (suspend () -> Unit) -> Unit,
    /** As [start], after the admin password when the unlock has run out. */
    val startUnlocked: (suspend () -> Unit) -> Unit,
    val report: (ApiResult<*>, String) -> Unit,
    val say: (String) -> Unit,
)

/** The page while attached (doc 06 section 10): status, scans, keys, artwork, devices, the admin password, Stop using. */
@Composable
private fun ServerAdminPage(server: ServerServices, onSetup: () -> Unit, onDetached: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val admin = server.session.admin
    val state by server.hub.state.collectAsState()
    val status by server.status.collectAsState()
    // Read before leaving: leaving forgets the attachment that says whether this device has a drive.
    val leave = remember(server) { leaveWords(server.serverOnly) }
    var adminStatus by remember { mutableStateOf<AdminStatus?>(null) }
    var devices by remember { mutableStateOf<List<DeviceInfo>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageAt by remember { mutableStateOf(AT_STATUS) }
    var pairCode by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var renaming by remember { mutableStateOf<DeviceInfo?>(null) }
    var changingPassword by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    val time = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val unlock = rememberAdminUnlock(server) { message = it }
    val phoneUnlocks by unlock.on.collectAsState()
    // Looked at again on coming back, as a screen lock may have been set or removed in the phone's own settings.
    var phoneUnlock by remember { mutableStateOf(unlockAvailability(context)) }
    LifecycleResumeEffect(context) {
        phoneUnlock = unlockAvailability(context)
        onPauseOrDispose { }
    }

    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Something went wrong. Try again."
                // The class only: messages from the network can name the server's outside address.
                Log.w("ServerAdmin", "Admin step stopped: ${e.javaClass.simpleName}")
            } finally {
                busy = false
            }
        }
    }

    /** Says what happened; an expired unlock asks for the password next time. */
    fun report(result: ApiResult<*>, done: String) {
        if (result is ApiResult.UnlockRequired || (result as? ApiResult.Refused)?.code == "unlock_required") server.gate.close()
        message = adminProblem(result) ?: done
    }

    /** Runs a ⚠ action at once while unlocked; otherwise after the phone's fingerprint or PIN, or the password (D-040). */
    fun unlocked(action: suspend () -> Unit) = unlock.ask(then = { run(action) })

    /** The next step starts from the group [where]: its answer shows there, and the last answer goes. */
    fun from(where: String) {
        // A step that still runs keeps its place: its answer is not moved to a sheet opened meanwhile.
        if (busy) return
        messageAt = where
        message = null
    }

    LaunchedEffect(refresh) {
        withContext(Dispatchers.IO) {
            try {
                (admin.status() as? ApiResult.Ok)?.let { adminStatus = it.value }
                (admin.devices() as? ApiResult.Ok)?.let { devices = it.value.devices }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ServerAdmin", "Status not read: ${e.javaClass.simpleName}")
            }
        }
    }

    // The status row: green only while the server answers and this device is on it.
    val connection = state
    val removed = status.removed
    val connected = !removed && connection is ConnectionState.Server && !connection.serverTooOld
    val atHome = (connection as? ConnectionState.Server)?.address == Address.HOME
    val scan = adminStatus?.scan
    val lastFinished = scan?.last?.finishedAt
    val scanLine = when {
        scan == null -> null
        scan.state == "running" -> "Scan running now"
        lastFinished != null -> "Last scan ${time.format(Date(lastFinished))}"
        else -> "No scan yet"
    }
    val statusTitle = when {
        removed -> "Removed from the server"
        connected -> "Connected"
        else -> serverStatusLine(connection, false)
    }
    val statusDetail = when {
        removed -> "Stop using SkyWing Server, then pair again."
        connected -> listOfNotNull(if (atHome) "At home" else "Away from home", scanLine).joinToString(" · ")
        else -> scanLine
    }
    val statusOk: Boolean? = when {
        connected -> true
        removed || connection is ConnectionState.Offline || connection is ConnectionState.AppTooOld -> false
        else -> null
    }

    SettingsGroup {
        RowState(statusTitle, statusDetail, statusOk, action = "Scan now", busy = busy) {
            from(AT_STATUS)
            run {
                val result = server.library.scan()
                message = if (result is ApiResult.Ok) "Scan started." else scanNotStarted(result)
                refresh++
            }
        }
        if (messageAt == AT_STATUS) SaidRow(message)
        if (scan?.guardTripped == true) {
            RowDo(
                "Confirm missing files",
                note = "The last scan stopped because many files seemed to be missing from the drive. Confirm only if you moved or deleted them on purpose.",
                enabled = !busy,
                danger = true,
            ) {
                from(AT_STATUS)
                unlocked {
                    report(server.library.confirmMissing(), "Confirmed. The server is scanning again.")
                    refresh++
                }
            }
        }
        RowGo("Server details", value = adminStatus?.let { "Version ${it.version}" }) { details = true }
    }

    ArtworkAdminGroups(
        server,
        AdminSteps(busy, message, messageAt, from = ::from, start = ::run, startUnlocked = ::unlocked, report = ::report, say = { message = it }),
        refresh,
        onSetup,
    )

    SettingsGroup("Devices") {
        devices.forEach { device ->
            // This device leaves with Stop using SkyWing Server, so its sheet has no Remove.
            RowGo(device.name, value = if (device.thisDevice) "This device" else platformName(device.platform), enabled = !busy) {
                from(AT_DEVICES)
                renaming = device
            }
        }
        if (devices.isEmpty()) SaidRow("The server has not sent the list yet.")
        if (messageAt == AT_DEVICES) SaidRow(message)
    }

    SettingsGroup("Admin") {
        RowGo("Admin password", value = "Change", enabled = !busy) {
            from(AT_ADMIN)
            changingPassword = true
        }
        if (phoneUnlocks || phoneUnlock == UnlockAvailability.READY || phoneUnlock == UnlockAvailability.NO_SCREEN_LOCK) {
            RowInfo(
                "Fingerprint or PIN unlock", if (phoneUnlocks) "On" else "Off",
                note = when {
                    phoneUnlocks -> null
                    phoneUnlock == UnlockAvailability.NO_SCREEN_LOCK -> SCREEN_LOCK_LINE
                    else -> "Tick the box the next time you type the admin password."
                },
            )
        }
        if (phoneUnlocks) {
            RowDo("Forget the saved password", enabled = !busy) {
                from(AT_ADMIN)
                run {
                    unlock.forget()
                    // So the next step asks, as the words say.
                    server.gate.close()
                    message = "Forgotten. Type the password next time."
                }
            }
        }
        RowDo("New pairing code", note = "A one-time code for pairing another device.", enabled = !busy) {
            from(AT_ADMIN)
            unlocked {
                val result = admin.pairCode()
                if (result is ApiResult.Ok) {
                    pairCode = pairCodeLine(result.value.code, result.value.expiresAt) { at -> time.format(Date(at)) }
                } else {
                    report(result, "")
                }
            }
        }
        pairCode?.let { Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) }
        if (messageAt == AT_ADMIN) SaidRow(message)
    }

    SettingsGroup {
        RowAsk(
            "Stop using SkyWing Server",
            question = leave.question,
            confirm = "Stop using",
            enabled = !busy,
        ) {
            from(AT_STOP)
            run {
                // Finishes even if this page closes on the way.
                val left = withContext(NonCancellable) { ServiceLocator.get(context).detachServer() }
                val lines = listOfNotNull(
                    "Remove this device on the server's admin page when you can.".takeIf { left == LeaveResult.ServerNotReached },
                    leave.done,
                )
                withContext(Dispatchers.Main) { onDetached(lines.joinToString("\n")) }
            }
        }
        if (messageAt == AT_STOP) SaidRow(message)
    }

    if (details) {
        // The whole connection line, then every fact the server sent.
        SettingsSheet("Server details", onDismiss = { details = false }, note = serverStatusLine(connection, removed)) {
            adminStatus?.let { info ->
                SettingsRows {
                    RowInfo("Server version", info.version)
                    info.scan?.let { known ->
                        val finished = known.last?.finishedAt
                        RowInfo(
                            "Last scan",
                            when {
                                known.state == "running" -> "Running now"
                                finished != null -> time.format(Date(finished))
                                else -> "None yet"
                            },
                        )
                        known.nextScheduledAt?.let { RowInfo("Next scan", time.format(Date(it))) }
                    }
                }
                info.artwork?.let { art ->
                    FieldCaption("Artwork jobs")
                    artworkJobLines(art).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            Text(reviewCountsText(server.attachment.reviewCounts()), style = MaterialTheme.typography.bodyMedium)
        }
    }

    renaming?.let { device ->
        var name by remember(device.id) { mutableStateOf(device.name) }
        SettingsSheet(device.name, onDismiss = { renaming = null }) {
            FieldCaption("Name")
            PillTextField(value = name, onValueChange = { name = it }, label = "Device name", modifier = Modifier.fillMaxWidth())
            SheetButton("Save", enabled = name.isNotBlank() && !busy) {
                val newName = name.trim()
                renaming = null
                run {
                    report(admin.rename(device.id, newName), "Renamed.")
                    refresh++
                }
            }
            if (!device.thisDevice) {
                SettingsRows {
                    RowDo("Remove device", note = "It will need a new pairing code to come back.", enabled = !busy, danger = true) {
                        renaming = null
                        unlocked {
                            report(admin.remove(device.id), "Removed ${device.name}.")
                            refresh++
                        }
                    }
                }
            }
        }
    }

    if (changingPassword) {
        var current by remember { mutableStateOf("") }
        var next by remember { mutableStateOf("") }
        fun close() {
            current = ""
            next = ""
            changingPassword = false
        }
        SettingsSheet("Admin password", onDismiss = { close() }) {
            PasswordPillField(current, { current = it }, "Current password", Modifier.fillMaxWidth())
            PasswordPillField(next, { next = it }, "New password", Modifier.fillMaxWidth())
            SheetButton("Change", enabled = current.isNotEmpty() && next.isNotEmpty() && !busy) {
                val old = current.toCharArray()
                val new = next.toCharArray()
                close()
                run {
                    try {
                        val opened = admin.unlock(old)
                        if (opened is ApiResult.Ok) {
                            // A new password ends every unlock.
                            server.gate.close()
                            val changed = admin.changePassword(old, new)
                            val stillOn = changed !is ApiResult.Ok || unlock.keepAfterChange(new)
                            report(changed, "Admin password changed." + if (stillOn) "" else " $UNLOCK_OFF_AFTER_CHANGE")
                        } else {
                            report(opened, "")
                        }
                    } finally {
                        old.fill('\u0000')
                        new.fill('\u0000')
                    }
                }
            }
        }
    }

    // Last, so it opens over a sheet that asked for it.
    AdminUnlockDialog(unlock)
}

/** A paired device's kind, for the right of its row; null for one this version does not know (never the server's own text). */
private fun platformName(platform: String): String? = when (platform.lowercase()) {
    "android" -> "Android"
    "windows" -> "Windows"
    else -> null
}

/** What a step said, as a row of the group it was started from. Nothing while there is nothing to say. */
@Composable
private fun SaidRow(text: String?) {
    if (text.isNullOrEmpty()) return
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
}

/** In a sheet that stays open: a spinner while its step runs, then what the step said. */
@Composable
private fun SheetAnswer(steps: AdminSteps, at: String) {
    val said = steps.message
    if (steps.busy) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
    } else if (steps.messageAt == at && !said.isNullOrEmpty()) {
        Text(said, style = MaterialTheme.typography.bodyMedium)
    }
}

/** The small name over a field whose own hint is hidden once it holds text. */
@Composable
private fun FieldCaption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The one filled button of a sheet with a form. */
@Composable
private fun SheetButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = hapticClick(onClick), enabled = enabled, shape = settingsActionShape(), modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(text) }
}

/** Attaching (doc 06 sections 3.1 and 9): not connected, the folders to match, the first sync, done, or what stopped. */
@Composable
private fun AttachServerRows(notice: String?, onSetup: () -> Unit, onAttached: () -> Unit, serverOnly: Boolean = false) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val flow = remember { attachFlow(context) }
    val step by flow.step.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var deviceName by remember { mutableStateOf(defaultDeviceName()) }
    var byHand by remember { mutableStateOf<PathMapping?>(null) }
    var checked by remember { mutableStateOf<String?>(null) }
    var pairing by remember { mutableStateOf(false) }

    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The class only: messages from the network can name the server's outside address.
                Log.w("ServerAttach", "Attach step stopped: ${e.javaClass.simpleName}")
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) { run { flow.start() } }

    when (val current = step) {
        AttachStep.EnterAddress -> SettingsGroup {
            // [notice]: what Stop using SkyWing Server said, until this library is attached again.
            RowState("Not connected", detail = notice, ok = null, busy = busy)
            RowGo(
                "Pair with a server",
                note = if (serverOnly) "Use SkyWing Server only. No drive settings needed." else "Attach this library to your SkyWing Server.",
                enabled = !busy,
            ) { pairing = true }
        }
        is AttachStep.Mapping -> {
            val proposal = current.proposal
            val manual = byHand ?: (proposal as? MappingProposal.Ask)?.let { it.bestGuess ?: PathMapping("", "") }
            SettingsGroup("Folders") {
                if (proposal is MappingProposal.Confirm && manual == null) {
                    RowState("Is this right?", detail = mappingLine(proposal), ok = null, action = "Use this", busy = busy) {
                        run { flow.accept(proposal.mapping) }
                    }
                    RowDo("Choose by hand", enabled = !busy) {
                        byHand = proposal.mapping
                        checked = null
                    }
                } else if (manual != null) {
                    RowState(
                        "Match the folders",
                        detail = (proposal as? MappingProposal.Ask)?.let { flow.askLine(it) },
                        ok = null,
                        action = "Use this",
                        actionEnabled = checked != null && flow.agreeing(manual) >= 1,
                        busy = busy,
                    ) { run { flow.accept(manual) } }
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FieldCaption("Library folder")
                        PillTextField(
                            value = manual.appPrefix,
                            onValueChange = { byHand = manual.copy(appPrefix = it.trim('/')); checked = null },
                            label = "Library folder",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FieldCaption("Server folder")
                        PillTextField(
                            value = manual.serverPrefix,
                            onValueChange = { byHand = manual.copy(serverPrefix = it.trim('/')); checked = null },
                            label = "Server folder",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    RowDo("Check", note = checked ?: "Check the folders before you use them.", enabled = !busy) { checked = flow.checkLine(manual) }
                }
                RowDo("Cancel", note = "This device leaves the server.", enabled = !busy, danger = true) {
                    byHand = null
                    run { flow.cancel() }
                }
            }
        }
        AttachStep.Syncing -> SettingsGroup {
            RowState("Filling the library from the server…", ok = null, busy = true)
        }
        is AttachStep.Done -> SettingsGroup {
            RowState("Connected", detail = doneLines(current).joinToString("\n"), ok = true, action = "Set up artwork") {
                onAttached()
                onSetup()
            }
            RowDo("Later", note = "Set up artwork is on this page, under Artwork.", onClick = onAttached)
        }
        is AttachStep.Problem -> SettingsGroup {
            RowState(
                if (current.back == AttachStep.Syncing) "First sync not finished" else "Not connected",
                detail = current.message,
                ok = false,
                action = "Try again",
                busy = busy,
            ) { run { flow.retry() } }
        }
    }

    if (pairing) {
        SettingsSheet("Pair with a server", onDismiss = { pairing = false }, note = "Make a pairing code on the server first.") {
            PillTextField(
                value = address,
                onValueChange = { address = it },
                label = "Server address",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            FieldCaption("The NAS's address at home")
            PillTextField(
                value = code,
                onValueChange = { code = it },
                label = "Pairing code",
                // Codes are letters and digits (like K7QM-3XRD): the full keyboard, capitals on, no autocorrect.
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            PillTextField(value = deviceName, onValueChange = { deviceName = it }, label = "This device's name", modifier = Modifier.fillMaxWidth())
            FieldCaption("This device's name on the server")
            SheetButton("Pair", enabled = !busy && address.isNotBlank() && code.isNotBlank() && deviceName.isNotBlank()) {
                pairing = false
                run { flow.pair(address, code, deviceName) }
            }
        }
    }
}

private fun defaultDeviceName(): String =
    listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }.joinToString(" ").ifBlank { "Android device" }

/** The attach steps over this library's stores (D-080); the kit does the server work. */
private fun attachFlow(context: Context): AttachFlow {
    val services = ServiceLocator.get(context)
    val attachment = services.serverAttachment
    val filesDir = services.artworkContext.filesDir
    val key by lazy { ServerServices.deviceKey(services.libraryId) }
    val secrets = ServerServices.secrets(services.libraryId, filesDir)
    var pairedName = defaultDeviceName()
    fun session() = DeviceSession(OkHttpClient(), key, attachment.profiles, secrets, Clock.systemUTC())
    return AttachFlow(
        pairedNotAttached = { attachment.profiles.read() != null && attachment.read() == null },
        pair = { address, code, name ->
            pairedName = name
            val host = address.substringBefore(':')
            val port = address.substringAfter(':', "").toIntOrNull() ?: HOME_PORT
            Pairing(OkHttpClient()).pair(
                homeAddress = host, homePort = port, code = code, deviceName = name, platform = "android",
                key = key, profiles = attachment.profiles, secrets = secrets,
            )
        },
        resolve = { samples -> LibraryApi(session()).resolve(samples) },
        localVideos = { services.db.dao().allStamps().map { it.relativePath to it.size } },
        saveAttachment = { mapping, only ->
            attachment.write(Attachment(mapping, System.currentTimeMillis(), importDone = false, deviceName = pairedName, serverOnly = only))
            services.startServer()
        },
        // The library and hides only: the artwork comes with the sync job that follows (final review I1).
        syncAll = { services.startServer().syncAll(withArtwork = false) },
        leave = {
            val left = runCatching { session().leave() }.getOrDefault(LeaveResult.ServerNotReached)
            services.stopServer()
            runCatching { key.forget() }
            secrets.clear()
            attachment.clear()
            left
        },
        linkedVideos = { services.db.serverDao().linkedVideoCount() },
        // Phase 4C (D-131): nothing set up when pairing finishes (no drive saved, not attached, no videos).
        serverOnly = {
            com.deepak.videolibrary.server.firstRunChoice(
                driveSaved = com.deepak.videolibrary.server.driveSaved(services.settings.load()),
                attached = services.server != null,
                videos = services.db.dao().observeVideoCount().first(),
            )
        },
    )
}

private const val HOME_PORT = 8097

/** The seek previews choice in short words, in the order of [STILLS_BACKFILL_CHOICES] (nightly, allNow). */
private val STILLS_SHORT_LABELS = listOf("Nightly", "All now")

/**
 * The admin page's keys and artwork (Phase 3B, D-107, D-110): the provider keys (saved and removed after the admin
 * password), the older films' stills, "Use this device's artwork settings", and the four maintenance runs. A key is
 * typed in its sheet and sent once; it is never shown again, logged or kept on this device.
 */
@Composable
private fun ArtworkAdminGroups(server: ServerServices, steps: AdminSteps, refresh: Int, onSetup: () -> Unit) {
    val context = LocalContext.current
    val admin = server.admin
    var keys by remember { mutableStateOf(server.savedServerSettings()?.keys) }
    var stills by remember { mutableStateOf<String?>(null) }
    // The provider whose key sheet is open.
    var keySheet by remember { mutableStateOf<String?>(null) }
    var maintenance by remember { mutableStateOf(false) }
    LaunchedEffect(refresh) {
        withContext(Dispatchers.IO) {
            (admin.stillsBackfill() as? ApiResult.Ok)?.let { stills = it.value.value }
            server.refreshServerSettings()
            keys = server.savedServerSettings()?.keys
        }
    }

    SettingsGroup("Matching keys") {
        RowGo("StashDB key", value = if (keys?.stashdb == true) "Key saved" else "Not set") {
            steps.from(AT_KEYS)
            keySheet = "stashdb"
        }
        RowGo("ThePornDB key", value = if (keys?.tpdb == true) "Key saved" else "Not set") {
            steps.from(AT_KEYS)
            keySheet = "tpdb"
        }
        if (steps.messageAt == AT_KEYS) SaidRow(steps.message)
    }

    SettingsGroup(
        "Artwork",
        footer = "Seek previews are made for videos that have none yet. Nightly works for an hour each night. " +
            "All now does every video in one go, then goes back to Nightly.",
    ) {
        RowGo("Set up artwork", note = "Permission, keys and where pictures go, step by step", enabled = !steps.busy, onClick = onSetup)
        val choices = STILLS_BACKFILL_CHOICES
        // No pill until the server has said which one is set; a tap on the one already set does nothing.
        RowPick("Seek previews for videos", STILLS_SHORT_LABELS, choices.indexOf(stills), enabled = !steps.busy) { index ->
            if (choices[index] != stills) {
                steps.from(AT_ARTWORK)
                steps.start {
                    val result = admin.setStillsBackfill(choices[index])
                    if (result is ApiResult.Ok) stills = result.value.value
                    steps.report(result, "Saved.")
                }
            }
        }
        RowAsk(COPY_SETTINGS_BUTTON, question = COPY_SETTINGS_CONFIRM, confirm = "Use them", danger = false, enabled = !steps.busy) {
            steps.from(AT_ARTWORK)
            steps.start {
                val attached = ServiceLocator.get(context).attachedSettings
                val result = attached?.copyDevice() ?: SettingsWrite.Failed(NEEDS_SERVER)
                steps.say(
                    when (result) {
                        SettingsWrite.Saved -> "The server now uses this device's artwork settings."
                        SettingsWrite.NeedsPassword -> "Enter the admin password again."
                        is SettingsWrite.Failed -> result.text
                    },
                )
            }
        }
        RowGo("Maintenance", value = "4 actions") {
            steps.from(AT_ARTWORK)
            maintenance = true
        }
        if (steps.messageAt == AT_ARTWORK) SaidRow(steps.message)
    }

    keySheet?.let { provider ->
        val stash = provider == "stashdb"
        ServerKeySheet(
            title = if (stash) "StashDB key" else "ThePornDB key",
            provider = provider,
            saved = if (stash) keys?.stashdb == true else keys?.tpdb == true,
            server = server,
            steps = steps,
            onDismiss = { keySheet = null },
            onChanged = { keys = server.savedServerSettings()?.keys },
        )
    }

    if (maintenance) {
        fun started(call: suspend () -> ApiResult<ArtworkRunStarted>): () -> Unit = {
            steps.from(AT_ARTWORK)
            steps.start {
                val result = call()
                steps.say(if (result is ApiResult.Ok) runStartedText(result.value.queued) else adminProblem(result) ?: "")
            }
        }
        SettingsSheet("Maintenance", onDismiss = { maintenance = false }) {
            SettingsRows {
                RowDo("Clear cache", note = "Removes the thumbnails and seek previews. The server makes them again.", enabled = !steps.busy) {
                    steps.from(AT_ARTWORK)
                    steps.start {
                        val result = admin.clearCache()
                        steps.say(if (result is ApiResult.Ok) cacheClearedText(result.value.removed) else adminProblem(result) ?: "")
                    }
                }
                RowDo("Retry failed", note = "Tries every failed artwork job again.", enabled = !steps.busy, onClick = started { admin.retryFailed() })
                RowDo(
                    "Rebuild thumbnails",
                    note = "Makes every video's thumbnail again. The old one shows until the new one is ready.",
                    enabled = !steps.busy,
                    onClick = started { admin.rebuildThumbnails() },
                )
                RowDo(
                    "Recheck unmatched",
                    note = "Looks online again for what was not found or was not clear.",
                    enabled = !steps.busy,
                    onClick = started { admin.recheck() },
                )
            }
            SheetAnswer(steps, AT_ARTWORK)
        }
    }
}

/** One provider key on the server: type a key to save or replace it, test the saved one, remove it. The key itself never comes back. */
@Composable
private fun ServerKeySheet(
    title: String,
    provider: String,
    saved: Boolean,
    server: ServerServices,
    steps: AdminSteps,
    onDismiss: () -> Unit,
    onChanged: suspend () -> Unit,
) {
    var key by remember(provider) { mutableStateOf("") }
    SettingsSheet(title, onDismiss) {
        PasswordPillField(key, { key = it }, if (saved) "Key saved. Type a new key to replace it." else "API key", Modifier.fillMaxWidth())
        SheetButton("Save", enabled = key.isNotBlank() && !steps.busy) {
            val typed = key.trim()
            key = ""
            steps.from(AT_KEYS)
            steps.startUnlocked {
                steps.report(server.admin.saveKey(provider, typed), "Key saved.")
                server.refreshServerSettings()
                onChanged()
            }
        }
        // Both stay in their place, greyed while no key is saved.
        SettingsRows {
            RowDo("Test key", enabled = saved && !steps.busy) {
                steps.from(AT_KEYS)
                steps.start {
                    val result = server.admin.testKey(provider)
                    steps.say(if (result is ApiResult.Ok) result.value.message else adminProblem(result) ?: "")
                }
            }
            RowDo("Remove key", enabled = saved && !steps.busy, danger = true) {
                steps.from(AT_KEYS)
                steps.startUnlocked {
                    steps.report(server.admin.removeKey(provider), "Key removed.")
                    server.refreshServerSettings()
                    onChanged()
                }
            }
        }
        SheetAnswer(steps, AT_KEYS)
    }
}
