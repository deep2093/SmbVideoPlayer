package com.deepak.videolibrary.ui

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.server.AttachFlow
import com.deepak.videolibrary.server.AttachStep
import com.deepak.videolibrary.server.Attachment
import com.deepak.videolibrary.server.ServerServices
import com.deepak.videolibrary.server.doneLines
import com.deepak.videolibrary.server.mappingLine
import com.deepak.videolibrary.server.serverStatusLine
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
    var attached by remember { mutableStateOf(ServiceLocator.get(context).server != null) }
    val server = ServiceLocator.get(context).server
    if (attached && server != null) {
        val state by server.hub.state.collectAsState()
        val status by server.status.collectAsState()
        SettingsStaticCard("SkyWing Server") {
            Text("This library is attached to SkyWing Server.", style = MaterialTheme.typography.bodyMedium)
            Text(serverStatusLine(state, status.removed), style = MaterialTheme.typography.bodyMedium)
        }
    } else if (!attached) {
        AttachServerCard(onAttached = { attached = true })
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
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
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
        syncAll = { services.startServer().syncAll() },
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
