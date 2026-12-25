package com.deepak.videolibrary.ui

import android.app.DownloadManager
import android.content.Intent
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.downloads.DownloadItem
import com.deepak.videolibrary.downloads.DownloadPaths
import com.deepak.videolibrary.downloads.DownloadPrefs
import com.deepak.videolibrary.downloads.DownloadSpeed

/** Overall progress of the downloads still running for this server, or null when nothing is downloading. */
private fun activeProgress(items: List<DownloadItem>): Float? {
    val active = items.filter { it.active }
    if (active.isEmpty()) return null
    val total = active.sumOf { maxOf(it.size, it.bytesDone) }
    return if (total > 0) (active.sumOf { it.bytesDone }.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
}

/**
 * The download button shown at the top right of every page. While files are downloading, a small bar under the
 * icon fills with the overall progress.
 */
@Composable
internal fun DownloadsButton(vm: LibraryViewModel) {
    val items by vm.downloads.collectAsStateWithLifecycle()
    val progress = activeProgress(items)
    // On a phone the button stays on the bar only while something is downloading; otherwise it is in the ⋮ menu.
    IconAction(Icons.Filled.Download, if (progress != null) "Downloads, ${(progress * 100).toInt()}% done" else "Downloads", primary = progress != null, onClick = vm::openDownloads) {
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).width(20.dp).height(3.dp),
                strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

/** An icon button whose name appears when it is long-pressed (and is read by screen readers). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IconAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    /** Main buttons stay on a phone's toolbar; the rest go into its ⋮ menu (see CompactToolbar.kt). */
    primary: Boolean = false,
    /** Name in the ⋮ menu, when [label] is too long for a menu line. */
    menuLabel: String = label,
    onClick: () -> Unit,
    overlay: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {},
) {
    if (!primary && LocalToolbarOverflow.current != null) {
        RegisterOverflowEntry(menuLabel, icon, menuLabel, enabled, onClick)
        return
    }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        Box {
            IconButton(onClick = hapticClick(onClick), enabled = enabled) { Icon(icon, contentDescription = label) }
            overlay()
        }
    }
}

/**
 * The Downloads page, opened from the download button: each file with its own bar and speed. Files go to Download/SkyWing, keeping folder names.
 */
@Composable
internal fun DownloadsPage(vm: LibraryViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val studio = LocalLibraryTheme.current.studio != null
    val items by vm.downloads.collectAsStateWithLifecycle()
    BackHandler(onBack = onClose)
    // Speeds are measured on a steady tick, so a stalled file drops to zero instead of keeping its last figure.
    val speed = remember { DownloadSpeed() }
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1_000)
            tick = System.currentTimeMillis()
        }
    }
    val running = items.filter { it.status == DownloadItem.RUNNING }
    // Recorded while composing so each row reads an up-to-date speed; the result is when it was measured.
    val measuredAt = remember(items, tick) {
        val now = System.currentTimeMillis()
        running.forEach { speed.record(it.id, it.bytesDone, now) }
        speed.keepOnly(running.map { it.id }.toSet())
        now
    }
    val waitsForWifi = remember(vm.downloadsOnlyOverWifi, tick) { !DownloadPrefs.mayDownload(context) }
    val active = items.filter { it.active }
    val completed = items.count { it.status == DownloadItem.DONE }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).studioEnter("downloads"), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = hapticClick(onClose)) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back") }
            Text("Downloads", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1)
            if (active.isNotEmpty()) {
                IconAction(Icons.Filled.PlayArrow, "Resume downloads", onClick = vm::resumeDownloads)
                IconAction(Icons.Filled.Stop, "Cancel all downloads", onClick = vm::cancelAllDownloads)
            }
            IconAction(Icons.Filled.Close, "Clear completed downloads", enabled = completed > 0, onClick = vm::clearCompletedDownloads)
            IconAction(Icons.Filled.FolderOpen, "Open Download folder", onClick = {
                runCatching { context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            })
        }
        ParallelDownloadsSetting(vm, Modifier.padding(vertical = 4.dp).studioPanel(0).padding(horizontal = if (studio) 8.dp else 0.dp))
        Box(Modifier.padding(vertical = 4.dp).studioPanel(1).padding(horizontal = if (studio) 12.dp else 4.dp)) {
            SwitchRow(
                "Download films only over Wi-Fi",
                "No downloads over mobile data or a phone's hotspot. What waits goes on by itself when there is Wi-Fi.",
                vm.downloadsOnlyOverWifi,
                onChange = vm::updateDownloadsOnlyOverWifi,
            )
        }
        val waiting = active.count { it.libraryId != vm.currentLibraryId }
        if (waiting > 0) {
            Text(
                "$waiting ${if (waiting == 1) "file belongs" else "files belong"} to another saved server and will continue when you switch back to it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (items.isEmpty()) {
            Text(
                "Nothing downloaded yet. Use Download in the menu of any video or folder, in File Explorer, or on a selection. " +
                    "Files are saved to Download/${DownloadPaths.ROOT} on this device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp).studioPanel(2).padding(if (studio) 14.dp else 0.dp),
            )
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(top = 8.dp, bottom = if (floatingPadding(vm)) 112.dp else 16.dp),
        ) {
            items(items, key = { it.id }) { item ->
                DownloadRow(vm, item, if (item.status == DownloadItem.RUNNING && measuredAt > 0) speed.bytesPerSecond(item.id) else null, waitsForWifi)
                if (!studio) HorizontalDivider()
            }
        }
    }
}

/**
 * "Simultaneous downloads": 1 to 4 (1 by default), shown as one compact line with the current number. Tapping it
 * opens the choices; picking one closes them again. A new choice applies to the next file that starts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ParallelDownloadsSetting(vm: LibraryViewModel, modifier: Modifier = Modifier) {
    var open by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val animate = LocalLibraryTheme.current.studio == null || LocalStudioMotion.current
    Column(modifier.fillMaxWidth().then(if (animate) Modifier.animateContentSize() else Modifier)) {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = hapticClick { open = !open }).padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Simultaneous downloads", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(vm.downloadParallel.toString(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Icon(
                if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (open) "Hide choices" else "Change simultaneous downloads",
                modifier = Modifier.padding(start = 4.dp).size(20.dp),
            )
        }
        if (open) {
            val options = (DownloadPrefs.MIN_PARALLEL..DownloadPrefs.MAX_PARALLEL).toList()
            SkyChoice(options.map { it.toString() }, options.indexOf(vm.downloadParallel), Modifier.padding(top = 4.dp, bottom = 4.dp)) { index ->
                vm.updateDownloadParallel(options[index])
                open = false
            }
        }
    }
}

/** A plain left-to-right progress bar: filled part, then the track, with no gap or end dot. */
@Composable
internal fun FillBar(progress: Float, modifier: Modifier = Modifier) {
    val target = progress.coerceIn(0f, 1f)
    val smooth = if (LocalStudioMotion.current) animateFloatAsState(target, tween(210), label = "Transfer progress") else null
    LinearProgressIndicator(
        progress = { smooth?.value ?: target },
        modifier = modifier.height(4.dp),
        strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/** The line under a file's name; [size] writes out a number of bytes. */
internal fun downloadStatus(item: DownloadItem, otherServer: Boolean, bytesPerSecond: Double?, waitsForWifi: Boolean, size: (Long) -> String): String = when {
    // Not told to have started by a job that was closed in the middle either.
    waitsForWifi && item.active && !otherServer && item.error == null -> "Waiting for Wi-Fi" + if (item.bytesDone > 0) " · ${(item.fraction * 100).toInt()}%" else ""
    else -> plainStatus(item, otherServer, bytesPerSecond, size)
}

private fun plainStatus(item: DownloadItem, otherServer: Boolean, bytesPerSecond: Double?, size: (Long) -> String): String = when (item.status) {
    DownloadItem.QUEUED -> when {
        otherServer -> "Waiting for its server"
        item.error != null -> "Stopped: ${item.error}"
        item.bytesDone > 0 -> "Paused at ${(item.fraction * 100).toInt()}%"
        else -> "Queued"
    }
    DownloadItem.RUNNING -> buildString {
        if (item.size > 0) append("${(item.fraction * 100).toInt()}% · ${size(item.bytesDone)} of ${size(item.size)}") else append("Starting…")
        if (bytesPerSecond != null) append(" · ${DownloadSpeed.format(bytesPerSecond)}")
    }
    DownloadItem.DONE -> "Done · ${size(maxOf(item.size, item.bytesDone))}"
    DownloadItem.FAILED -> "Failed: ${item.error ?: "unknown problem"}"
    else -> "Cancelled"
}

@Composable
private fun DownloadRow(vm: LibraryViewModel, item: DownloadItem, bytesPerSecond: Double?, waitsForWifi: Boolean) {
    val context = LocalContext.current
    val status = downloadStatus(item, otherServer = item.active && item.libraryId != vm.currentLibraryId, bytesPerSecond, waitsForWifi) { Formatter.formatShortFileSize(context, it) }
    val studio = LocalLibraryTheme.current.studio != null
    Row(
        Modifier.fillMaxWidth().padding(vertical = if (studio) 5.dp else 0.dp)
            .studioPanel(item.id.hashCode()).padding(vertical = 8.dp, horizontal = if (studio) 12.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                DownloadPaths.relativePath(item.targetFolder).trimEnd('/'),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.status == DownloadItem.RUNNING || (item.status == DownloadItem.QUEUED && item.bytesDone > 0)) {
                FillBar(item.fraction, Modifier.fillMaxWidth())
            }
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = if (item.status == DownloadItem.FAILED || item.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            item.active -> IconAction(Icons.Filled.Close, "Cancel download of ${item.name}", onClick = { vm.cancelDownload(item.id) })
            item.status == DownloadItem.FAILED || item.status == DownloadItem.CANCELLED -> {
                IconAction(Icons.Filled.Refresh, "Retry download of ${item.name}", onClick = { vm.retryDownload(item.id) })
                IconAction(Icons.Filled.DeleteOutline, "Remove ${item.name} from the list", onClick = { vm.removeDownload(item.id) })
            }
            else -> IconAction(Icons.Filled.DeleteOutline, "Remove ${item.name} from the list", onClick = { vm.removeDownload(item.id) })
        }
    }
}

/**
 * While artwork is being looked up: one quiet line at the top of the app ("Looking up artwork · 12 of 80") over a
 * thin bar that fills from left to right as folders are done. Theme colours keep it readable everywhere.
 */
private data class CurrentActivity(val name: String, val fraction: Float?, val detail: String)

/**
 * Global activity strip: all WorkManager jobs plus library scan, thumbnail generation
 * and downloads. Stays above navigation/content regardless of selected tab.
 */
@Composable
internal fun ArtworkProgressStrip(vm: LibraryViewModel) {
    val context = LocalContext.current
    val libraryId = remember(context) { com.deepak.videolibrary.ServiceLocator.get(context).libraryId }
    val manager = remember(context) { androidx.work.WorkManager.getInstance(context) }
    val sceneFlow = remember(manager, libraryId) {
        manager.getWorkInfosForUniqueWorkFlow(com.deepak.videolibrary.metadata.SceneMetadataWorker.workName(libraryId))
    }
    val posterFlow = remember(manager, libraryId) {
        manager.getWorkInfosForUniqueWorkFlow(com.deepak.videolibrary.metadata.ScenePosterWorker.workName(libraryId))
    }
    val movieFlow = remember(manager, libraryId) {
        manager.getWorkInfosForUniqueWorkFlow(com.deepak.videolibrary.artwork.MoviePosterWorker.workName(libraryId))
    }
    val movies by movieFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val scenes by sceneFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val posters by posterFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val scanActive by vm.scanActive.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val thumbsActive by vm.thumbsActive.collectAsStateWithLifecycle()
    val done by vm.thumbsDone.collectAsStateWithLifecycle()
    val pending by vm.thumbsPending.collectAsStateWithLifecycle()
    val failed by vm.thumbsFailed.collectAsStateWithLifecycle()
    val portrait by vm.portraitProgress.collectAsStateWithLifecycle()
    val transfers by vm.transfers.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()

    // A queued lookup also counts as active: display it immediately.
    fun running(infos: List<androidx.work.WorkInfo>): androidx.work.WorkInfo? =
        infos.firstOrNull { it.state == androidx.work.WorkInfo.State.RUNNING }
            ?: infos.firstOrNull { it.state == androidx.work.WorkInfo.State.ENQUEUED }
    fun jobStatus(name: String, info: androidx.work.WorkInfo?): CurrentActivity? {
        info ?: return null
        val doneCount = info.progress.getInt("done", 0)
        val totalCount = info.progress.getInt("total", 0)
        return CurrentActivity(
            name,
            if (totalCount > 0) (doneCount.toFloat() / totalCount).coerceIn(0f, 1f) else null,
            if (totalCount > 0) "$doneCount of $totalCount"
                else if (info.state == androidx.work.WorkInfo.State.ENQUEUED) "Queued…" else "Working…",
        )
    }

    val active = buildList {
        if (scanActive) add(CurrentActivity(
            "Scanning library", null,
            session?.let { "${it.dirsScanned} folders · ${it.videosFound} videos" } ?: "Scanning…",
        ))
        if (thumbsActive) {
            val total = done + pending + failed
            add(CurrentActivity(
                "Generating thumbnails", if (total > 0) done.toFloat() / total else null,
                if (total > 0) "$done of $total" else "Working…",
            ))
        }
        jobStatus("Identifying scenes", running(scenes))?.let(::add)
        jobStatus("Downloading scene posters", running(posters))?.let(::add)
        jobStatus("Looking up movie posters", running(movies))?.let(::add)
        portrait?.let { (completed, total) ->
            add(CurrentActivity(
                "Looking up performer portraits",
                if (total > 0) (completed.toFloat() / total).coerceIn(0f, 1f) else null,
                if (total > 0) "$completed of $total" else "Working…",
            ))
        }
        val copies = transfers.count { it.state == androidx.work.WorkInfo.State.RUNNING }
        if (copies > 0) add(CurrentActivity("File operations", null, "$copies active"))
        val downloading = downloads.filter { it.active }
        if (downloading.isNotEmpty()) {
            // With "only over Wi-Fi" on and no Wi-Fi the films wait: the strip says so, without a bar.
            val may = DownloadPrefs.mayDownload(context)
            val (title, line) = com.deepak.videolibrary.downloads.DownloadWords.strip(downloading.size, may)
            add(CurrentActivity(title, if (may) activeProgress(downloads) else null, line))
        }
        if (vm.artworkMaintenance) add(CurrentActivity("Updating artwork", null, "Working…"))
    }
    // Dismiss just this active batch. A new operation or an idle transition re-enables it.
    var dismissedBatch by remember { mutableStateOf<String?>(null) }
    val currentBatch = active.map { it.name }.sorted().joinToString("|")
    androidx.compose.runtime.LaunchedEffect(currentBatch) {
        if (currentBatch.isEmpty()) dismissedBatch = null
    }
    androidx.compose.animation.AnimatedVisibility(visible = active.isNotEmpty() && dismissedBatch != currentBatch) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Background activity", modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = hapticClick { dismissedBatch = currentBatch }) {
                    Icon(Icons.Filled.Close, contentDescription = "Hide current progress")
                }
            }
            active.forEach { task ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            task.name,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(task.detail, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (task.fraction == null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
                    } else {
                        LinearProgressIndicator(
                            progress = { task.fraction },
                            modifier = Modifier.fillMaxWidth().height(3.dp),
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    }
                }
            }
        }
    }
}
