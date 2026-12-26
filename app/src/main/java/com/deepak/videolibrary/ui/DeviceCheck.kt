package com.deepak.videolibrary.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.deepak.videolibrary.player.CheckNotNow
import com.deepak.videolibrary.player.GpuLabRunner
import com.deepak.videolibrary.player.NativeSvpTuning
import com.deepak.videolibrary.player.SmoothingState
import com.deepak.videolibrary.player.SmoothingWatch
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * What the row says when no check is running: the last [answer] of the check ([GpuQualityStore]), the day it is from,
 * and what it means on a device that starts at the level [start] where nobody picked a size. The check opens the
 * engine for a short time, without a film, so a size above [start] is no promise: the device can get too warm for it.
 */
internal fun deviceCheckWords(answer: String?, checkedOn: String?, start: Int): String {
    if (answer == null) return "Not checked yet. It takes about a minute."
    val names = NativeSvpTuning.LEVEL_NAMES
    val level = SmoothingWatch.allowedByCheck(answer)
    val words = when {
        level == 0 -> "${names[1]} was too much for this device, so it works in ${names[0]}."
        level <= start -> "this device kept up with ${names[level]}."
        else -> "this device kept up with ${names[start]}, and for a short time with ${names[level]}. " +
            "You can pick that yourself, but the device can get too warm for it."
    }
    return if (checkedOn == null) words.replaceFirstChar { it.uppercase() } else "Checked on $checkedOn: $words"
}

/** What it says while a check runs, from the check's newest [line]; a line that names no size changes nothing of what it said [before]. */
internal fun deviceCheckProgress(line: String, before: String): String {
    val size = Regex("^testing (\\S+)").find(line)?.groupValues?.get(1)
    return if (size != null) "Trying $size… Keep this page open." else before.ifEmpty { "Starting… Keep this page open." }
}

/**
 * Checks how large a picture this device can smooth. It stands with the smoothing's size and power, because its answer
 * decides which sizes can be picked there ([onChecked]), and it runs only when somebody taps it.
 */
@Composable
internal fun DeviceCheckRow(
    onChecked: () -> Unit,
    check: suspend (Context, (String) -> Unit) -> String = { context, onStatus -> GpuLabRunner.runLevels(context, onStatus) },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun lastAnswer() = deviceCheckWords(
        GpuQualityStore.read(context), GpuQualityStore.checkedAt(context)?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) },
        SmoothingState.startSize(context),
    )
    var running by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf(lastAnswer()) }
    RowDo("Check what this device can do", note = said, busy = running) {
        running = true
        said = deviceCheckProgress("", before = "")
        scope.launch {
            said = try {
                val answer = check(context) { said = deviceCheckProgress(it, said) }
                GpuQualityStore.save(context, answer)
                GpuQualityStore.clearFailure(context)
                AppDiagnostics.record(context, "native-quality", "GPU check max=${answer.substringBefore('|')}")
                onChecked()
                lastAnswer()
            } catch (e: CancellationException) {
                throw e
            } catch (e: CheckNotNow) {
                e.message
            } catch (e: Exception) {
                "The check couldn't run. Try again."
            } finally {
                running = false
            }
        }
    }
}
