package com.deepak.videolibrary.ui

import androidx.compose.ui.res.stringResource
import com.deepak.videolibrary.R

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.scan.ScanMode
import com.deepak.videolibrary.scan.ScanStatus

/**
 * Sync and thumbnails, shown inside Settings: automatic sync status, the library scan with its actions and errors,
 * and thumbnail generation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SyncAndThumbnailsSettings(vm: LibraryViewModel, scan: Boolean = true, thumbnails: Boolean = true, refresh: Boolean = scan) {
    val session by vm.session.collectAsStateWithLifecycle()
    val pending by vm.pendingDirs.collectAsStateWithLifecycle()
    val errors by vm.errors.collectAsStateWithLifecycle()
    val active by vm.scanActive.collectAsStateWithLifecycle()
    val total by vm.videoCount.collectAsStateWithLifecycle()
    val thumbsActive by vm.thumbsActive.collectAsStateWithLifecycle()
    val thumbsDone by vm.thumbsDone.collectAsStateWithLifecycle()
    val thumbsPending by vm.thumbsPending.collectAsStateWithLifecycle()
    val thumbsFailed by vm.thumbsFailed.collectAsStateWithLifecycle()
    val visibleFailures by vm.visibleFailedThumbnails.collectAsStateWithLifecycle()
    val busy = active || thumbsActive || vm.artworkMaintenance
    var confirmEmpty by remember { androidx.compose.runtime.mutableStateOf(false) }
    var scanMenu by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var showFailures by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var showErrors by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var showDetails by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }

    if(confirmEmpty) androidx.compose.material3.AlertDialog(
        onDismissRequest={confirmEmpty=false},
        title={Text("Remove missing library entries?")},
        text={Text("This clears the retained index and its video assignments. Files on your drive stay untouched. Export your library first if these files may reappear.")},
        confirmButton={TextButton(onClick={session?.let { vm.confirmEmptyLibrary(it.id) };confirmEmpty=false}){Text("Remove entries")}},
        dismissButton={TextButton(onClick={confirmEmpty=false}){Text("Keep index")}},
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // ---- Automatic sync ----
            if (scan && refresh) AutomaticSyncSummary()

            // ---- Library scan: status, numbers, actions ----
            // Attached to SkyWing Server: the server's scan instead (doc 06 section 4).
            val serverContext = LocalContext.current.applicationContext
            val server = remember { com.deepak.videolibrary.ServiceLocator.get(serverContext).server }
            if (scan && server != null) ServerScanSection(vm, server)
            if (scan && server == null) run {
                ScanSection("Library scan") {
                    val s = session
                    if (s == null) {
                        Text(stringResource(R.string.ui_no_scan_has_run_yet_save_your_server_in_se_1e216fb),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val shownStatus = if (s.status == ScanStatus.RUNNING && !active) "INTERRUPTED" else s.status
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(
                                prettyStatus(shownStatus),
                                style = MaterialTheme.typography.titleSmall,
                                color = when (shownStatus) {
                                    ScanStatus.RUNNING -> MaterialTheme.colorScheme.primary
                                    ScanStatus.FAILED -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (active) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            "$total videos · " + (s.finishedAt?.let { "finished " + shortAgo(it).lowercase() } ?: "not finished") +
                                if (s.errorCount > 0) " · ${s.errorCount} errors" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (s.errorCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                        TextButton(onClick = { showDetails = !showDetails }) { Text(if (showDetails) "Hide details" else "Details") }
                        if (showDetails) Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ScanStat("Folders", s.dirsScanned.toString(), Modifier.weight(1f))
                            ScanStat("Waiting", pending.toString(), Modifier.weight(1f))
                            ScanStat("Errors", s.errorCount.toString(), Modifier.weight(1f), warn = s.errorCount > 0)
                        }
                        if (showDetails) Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ScanStat("Found", s.videosFound.toString(), Modifier.weight(1f))
                            ScanStat("In library", total.toString(), Modifier.weight(1f))
                            ScanStat("Finished", s.finishedAt?.let(::shortAgo) ?: "—", Modifier.weight(1f))
                        }
                        if (active && s.currentDir.isNotEmpty()) {
                            Text(
                                "Scanning: ${s.currentDir}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if(s?.status==ScanStatus.EMPTY_SOURCE) {
                        Text("No videos found. The previous index was kept in case your drive is unavailable.",color=MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(enabled=!busy,onClick={confirmEmpty=true}){Text("Remove missing entries…")}
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.startScan(if (session == null) ScanMode.INITIAL else ScanMode.REFRESH) }, enabled = !busy) {
                            Text(if (session == null) "Scan library" else "Refresh library")
                        }
                        if (active || thumbsActive) OutlinedButton(onClick = vm::stopScan) { Text(stringResource(R.string.ui_stop_9e25347)) }
                        Box {
                            TextButton(onClick = { scanMenu = true }, enabled = !busy) { Text(stringResource(R.string.ui_more_actions_a1e34f9)) }
                            androidx.compose.material3.DropdownMenu(scanMenu, { scanMenu = false }) {
                                listOf("Full scan" to ScanMode.INITIAL, "Resume interrupted scan" to ScanMode.RESUME, "Retry scan errors" to ScanMode.RETRY).forEach { (label, mode) ->
                                    androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = { scanMenu = false; vm.startScan(mode) })
                                }
                            }
                        }
                    }
                }
            }

            // ---- Scan errors ----
            if (scan && server == null && errors.isNotEmpty()) {
                TextButton(onClick = { showErrors = !showErrors }) { Text(if (showErrors) "Hide scan errors" else "View scan errors (${errors.size})") }
                if (showErrors) errors.take(MAX_SHOWN_ERRORS).forEach { e ->
                    Column(Modifier.padding(vertical = 2.dp)) {
                        Text(
                            e.path.ifEmpty { "(connection)" },
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(e.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        HorizontalDivider(Modifier.padding(top = 8.dp))
                    }
                }
            }

            // ---- Thumbnails ----
            if (thumbnails) run {
                val all = thumbsDone + thumbsPending + thumbsFailed
                ScanSection("Thumbnails") {
                    Text(
                        "$thumbsDone ready · $thumbsPending waiting · $thumbsFailed failed",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (visibleFailures.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                    if (busy && thumbsPending > 0) {
                        FillBar(thumbsDone.toFloat() / all.coerceAtLeast(1), Modifier.fillMaxWidth())
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = vm::startThumbnails, enabled = !busy && thumbsPending > 0) { Text(stringResource(R.string.ui_generate_fc45f9b)) }
                        OutlinedButton(onClick = vm::retryFailedThumbnails, enabled = !busy && thumbsFailed > 0) { Text(stringResource(R.string.ui_retry_failed_7b6ca4d)) }
                        TextButton(onClick = vm::clearThumbnailCache, enabled = !busy) { Text(if(vm.artworkMaintenance) "Clearing…" else "Clear cache") }
                    }
                    if (visibleFailures.isNotEmpty()) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            TextButton(onClick = { showFailures = !showFailures }, modifier = Modifier.weight(1f)) {
                                Text(if (showFailures) "Hide failed thumbnails" else "View failed thumbnails")
                            }
                            TextButton(onClick = { vm.dismissThumbnailFailures(visibleFailures.map { it.relativePath }) }) {
                                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Clear")
                            }
                        }
                        if (showFailures) DismissibleThumbnailFailures(vm, visibleFailures)
                    }
                }
            }

    }
}

private const val MAX_SHOWN_ERRORS = 200

/** Failed-thumbnail list with a per-item dismiss button. Dismissing only hides the entry; no video is deleted. */
@Composable
private fun DismissibleThumbnailFailures(vm: LibraryViewModel, failures: List<VideoEntity>) {
    var selected by remember { mutableStateOf<VideoEntity?>(null) }
    Text("Failed thumbnails (${failures.size})", style = MaterialTheme.typography.titleMedium)
    Text(
        "Tap a filename for the reason. Use the X to remove an entry from this list, or Clear to remove all of them.",
        style = MaterialTheme.typography.bodySmall,
    )
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
        items(failures, key = { it.id }) { video ->
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextButton(onClick = { selected = video }, modifier = Modifier.weight(1f)) {
                    Text(video.name, modifier = Modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { vm.dismissThumbnailFailures(listOf(video.relativePath)) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Remove ${video.name} from the failed list")
                }
            }
        }
    }
    selected?.let { video ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(video.name) },
            text = {
                Column {
                    Text(
                        video.thumbError
                            ?: "This thumbnail failed in an earlier build. Retry it to record a reason if Android provides one.",
                    )
                    Text(video.relativePath, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.openFailureFolder(video.relativePath)
                    selected = null
                }) { Text("Open folder in File Explorer") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        vm.retryThumbnail(video.id)
                        selected = null
                    }) { Text("Retry this file") }
                    TextButton(onClick = {
                        vm.dismissThumbnailFailures(listOf(video.relativePath))
                        selected = null
                    }) { Text("Clear") }
                    TextButton(onClick = { selected = null }) { Text("Close") }
                }
            },
        )
    }
}

private fun prettyStatus(status: String) =
    status.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }

/** A titled part of a Settings section: a small heading and its rows, with no box around it. */
@Composable
internal fun ScanSection(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    SettingsStaticCard(title, content)
}

/** Compact value-over-label tile used for scan and thumbnail counters. */
@Composable
private fun ScanStat(label: String, value: String, modifier: Modifier = Modifier, warn: Boolean = false) {
    Column(
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(14.dp))
            // Glass themes: a darker inset keeps white numbers and labels readable on the frosted card.
            .background(
                if (LocalLibraryTheme.current.light) Color.White.copy(alpha = 0.7f)
                else if (LocalLibraryTheme.current.glass) Color.Black.copy(alpha = 0.24f)
                else MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun AutomaticSyncSummary() {
    val context = LocalContext.current
    val dao = remember(context) { com.deepak.videolibrary.ServiceLocator.get(context).db.dao() }
    val latest by dao.observeLatestSession().collectAsStateWithLifecycle(null)
    val lastFinished by produceState<Long?>(null, latest?.id, latest?.status) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dao.lastFinishedScanAt() }
    }
    val status = when (latest?.status) {
        "RUNNING" -> "Scanning…"
        "COMPLETED" -> "Up to date"
        "COMPLETED_WITH_ERRORS" -> "Finished with scan errors"
        "EMPTY_SOURCE" -> "Drive empty · index retained"
        "INTERRUPTED" -> "Interrupted · use Resume"
        "FAILED" -> "Couldn't finish · use Resume or Refresh"
        else -> "Not scanned yet"
    }
    ScanSection("Automatic refresh") {
        Text(
            "Refreshes by itself when you open the app and the last scan is over 12 hours old. Otherwise the drive is left alone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "$status · last scan " + (lastFinished?.let { shortAgo(it).lowercase() } ?: "never"),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The server's scan, followed every 5 s while this screen is open; when it ends the sync job brings the changes. */
@Composable
private fun ServerScanSection(vm: LibraryViewModel, server: com.deepak.videolibrary.server.ServerServices) {
    val context = LocalContext.current.applicationContext
    val watch = remember(server) {
        com.deepak.videolibrary.server.ServerScanWatch(
            latest = { server.library.latestScan() },
            wait = { kotlinx.coroutines.delay(it) },
            onDone = { com.deepak.videolibrary.server.ServerSyncWorker.enqueue(context, server.libraryId) },
        )
    }
    androidx.compose.runtime.LaunchedEffect(watch, vm.serverScanRequests) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { watch.follow() }
    }
    val report by watch.report.collectAsStateWithLifecycle()
    ScanSection("Library scan") {
        Text("SkyWing Server scans this library.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val r = report
        val running = r?.state == com.deepak.videolibrary.server.ServerScanWatch.RUNNING
        Text(
            when {
                r == null -> "Checking the server…"
                running -> "Scanning on the server"
                else -> r.scan?.finishedAt?.let { "Last scan " + shortAgo(it).lowercase() } ?: "No scan has run yet"
            },
            style = MaterialTheme.typography.titleSmall,
        )
        if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
        r?.scan?.counts?.let { c ->
            Text(
                "${c.seen} videos · ${c.added} new · ${c.changed} changed · ${c.removed} removed" + if (c.errors > 0) " · ${c.errors} errors" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = if (c.errors > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        }
        Button(onClick = { vm.startScan(ScanMode.REFRESH) }, enabled = !running) { Text("Refresh library") }
    }
}

/** "Just now", "15 min ago", "3 h ago", "2 d ago": short enough for one line in a tile. */
private fun shortAgo(time: Long): String {
    val minutes = ((System.currentTimeMillis() - time) / 60_000L).coerceAtLeast(0)
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 48 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / (24 * 60)} d ago"
    }
}
