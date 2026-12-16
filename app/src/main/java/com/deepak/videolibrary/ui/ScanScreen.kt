package com.deepak.videolibrary.ui

import androidx.compose.ui.res.stringResource
import com.deepak.videolibrary.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.data.ScanErrorEntity
import com.deepak.videolibrary.data.ScanSessionEntity
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.scan.ScanMode
import com.deepak.videolibrary.scan.ScanStatus

/**
 * Scan and thumbnails, shown inside Settings as groups of rows: the library scan with its state, actions and errors
 * ([scan]), the automatic refresh line under it ([refresh]), and thumbnail making ([thumbnails]).
 */
@Composable
internal fun SyncAndThumbnailsSettings(vm: LibraryViewModel, scan: Boolean = true, thumbnails: Boolean = true, refresh: Boolean = scan) {
    if (scan) {
        // Attached to SkyWing Server: the server's scan instead (doc 06 section 4).
        val serverContext = LocalContext.current.applicationContext
        val server = remember { com.deepak.videolibrary.ServiceLocator.get(serverContext).server }
        if (server != null) ServerScanGroup(vm, server) else LibraryScanGroups(vm)
        if (refresh) AutomaticSyncSummary()
    }
    if (thumbnails) ThumbnailGroup(vm)
}

private const val MAX_SHOWN_ERRORS = 200

/** The device's own scan: how the library is doing with the one button for it, then the less used actions. */
@Composable
private fun LibraryScanGroups(vm: LibraryViewModel) {
    val session by vm.session.collectAsStateWithLifecycle()
    val pending by vm.pendingDirs.collectAsStateWithLifecycle()
    val errors by vm.errors.collectAsStateWithLifecycle()
    val active by vm.scanActive.collectAsStateWithLifecycle()
    val total by vm.videoCount.collectAsStateWithLifecycle()
    val thumbsActive by vm.thumbsActive.collectAsStateWithLifecycle()
    val busy = active || thumbsActive || vm.artworkMaintenance
    var confirmEmpty by remember { mutableStateOf(false) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var showDetails by rememberSaveable { mutableStateOf(false) }

    val s = session
    // A session still marked running with no scan at work was cut off.
    val shownStatus = when {
        s == null -> null
        s.status == ScanStatus.RUNNING && !active -> ScanStatus.INTERRUPTED
        else -> s.status
    }
    val headline = if (s == null || shownStatus == null) null else scanHeadline(s, shownStatus, active, thumbsActive, total)
    // Stop ends a scan and thumbnail making alike, so it takes the button while either runs.
    val working = active || thumbsActive

    SettingsGroup {
        RowState(
            title = headline?.title ?: if (active) "Scanning" else "No scan yet",
            detail = if (headline != null) headline.detail
            else if (active) null
            else "Set up the network drive first, then scan.",
            ok = headline?.ok,
            action = if (working) stringResource(R.string.ui_stop_9e25347) else "Scan now",
            actionEnabled = working || !busy,
            onAction = { if (working) vm.stopScan() else vm.startScan(if (s == null) ScanMode.INITIAL else ScanMode.REFRESH) },
        )
        if (active) {
            Column(Modifier.fillMaxWidth().studioEnter(Unit).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                if (s != null && s.currentDir.isNotEmpty()) {
                    Text(
                        "Scanning: ${s.currentDir}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (s != null && s.status == ScanStatus.EMPTY_SOURCE) {
            RowDo(
                title = "Remove missing entries",
                note = "The earlier list was kept in case your drive is unavailable",
                enabled = !busy,
                danger = true,
            ) { confirmEmpty = true }
        }
    }

    // Nothing to offer before the first scan: no empty group.
    val canResume = pending > 0 && !active
    if (canResume || errors.isNotEmpty() || s != null) SettingsGroup("More") {
        if (canResume) {
            RowDo("Resume interrupted scan", enabled = !busy) { vm.startScan(ScanMode.RESUME) }
        }
        if (errors.isNotEmpty()) {
            RowDo("Retry scan errors", note = "Reads the folders that failed again", enabled = !busy) { vm.startScan(ScanMode.RETRY) }
            RowGo("Scan errors", value = errors.size.toString()) { showErrors = true }
        }
        if (s != null) {
            RowGo("Scan details", value = prettyStatus(shownStatus ?: s.status)) { showDetails = true }
        }
    }

    // The sheet goes with its last error, and does not come back by itself with the next one.
    if (showErrors && errors.isEmpty()) androidx.compose.runtime.SideEffect { showErrors = false }
    if (showErrors && errors.isNotEmpty()) ScanErrorsSheet(errors) { showErrors = false }

    if (showDetails && s != null) {
        SettingsSheet("Scan details", onDismiss = { showDetails = false }) {
            SettingsRows {
                RowInfo("Status", prettyStatus(shownStatus ?: s.status))
                RowInfo("Folders read", s.dirsScanned.toString())
                RowInfo("Folders waiting", pending.toString())
                RowInfo("Errors", s.errorCount.toString())
                RowInfo("Videos found", s.videosFound.toString())
                RowInfo("In library", total.toString())
                RowInfo("Finished", s.finishedAt?.let(::shortAgo) ?: "—")
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { SettingsDialogTitle("Remove missing library entries?") },
            text = { Text("This clears the retained index and its video assignments. Files on your drive stay untouched. Export your library first if these files may reappear.") },
            confirmButton = {
                TextButton(onClick = settingsClick {
                    session?.let { vm.confirmEmptyLibrary(it.id) }
                    confirmEmpty = false
                }) { Text("Remove entries") }
            },
            dismissButton = { TextButton(onClick = settingsClick { confirmEmpty = false }) { Text("Keep index") } },
        )
    }
}

/** The words and the dot of the scan's state row. */
private class ScanHeadline(val title: String, val detail: String?, val ok: Boolean?)

private fun scanHeadline(s: ScanSessionEntity, status: String, active: Boolean, thumbsActive: Boolean, total: Int): ScanHeadline {
    val count = "$total videos"
    val title = when {
        active -> "Scanning"
        status == ScanStatus.INTERRUPTED -> "Scan interrupted"
        status == ScanStatus.FAILED -> "Scan failed"
        status == ScanStatus.EMPTY_SOURCE -> "No videos found on the drive"
        else -> count
    }
    val detail = listOfNotNull(
        if (title == count) null else if (status == ScanStatus.EMPTY_SOURCE) "$count kept" else count,
        if (active) null else (s.finishedAt?.let { "last scan " + shortAgo(it).lowercase() } ?: "not finished"),
        if (s.errorCount > 0) (if (s.errorCount == 1) "1 error" else "${s.errorCount} errors") else null,
        if (thumbsActive && !active) "making thumbnails" else null,
    ).joinToString(" · ").replaceFirstChar { it.uppercase() }.takeIf { it.isNotEmpty() }
    val ok: Boolean? = when {
        active -> null
        s.errorCount > 0 -> false
        status == ScanStatus.COMPLETED -> true
        status == ScanStatus.INTERRUPTED || status == ScanStatus.FAILED ||
            status == ScanStatus.COMPLETED_WITH_ERRORS || status == ScanStatus.EMPTY_SOURCE -> false
        else -> null
    }
    return ScanHeadline(title, detail, ok)
}

/** The scan's errors, newest first: the folder or file, then what went wrong. */
@Composable
private fun ScanErrorsSheet(errors: List<ScanErrorEntity>, onDismiss: () -> Unit) {
    val shown = errors.take(MAX_SHOWN_ERRORS)
    SettingsSheet(
        "Scan errors",
        onDismiss = onDismiss,
        note = if (errors.size > shown.size) "Showing the latest ${shown.size}." else null,
    ) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
            items(shown, key = { it.id }) { e ->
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
    }
}

/** Thumbnails: how many are ready, the one common action, the failed ones, and the rarely used actions in a sheet. */
@Composable
private fun ThumbnailGroup(vm: LibraryViewModel) {
    val active by vm.scanActive.collectAsStateWithLifecycle()
    val thumbsActive by vm.thumbsActive.collectAsStateWithLifecycle()
    val thumbsDone by vm.thumbsDone.collectAsStateWithLifecycle()
    val thumbsPending by vm.thumbsPending.collectAsStateWithLifecycle()
    val thumbsFailed by vm.thumbsFailed.collectAsStateWithLifecycle()
    val visibleFailures by vm.visibleFailedThumbnails.collectAsStateWithLifecycle()
    val busy = active || thumbsActive || vm.artworkMaintenance
    var showFailures by rememberSaveable { mutableStateOf(false) }
    var showMaintenance by rememberSaveable { mutableStateOf(false) }
    val all = thumbsDone + thumbsPending + thumbsFailed

    SettingsGroup("Thumbnails") {
        RowInfo(
            "Ready",
            "$thumbsDone of $all",
            note = if (thumbsPending > 0 || thumbsFailed > 0) "$thumbsPending waiting · $thumbsFailed failed" else null,
        )
        if (busy && thumbsPending > 0) {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                FillBar(thumbsDone.toFloat() / all.coerceAtLeast(1), Modifier.fillMaxWidth())
            }
        }
        RowDo(
            title = "Make missing thumbnails",
            enabled = !active && !vm.artworkMaintenance && thumbsPending > 0,
            busy = thumbsActive,
        ) { vm.startThumbnails() }
        if (visibleFailures.isNotEmpty()) {
            RowGo("Failed thumbnails", value = visibleFailures.size.toString()) { showFailures = true }
        }
        RowGo("Thumbnail maintenance", value = if (vm.artworkMaintenance) "Clearing…" else "2 actions") { showMaintenance = true }
    }

    if (showMaintenance) {
        SettingsSheet("Thumbnail maintenance", onDismiss = { showMaintenance = false }) {
            SettingsRows {
                RowDo(
                    title = stringResource(R.string.ui_retry_failed_7b6ca4d),
                    note = "Tries again for videos that got no thumbnail",
                    enabled = !busy && thumbsFailed > 0,
                ) {
                    showMaintenance = false
                    vm.retryFailedThumbnails()
                }
                RowDo(
                    title = if (vm.artworkMaintenance) "Clearing…" else "Clear cache",
                    note = "Deletes the automatic thumbnails and folder covers on this device. Ones you picked are kept.",
                    enabled = !busy,
                    danger = true,
                    busy = vm.artworkMaintenance,
                ) {
                    showMaintenance = false
                    vm.clearThumbnailCache()
                }
            }
        }
    }

    if (showFailures && visibleFailures.isEmpty()) androidx.compose.runtime.SideEffect { showFailures = false }
    if (showFailures && visibleFailures.isNotEmpty()) {
        SettingsSheet(
            "Failed thumbnails",
            onDismiss = { showFailures = false },
            note = "Tap a name for the reason. The X takes one off this list. No video is deleted.",
        ) {
            DismissibleThumbnailFailures(vm, visibleFailures, onLeave = { showFailures = false })
            RowDo("Clear list", note = "Takes all of them off this list") {
                vm.dismissThumbnailFailures(visibleFailures.map { it.relativePath })
                showFailures = false
            }
        }
    }
}

/**
 * Failed-thumbnail list with a per-item dismiss button. Dismissing only hides the entry; no video is deleted.
 * [onLeave] runs when the list should close because the app is going to the folder.
 */
@Composable
private fun DismissibleThumbnailFailures(vm: LibraryViewModel, failures: List<VideoEntity>, onLeave: () -> Unit) {
    var selected by remember { mutableStateOf<VideoEntity?>(null) }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
        items(failures, key = { it.id }) { video ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = settingsClick { selected = video }, modifier = Modifier.weight(1f)) {
                    Text(video.name, modifier = Modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = settingsClick { vm.dismissThumbnailFailures(listOf(video.relativePath)) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Remove ${video.name} from the failed list")
                }
            }
        }
    }
    selected?.let { video ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { SettingsDialogTitle(video.name) },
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
                TextButton(onClick = settingsClick {
                    vm.openFailureFolder(video.relativePath)
                    selected = null
                    onLeave()
                }) { Text("Open folder in File Explorer") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = settingsClick {
                        vm.retryThumbnail(video.id)
                        selected = null
                    }) { Text("Retry this file") }
                    TextButton(onClick = settingsClick {
                        vm.dismissThumbnailFailures(listOf(video.relativePath))
                        selected = null
                    }) { Text("Clear") }
                    TextButton(onClick = settingsClick { selected = null }) { Text("Close") }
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

/** One line for the refresh the app does by itself, with what it last did and a sentence on when it runs. */
@Composable
internal fun AutomaticSyncSummary() {
    val context = LocalContext.current
    val services = remember(context) { com.deepak.videolibrary.ServiceLocator.get(context) }
    val dao = remember(services) { services.db.dao() }
    val latest by dao.observeLatestSession().collectAsStateWithLifecycle(null)
    val lastFinished by produceState<Long?>(null, latest?.id, latest?.status) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dao.lastFinishedScanAt() }
    }
    if (services.server != null) {
        // Attached: every open pulls the server's changes and the drive is never scanned from here (AutoRefresh).
        SettingsGroup(footer = "Gets the changes from SkyWing Server each time you open the app. The server scans the drive.") {
            RowInfo("Automatic refresh", "On open")
        }
    } else {
        val status = when (latest?.status) {
            "RUNNING" -> "Scanning…"
            "COMPLETED" -> "Up to date"
            "COMPLETED_WITH_ERRORS" -> "Finished with errors"
            "EMPTY_SOURCE" -> "Drive empty, earlier list kept"
            "INTERRUPTED" -> "Interrupted"
            "FAILED" -> "Couldn't finish"
            else -> "Not scanned yet"
        }
        SettingsGroup(footer = "Runs when you open the app and the last scan is over 12 hours old. Otherwise the drive is left alone.") {
            RowInfo(
                "Automatic refresh",
                "After 12 hours",
                note = "$status · last scan " + (lastFinished?.let { shortAgo(it).lowercase() } ?: "never"),
            )
        }
    }
}

/** The server's scan, followed every 5 s while this screen is open; when it ends the sync job brings the changes. */
@Composable
private fun ServerScanGroup(vm: LibraryViewModel, server: com.deepak.videolibrary.server.ServerServices) {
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
    val r = report
    val running = r?.state == com.deepak.videolibrary.server.ServerScanWatch.RUNNING
    val finishedAt = r?.scan?.finishedAt
    val counts = r?.scan?.counts
    SettingsGroup(footer = "SkyWing Server scans this library.") {
        RowState(
            title = when {
                r == null -> "Checking the server…"
                running -> "Scanning on the server"
                else -> finishedAt?.let { "Last scan " + shortAgo(it).lowercase() } ?: "No scan has run yet"
            },
            detail = counts?.let { c ->
                "${c.seen} videos · ${c.added} new · ${c.changed} changed · ${c.removed} removed" + if (c.errors > 0) " · ${c.errors} errors" else ""
            },
            ok = if (running || finishedAt == null) null else counts?.let { c -> !(c.errors > 0) },
            action = "Scan now",
            actionEnabled = !running,
            busy = running,
            onAction = { vm.startScan(ScanMode.REFRESH) },
        )
    }
}

/** "Just now", "15 min ago", "3 h ago", "2 d ago": short enough for one line in a row. */
private fun shortAgo(time: Long): String {
    val minutes = ((System.currentTimeMillis() - time) / 60_000L).coerceAtLeast(0)
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 48 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / (24 * 60)} d ago"
    }
}
