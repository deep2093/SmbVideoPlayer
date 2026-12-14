package com.deepak.videolibrary.ui

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.SegmentedButton
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.AlertDialog
import kotlinx.coroutines.NonCancellable
import java.text.DateFormat
import java.util.Date
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.server.AttachFlow
import com.deepak.videolibrary.server.AttachStep
import com.deepak.videolibrary.server.Attachment
import com.deepak.videolibrary.server.ServerServices
import com.deepak.videolibrary.server.doneLines
import com.deepak.videolibrary.server.mappingLine
import com.deepak.videolibrary.server.adminProblem
import com.deepak.videolibrary.server.pairCodeLine
import com.deepak.videolibrary.server.scanNotStarted
import com.deepak.videolibrary.server.serverStatusLine
import com.skywing.api.AdminStatus
import com.skywing.api.DeviceInfo
import com.skywing.client.connect.ApiResult
import com.skywing.client.connect.DeviceSession
import com.skywing.client.connect.LeaveResult
import com.skywing.client.connect.Pairing
import com.skywing.client.skywing.LibraryApi
import com.skywing.client.skywing.MappingProposal
import com.skywing.client.skywing.PathMapping
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.time.Clock

/** Settings → Connection → SkyWing Server (doc 06 section 3; D-083): attach this library, later its status and devices. */
@Composable
internal fun SkyWingServerSettings() {
    val context = LocalContext.current.applicationContext
    var server by remember { mutableStateOf(ServiceLocator.get(context).server) }
    var detached by remember { mutableStateOf<String?>(null) }
    val current = server
    if (current != null) {
        ServerAdminPage(current, onDetached = { message ->
            detached = message
            server = null
        })
    } else {
        detached?.let { message ->
            SettingsStaticCard("SkyWing Server") { Text(message, style = MaterialTheme.typography.bodyMedium) }
        }
        AttachServerCard(onAttached = {
            detached = null
            server = ServiceLocator.get(context).server
        })
    }
}

/** The page while attached (doc 06 section 10): status, scans, devices, the admin password, Stop using. */
@Composable
private fun ServerAdminPage(server: ServerServices, onDetached: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val admin = server.session.admin
    val state by server.hub.state.collectAsState()
    val status by server.status.collectAsState()
    var adminStatus by remember { mutableStateOf<AdminStatus?>(null) }
    var devices by remember { mutableStateOf<List<DeviceInfo>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var pairCode by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    // The unlock lasts 10 minutes on the server; this device asks again a minute early.
    var unlockedUntil by remember { mutableLongStateOf(0L) }
    var waitingForPassword by remember { mutableStateOf<(suspend () -> Unit)?>(null) }
    var renaming by remember { mutableStateOf<DeviceInfo?>(null) }
    var changingPassword by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    val time = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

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
        if (result is ApiResult.UnlockRequired || (result as? ApiResult.Refused)?.code == "unlock_required") unlockedUntil = 0
        message = adminProblem(result) ?: done
    }

    /** Runs a ⚠ action at once while unlocked; otherwise asks for the admin password first (D-040). */
    fun unlocked(action: suspend () -> Unit) {
        if (System.currentTimeMillis() < unlockedUntil) run(action) else waitingForPassword = action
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

    SettingsStaticCard("SkyWing Server") {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(serverStatusLine(state, status.removed), style = MaterialTheme.typography.bodyMedium)
            adminStatus?.let { info ->
                Text("Server version ${info.version}", style = MaterialTheme.typography.bodySmall)
                info.scan?.let { scan ->
                    val finished = scan.last?.finishedAt
                    val last = when {
                        scan.state == "running" -> "Last scan: running now"
                        finished != null -> "Last scan: ${time.format(Date(finished))}"
                        else -> "Last scan: none yet"
                    }
                    Text(last, style = MaterialTheme.typography.bodySmall)
                    scan.nextScheduledAt?.let { Text("Next scan: ${time.format(Date(it))}", style = MaterialTheme.typography.bodySmall) }
                    if (scan.guardTripped) {
                        Text(
                            "The last scan stopped because many files seemed to be missing from the drive. If you moved or deleted them on purpose, confirm.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        OutlinedButton(onClick = {
                            unlocked {
                                report(server.library.confirmMissing(), "Confirmed. The server is scanning again.")
                                refresh++
                            }
                        }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Confirm missing files") }
                    }
                }
            }
            Button(onClick = {
                run {
                    val result = server.library.scan()
                    message = if (result is ApiResult.Ok) "Scan started." else scanNotStarted(result)
                    refresh++
                }
            }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Scan now") }
            message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (busy) CircularProgressIndicator()
        }
    }
    ArtworkAdminCard(server, adminStatus, busy, refresh, run = ::run, unlocked = ::unlocked, report = ::report, onMessage = { message = it })
    SettingsStaticCard("Paired devices") {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            devices.forEach { device ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (device.thisDevice) "${device.name} (this device)" else device.name,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    // Fixed places, so every row's buttons line up; this device leaves with Stop using SkyWing Server instead.
                    TextButton(onClick = { renaming = device }, enabled = !busy, modifier = Modifier.width(DEVICE_BUTTON)) { Text("Rename") }
                    if (!device.thisDevice) {
                        TextButton(onClick = {
                            unlocked {
                                report(admin.remove(device.id), "Removed ${device.name}.")
                                refresh++
                            }
                        }, enabled = !busy, modifier = Modifier.width(DEVICE_BUTTON)) { Text("Remove") }
                    } else {
                        Spacer(Modifier.width(DEVICE_BUTTON))
                    }
                }
            }
        }
    }
    SettingsStaticCard("Admin") {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EqualButtons(
                listOf(
                    "Change admin password" to { changingPassword = true },
                    "Make a pairing code" to {
                        unlocked {
                            val result = admin.pairCode()
                            if (result is ApiResult.Ok) {
                                pairCode = pairCodeLine(result.value.code, result.value.expiresAt) { at -> time.format(Date(at)) }
                            } else {
                                report(result, "")
                            }
                        }
                    },
                ),
                enabled = !busy,
            )
            pairCode?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            OutlinedButton(
                onClick = { confirmStop = true },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Stop using SkyWing Server") }
        }
    }

    waitingForPassword?.let { action ->
        var password by remember { mutableStateOf("") }
        fun close() {
            password = ""
            waitingForPassword = null
        }
        AlertDialog(
            onDismissRequest = { close() },
            title = { Text("Admin password") },
            text = {
                PillTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = "Admin password",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(enabled = password.isNotEmpty() && !busy, onClick = {
                    val chars = password.toCharArray()
                    close()
                    run {
                        val result = try {
                            admin.unlock(chars)
                        } finally {
                            chars.fill('\u0000')
                        }
                        if (result is ApiResult.Ok) {
                            unlockedUntil = System.currentTimeMillis() + UNLOCK_MS
                            action()
                        } else {
                            report(result, "")
                        }
                    }
                }) { Text("Unlock") }
            },
            dismissButton = { TextButton(onClick = { close() }) { Text("Cancel") } },
        )
    }

    renaming?.let { device ->
        var name by remember(device.id) { mutableStateOf(device.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename device") },
            text = { PillTextField(value = name, onValueChange = { name = it }, label = "Device name", modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && !busy, onClick = {
                    val newName = name.trim()
                    renaming = null
                    run {
                        report(admin.rename(device.id, newName), "Renamed.")
                        refresh++
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }

    if (changingPassword) {
        var current by remember { mutableStateOf("") }
        var next by remember { mutableStateOf("") }
        fun close() {
            current = ""
            next = ""
            changingPassword = false
        }
        AlertDialog(
            onDismissRequest = { close() },
            title = { Text("Change admin password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillTextField(
                        value = current, onValueChange = { current = it }, label = "Current password",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                    )
                    PillTextField(
                        value = next, onValueChange = { next = it }, label = "New password",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = current.isNotEmpty() && next.isNotEmpty() && !busy, onClick = {
                    val old = current.toCharArray()
                    val new = next.toCharArray()
                    close()
                    run {
                        try {
                            val unlock = admin.unlock(old)
                            if (unlock is ApiResult.Ok) {
                                // A new password ends every unlock.
                                unlockedUntil = 0
                                report(admin.changePassword(old, new), "Admin password changed.")
                            } else {
                                report(unlock, "")
                            }
                        } finally {
                            old.fill('\u0000')
                            new.fill('\u0000')
                        }
                    }
                }) { Text("Change") }
            },
            dismissButton = { TextButton(onClick = { close() }) { Text("Cancel") } },
        )
    }

    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("Stop using SkyWing Server?") },
            text = { Text("This device leaves the server. The library, hides and progress stay on this device, and it goes back to the drive.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    confirmStop = false
                    run {
                        // Finishes even if this page closes on the way.
                        val left = withContext(NonCancellable) { ServiceLocator.get(context).detachServer() }
                        val lines = listOfNotNull(
                            "Remove this device on the server's admin page when you can.".takeIf { left == LeaveResult.ServerNotReached },
                            "Stopped using SkyWing Server. The library is back on the drive.",
                        )
                        withContext(Dispatchers.Main) { onDetached(lines.joinToString("\n")) }
                    }
                }) { Text("Stop using") }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun AttachServerCard(onAttached: () -> Unit) {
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

    SettingsStaticCard("SkyWing Server") {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (val current = step) {
                AttachStep.EnterAddress -> {
                    Text("Attach this library to your SkyWing Server. Make a pairing code on the server first.", style = MaterialTheme.typography.bodySmall)
                    PillTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = "Server address",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("The NAS's address at home", style = MaterialTheme.typography.bodySmall)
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
                    Button(
                        onClick = { run { flow.pair(address, code, deviceName) } },
                        enabled = !busy && address.isNotBlank() && code.isNotBlank() && deviceName.isNotBlank(),
                    ) { Text("Pair") }
                }
                is AttachStep.Mapping -> {
                    val proposal = current.proposal
                    val manual = byHand ?: (proposal as? MappingProposal.Ask)?.let { it.bestGuess ?: PathMapping("", "") }
                    if (proposal is MappingProposal.Confirm && manual == null) {
                        Text(mappingLine(proposal), style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { run { flow.accept(proposal.mapping) } }, enabled = !busy) { Text("Use this") }
                            OutlinedButton(onClick = { byHand = proposal.mapping; checked = null }, enabled = !busy) { Text("Choose by hand") }
                        }
                    } else if (manual != null) {
                        if (proposal is MappingProposal.Ask) Text(flow.askLine(proposal), style = MaterialTheme.typography.bodyMedium)
                        PillTextField(
                            value = manual.appPrefix,
                            onValueChange = { byHand = manual.copy(appPrefix = it.trim('/')); checked = null },
                            label = "Library folder",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        PillTextField(
                            value = manual.serverPrefix,
                            onValueChange = { byHand = manual.copy(serverPrefix = it.trim('/')); checked = null },
                            label = "Server folder",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        checked?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { checked = flow.checkLine(manual) }, enabled = !busy) { Text("Check") }
                            Button(
                                onClick = { run { flow.accept(manual) } },
                                enabled = !busy && checked != null && flow.agreeing(manual) >= 1,
                            ) { Text("Use this") }
                        }
                    }
                    TextButton(onClick = { byHand = null; run { flow.cancel() } }, enabled = !busy) { Text("Cancel") }
                }
                AttachStep.Syncing -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator()
                    Text("Filling the library from the server…", style = MaterialTheme.typography.bodyMedium)
                }
                is AttachStep.Done -> {
                    doneLines(current).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Button(onClick = onAttached) { Text("Done") }
                }
                is AttachStep.Problem -> {
                    Text(current.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = { run { flow.retry() } }, enabled = !busy) { Text("Try again") }
                }
            }
            if (busy && step !is AttachStep.Syncing) CircularProgressIndicator()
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
        saveAttachment = { mapping ->
            attachment.write(Attachment(mapping, System.currentTimeMillis(), importDone = false, deviceName = pairedName))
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
    )
}

private const val HOME_PORT = 8097
private val DEVICE_BUTTON = 96.dp
private const val UNLOCK_MS = 9 * 60_000L

/**
 * The admin page's artwork part (Phase 3B, D-107, D-110): the jobs and the review counts, "Use this device's artwork
 * settings", the provider keys (saved and removed after the admin password), the older films' stills, and the four
 * maintenance runs. A key is typed here and sent once; it is never shown, logged or kept on this device.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ArtworkAdminCard(
    server: ServerServices,
    adminStatus: AdminStatus?,
    busy: Boolean,
    refresh: Int,
    run: (suspend () -> Unit) -> Unit,
    unlocked: (suspend () -> Unit) -> Unit,
    report: (ApiResult<*>, String) -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val admin = server.admin
    var keys by remember { mutableStateOf(server.savedServerSettings()?.keys) }
    var stills by remember { mutableStateOf<String?>(null) }
    var confirmCopy by remember { mutableStateOf(false) }
    LaunchedEffect(refresh) {
        withContext(Dispatchers.IO) {
            (admin.stillsBackfill() as? ApiResult.Ok)?.let { stills = it.value.value }
            server.refreshServerSettings()
            keys = server.savedServerSettings()?.keys
        }
    }
    SettingsStaticCard("Artwork") {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            adminStatus?.artwork?.let { art ->
                com.deepak.videolibrary.server.artworkJobLines(art).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            Text(com.deepak.videolibrary.server.reviewCountsText(server.attachment.reviewCounts()), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { confirmCopy = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(com.deepak.videolibrary.server.COPY_SETTINGS_BUTTON, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            ServerKeyRow("StashDB", "stashdb", keys?.stashdb == true, busy, run, unlocked, report, onMessage) {
                keys = server.savedServerSettings()?.keys
            }
            ServerKeyRow("ThePornDB", "tpdb", keys?.tpdb == true, busy, run, unlocked, report, onMessage) {
                keys = server.savedServerSettings()?.keys
            }
            Text("Older films' seek-bar stills", style = MaterialTheme.typography.bodyMedium)
            // One two-part switch: equal halves, the chosen one filled.
            val choices = com.deepak.videolibrary.server.STILLS_BACKFILL_CHOICES
            androidx.compose.material3.SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                choices.forEachIndexed { index, choice ->
                    SegmentedButton(
                        selected = stills == choice,
                        onClick = {
                            if (stills != choice) run {
                                val result = admin.setStillsBackfill(choice)
                                if (result is ApiResult.Ok) stills = result.value.value
                                report(result, "Saved.")
                            }
                        },
                        shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(index, choices.size),
                        colors = choiceColors(),
                        enabled = !busy,
                        icon = {},
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(com.deepak.videolibrary.server.stillsBackfillLabel(choice), textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2)
                    }
                }
            }
            // The four maintenance runs, two to a row.
            fun started(call: suspend () -> ApiResult<com.skywing.api.ArtworkRunStarted>): () -> Unit = {
                run {
                    val result = call()
                    onMessage(if (result is ApiResult.Ok) com.deepak.videolibrary.server.runStartedText(result.value.queued) else adminProblem(result) ?: "")
                }
            }
            EqualButtons(
                listOf(
                    "Clear cache" to {
                        run {
                            val result = admin.clearCache()
                            onMessage(if (result is ApiResult.Ok) com.deepak.videolibrary.server.cacheClearedText(result.value.removed) else adminProblem(result) ?: "")
                        }
                    },
                    "Retry failed" to started { admin.retryFailed() },
                    "Rebuild thumbnails" to started { admin.rebuildThumbnails() },
                    "Recheck unconfirmed" to started { admin.recheck() },
                ),
                enabled = !busy,
            )
        }
    }
    if (confirmCopy) {
        AlertDialog(
            onDismissRequest = { confirmCopy = false },
            text = { Text(com.deepak.videolibrary.server.COPY_SETTINGS_CONFIRM) },
            confirmButton = {
                TextButton(onClick = {
                    confirmCopy = false
                    run {
                        val attached = ServiceLocator.get(context).attachedSettings
                        val result = attached?.copyDevice() ?: com.deepak.videolibrary.server.SettingsWrite.Failed(com.deepak.videolibrary.server.NEEDS_SERVER)
                        onMessage(
                            when (result) {
                                com.deepak.videolibrary.server.SettingsWrite.Saved -> "The server now uses this device's artwork settings."
                                com.deepak.videolibrary.server.SettingsWrite.NeedsPassword -> "Enter the admin password again."
                                is com.deepak.videolibrary.server.SettingsWrite.Failed -> result.text
                            },
                        )
                    }
                }) { Text("Use them") }
            },
            dismissButton = { TextButton(onClick = { confirmCopy = false }) { Text("Cancel") } },
        )
    }
}

/** One provider key on the server, with today's labels; the key itself never comes back. */
@Composable
private fun ServerKeyRow(
    label: String,
    provider: String,
    saved: Boolean,
    busy: Boolean,
    run: (suspend () -> Unit) -> Unit,
    unlocked: (suspend () -> Unit) -> Unit,
    report: (ApiResult<*>, String) -> Unit,
    onMessage: (String) -> Unit,
    onChanged: suspend () -> Unit,
) {
    val server = ServiceLocator.get(LocalContext.current).server ?: return
    var key by remember(provider) { mutableStateOf("") }
    Text(label, style = MaterialTheme.typography.bodyMedium)
    androidx.compose.material3.OutlinedTextField(
        value = key,
        onValueChange = { key = it },
        label = { Text(if (saved) "Key saved. Type to replace." else "API key") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
    // Three equal buttons in one row; Remove stays in its place, greyed while no key is saved.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(modifier = Modifier.weight(1f), onClick = {
            val typed = key.trim()
            key = ""
            unlocked {
                report(server.admin.saveKey(provider, typed), "Key saved.")
                server.refreshServerSettings()
                onChanged()
            }
        }, enabled = key.isNotBlank() && !busy) { Text("Save key", maxLines = 1) }
        OutlinedButton(modifier = Modifier.weight(1f), onClick = {
            run {
                val result = server.admin.testKey(provider)
                onMessage(if (result is ApiResult.Ok) result.value.message else adminProblem(result) ?: "")
            }
        }, enabled = saved && !busy) { Text("Test", maxLines = 1) }
        OutlinedButton(modifier = Modifier.weight(1f), onClick = {
            unlocked {
                report(server.admin.removeKey(provider), "Key removed.")
                server.refreshServerSettings()
                onChanged()
            }
        }, enabled = saved && !busy) { Text("Remove", maxLines = 1) }
    }
}
