package com.deepak.videolibrary.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.deepak.videolibrary.player.CheckNotNow
import com.deepak.videolibrary.player.GpuLabRunner
import com.deepak.videolibrary.player.NativeSvpStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * One-time smoothing set-up shown after the opening animation: measures which smoothing qualities this device's GPU
 * can sustain at 60 fps and saves the answer so the check never has to run again.
 */
@Composable
internal fun FirstRunGpuCheck(
    smoothing: Boolean = NativeSvpStream.available,
    check: suspend (Context, (String) -> Unit) -> String = { context, onStatus -> GpuLabRunner.runLevels(context, onStatus) },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var needed by remember { mutableStateOf(GpuQualityStore.windowDue(context, smoothing)) }
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    if (!needed) return
    AlertDialog(
        onDismissRequest = { if (!running) needed = false },
        title = { SettingsDialogTitle("Set up smooth motion") },
        text = {
            Column {
                when {
                    result != null -> Text(
                        "Done. This device can smooth up to ${com.deepak.videolibrary.player.NativeSvpTuning.LEVEL_NAMES[result!!.substringBefore('|').toIntOrNull()?.coerceIn(0, 3) ?: 2]}. " +
                            "You can change the quality in Settings, Player.",
                    )
                    running -> Text(status.ifEmpty { "Starting…" }, style = MaterialTheme.typography.bodyMedium)
                    failed != null -> Text(failed.orEmpty())
                    else -> Text(
                        "SkyWing will test your phone's graphics chip once (about 1 minute) to find the best smoothing quality it " +
                            "can keep at 60 fps. The result is saved, so this is only needed once. Keep the app open.",
                    )
                }
            }
        },
        confirmButton = {
            when {
                result != null -> TextButton(onClick = settingsClick { needed = false }) { Text("OK") }
                running -> {}
                else -> TextButton(onClick = settingsClick {
                    running = true
                    failed = null
                    status = ""
                    scope.launch {
                        // As in Settings (SmoothingTools): it is said, and the buttons come back.
                        try {
                            val text = check(context) { status = it }
                            GpuQualityStore.save(context, text)
                            GpuQualityStore.clearFailure(context)
                            result = text
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: CheckNotNow) {
                            failed = e.message
                        } catch (e: Exception) {
                            failed = "The check couldn't run. Try again."
                        } finally {
                            running = false
                        }
                    }
                }) { Text("Start test") }
            }
        },
        dismissButton = {
            if (!running && result == null) TextButton(onClick = settingsClick { needed = false }) { Text("Later") }
        },
    )
}
