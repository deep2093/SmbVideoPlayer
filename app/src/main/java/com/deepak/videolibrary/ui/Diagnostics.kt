package com.deepak.videolibrary.ui

import androidx.compose.ui.res.stringResource
import com.deepak.videolibrary.R

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * Opt-in, app-local diagnostics. No SMB credentials, paths, titles or media URLs are recorded.
 * Export uses Android's share sheet and includes only explicitly recorded app events.
 */
object AppDiagnostics {
    private const val PREFS = "diagnostics"
    private const val LIMIT = 250
    private val UNSAFE_CATEGORY = Regex("[^a-zA-Z0-9_-]")
    private val UNSAFE_DETAIL = Regex("[^a-zA-Z0-9 _.,:=-]")
    private val events = ArrayDeque<String>()
    private val lock = Any()

    private var frameSummary = "No frame sample collected"
    fun frameSample(durations: List<Double>, budgetMs: Double) {
        if (durations.isEmpty()) return
        val sorted = durations.sorted()
        val p95 = sorted[((sorted.size - 1) * 0.95).toInt()]
        val late = durations.count { it > budgetMs }
        synchronized(lock) {
            frameSummary =
                "${durations.size} frames; p95 ${"%.1f".format(
                    java.util.Locale.ROOT,
                    p95,
                )} ms; $late over ${"%.1f".format(java.util.Locale.ROOT,budgetMs)} ms display budget"
        }
    }

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("enabled", false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("enabled", enabled)
            .apply()
        if (!enabled) clear()
    }

    fun clear() = synchronized(lock) {
        events.clear()
        frameSummary = "No frame sample collected"
    }

    fun record(context: Context, category: String, detail: String) {
        if (!enabled(context)) return
        val safeCategory = category.replace(UNSAFE_CATEGORY, "").take(32)
        // Callers must supply only safe, non-identifying status strings.
        val safeDetail = detail.replace(UNSAFE_DETAIL, "").take(160)
        synchronized(lock) {
            if (events.size >= LIMIT) events.removeFirst()
            events.addLast("${SystemClock.elapsedRealtime()}ms | $safeCategory | $safeDetail")
        }
    }

    fun report(context: Context): String {
        val memory = ActivityManager.MemoryInfo()
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        manager.getMemoryInfo(memory)
        val heap = Runtime.getRuntime()
        val display = if (Build.VERSION.SDK_INT >= 30) {
            context.display?.refreshRate ?: 0f
        } else {
            (context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.refreshRate
        }
        val entries = synchronized(lock) { events.toList() }
        return buildString {
            appendLine("SkyWing diagnostics")
            appendLine("Generated: ${DateFormat.getDateTimeInstance().format(Date())}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE}")
            appendLine("Display reported refresh rate: $display Hz (not measured app FPS)")
            appendLine("Java heap used: ${(heap.totalMemory() - heap.freeMemory()) / 1048576} MiB")
            appendLine("Java heap maximum: ${heap.maxMemory() / 1048576} MiB")
            appendLine("Native heap allocated: ${Debug.getNativeHeapAllocatedSize() / 1048576} MiB")
            appendLine("System available memory: ${memory.availMem / 1048576} MiB")
            appendLine("System low memory: ${memory.lowMemory}")
            appendLine("Rendered frames: ${synchronized(lock) { frameSummary }}")
            appendLine("Diagnostics enabled: ${enabled(context)}")
            appendLine("Events (${entries.size}):")
            entries.forEach { appendLine(it) }
        }
    }
}

/**
 * SkyWing Server lines, while this library is attached (D-083). Shown on this device only: never part of the shared
 * report, since the unmatched paths name films and folders.
 */
@Composable
private fun ServerDiagnostics(refresh: Int) {
    val context = LocalContext.current
    val services = com.deepak.videolibrary.ServiceLocator.get(context)
    val server = services.server ?: return
    val status by server.status.collectAsState()
    val unmatchedPaths by server.importUnmatched.collectAsState()
    val counts by produceState<Triple<Int, Int, Int>?>(null, refresh, status) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            Triple(services.db.serverDao().unmatchedVideoCount(), server.pending.count(), server.foldersWaiting())
        }
    }
    val history = com.deepak.videolibrary.server.artworkHistoryLine(
        done = server.attachment.read()?.artworkImportDone == true,
        unmatched = server.attachment.artworkImportUnmatched(),
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("SkyWing Server", style = MaterialTheme.typography.titleSmall)
        counts?.let { (videos, hides, folders) ->
            Text("Videos the server doesn't have: $videos", style = MaterialTheme.typography.bodySmall)
            if (hides > 0) Text("Hides waiting to be sent: $hides", style = MaterialTheme.typography.bodySmall)
            if (folders > 0) Text("Folder changes waiting to be sent: $folders", style = MaterialTheme.typography.bodySmall)
        }
        Text(history, style = MaterialTheme.typography.bodySmall)
        val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        Text(com.deepak.videolibrary.server.lastSyncLine(status) { time.format(Date(it)) }, style = MaterialTheme.typography.bodySmall)
        status.stopped?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        status.folders?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (unmatchedPaths.isNotEmpty()) {
            Text("Hidden items the server couldn't match:", style = MaterialTheme.typography.bodySmall)
            unmatchedPaths.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/**
 * The diagnostics controls, shown directly inside the Diagnostics section of Settings. There is no
 * separate page or inner expander: the section that hosts it already expands and collapses.
 */
@Composable
fun DiagnosticsSettings() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(AppDiagnostics.enabled(context)) }
    var refresh by remember { mutableIntStateOf(0) }
    // Only composed while the section is open, so the live refresh stops when it collapses.
    LaunchedEffect(enabled) {
        while (enabled) {
            delay(2000)
            refresh++
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsGroup(footer = stringResource(R.string.ui_off_by_default_records_limited_playback_an_685dd71)) {
            SwitchRow("Record diagnostics", null, enabled) {
                enabled = it
                AppDiagnostics.setEnabled(context, it)
                refresh++
            }
        }
        // Memory and frame figures go only into the exported report (device check, 2026-12-14).
        val scope = rememberCoroutineScope()
        ServerDiagnostics(refresh)
        SettingsGroup {
            RowDo(stringResource(R.string.ui_export_report_0ddb744)) {
                scope.launch {
                    val report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AppDiagnostics.report(context) }
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "SkyWing diagnostics")
                        putExtra(Intent.EXTRA_TEXT, report)
                    }
                    context.startActivity(Intent.createChooser(send, "Share diagnostics"))
                }
            }
            RowAsk("Clear recorded data", question = "What has been recorded so far is removed from this device.", confirm = "Clear") {
                AppDiagnostics.clear()
                refresh++
            }
        }
        SmoothingTools()
    }
}

/**
 * The checks of the smoothing engine, which were under Advanced in the player's menu until 2026-12-21. The first two need
 * the engine in this app file ([smoothing]).
 */
@Composable
internal fun SmoothingTools(smoothing: Boolean = com.deepak.videolibrary.player.NativeSvpStream.available) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var lab by remember { mutableStateOf(false) }
    SettingsGroup("Smoothing") {
        if (smoothing) {
            RowDo("Re-run GPU quality check", note = status ?: "About 1 minute; keep this page open", busy = checking) {
                checking = true
                status = "Starting…"
                scope.launch {
                    status = try {
                        val text = com.deepak.videolibrary.player.GpuLabRunner.runLevels(context) { status = it }
                        GpuQualityStore.save(context, text)
                        GpuQualityStore.clearFailure(context)
                        val level = text.substringBefore('|')
                        AppDiagnostics.record(context, "native-quality", "GPU check max=$level")
                        "Done: smooths up to ${com.deepak.videolibrary.player.NativeSvpTuning.LEVEL_NAMES[(level.toIntOrNull() ?: 0).coerceIn(0, 3)]}"
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: com.deepak.videolibrary.player.CheckNotNow) {
                        e.message
                    } catch (e: Exception) {
                        "The check couldn't run. Try again."
                    } finally {
                        checking = false
                    }
                }
            }
            RowDo("GPU lab", enabled = !checking) { lab = true }
        }
        RowDo("Share GPU playback report") {
            scope.launch {
                val uri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.deepak.videolibrary.player.GpuPlaybackReport.save(context) }
                if (uri == null) {
                    android.widget.Toast.makeText(context, "Could not save the GPU report", android.widget.Toast.LENGTH_LONG).show()
                } else {
                    val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(share, "Share GPU report"))
                }
            }
        }
    }
    if (lab) GpuLabDialog(onDismiss = { lab = false })
}
