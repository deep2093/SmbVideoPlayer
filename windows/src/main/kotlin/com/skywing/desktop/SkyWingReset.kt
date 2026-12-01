package com.skywing.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.skywing.desktop.artwork.ArtworkRepository
import com.skywing.desktop.artwork.PortraitLookup
import com.skywing.desktop.ui.theme.SkyRadius
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.prefs.Preferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reset SkyWing (owner, 2026-12-01): "Reset pictures" removes every cover, portrait, chosen photo and thumbnail and
 * keeps the rest; "Reset everything" leaves SkyWing as a new install. Video files, PC folders and network drives are
 * never touched, nor are Windows' own mapped drives and saved Windows passwords.
 *
 * Everything is deleted at the next start, before anything opens its data: Reset everything marks it ([markPending]),
 * closes, and starts SkyWing again, which waits for the old one to be gone ([awaitPrevious]) and then deletes
 * ([finishPending]). Nothing still running can write a file back, and a restart that fails is finished by the next
 * start by hand.
 */
internal object SkyWingReset {
    /** What a full reset deletes in the data folder. `browser` (a 352 MB download, not the user's data) stays. */
    private val DATA = listOf("artwork", "library", "motion-scripts", "playback-logs")
    private const val PENDING = "reset-pending"
    private const val RETRIES = 5

    /** The SkyWing a restart replaces, so the new one waits for it to close first. */
    const val PREVIOUS_PID = "SKYWING_RESET_PREVIOUS_PID"

    /** `%LOCALAPPDATA%\SkyWing`. */
    fun dataRoot(): File = File(SingleInstance.dataFolder(), "SkyWing")

    /** Every setting SkyWing keeps (appearance, artwork and its StashDB key, folders, shares, playback, history...). */
    fun preferences(): Preferences = Preferences.userRoot().node("com/skywing/desktop")

    /** Reset pictures: stops a lookup, then removes every artwork row with its images and every thumbnail. */
    suspend fun pictures(art: ArtworkRepository, portraits: PortraitLookup) {
        // Waits for the lookup to end, so no portrait it was saving comes back after the reset.
        portraits.stop()
        art.clearAll()
        withContext(Dispatchers.IO) { ThumbnailStore.clearCache() }
    }

    /** Reset everything, part one: the next start deletes. */
    fun markPending(root: File = dataRoot()) {
        root.mkdirs()
        File(root, PENDING).writeText("")
    }

    /** Waits (up to 15 s) for the SkyWing that restarted this one to close, so none of its files are still open. */
    fun awaitPrevious(pid: String?) {
        val previous = pid?.toLongOrNull() ?: return
        ProcessHandle.of(previous).ifPresent { runCatching { it.onExit().get(15, TimeUnit.SECONDS) } }
    }

    /** At start: deletes everything when a reset was asked for. True when it did. */
    fun finishPending(root: File = dataRoot(), prefs: Preferences = preferences()): Boolean {
        val marker = File(root, PENDING)
        if (!marker.isFile) return false
        var left = everything(root, prefs)
        // The SkyWing that asked may still be letting go of a file: a few more tries, a second apart.
        repeat(RETRIES) {
            if (left.isEmpty()) return@repeat
            Thread.sleep(1_000)
            left = everything(root, prefs)
        }
        if (left.isNotEmpty()) System.err.println("Reset SkyWing could not delete: " + left.joinToString())
        // Asked once: what couldn't go is reported, not tried again on every start.
        marker.delete()
        return true
    }

    /** Deletes every setting and the data folders, keeping `browser`. Returns what couldn't be deleted. */
    fun everything(root: File, prefs: Preferences): List<String> {
        val left = mutableListOf<String>()
        runCatching {
            // A node removed by an earlier try says it no longer exists.
            if (prefs.nodeExists("")) {
                val parent = prefs.parent()
                prefs.removeNode()
                parent?.flush()
            }
        }.onFailure { left += "settings" }
        DATA.forEach { name ->
            val folder = File(root, name)
            if (folder.exists() && !folder.deleteRecursively()) left += name
        }
        return left
    }

    /**
     * What starts SkyWing again: the program running now, without the video it may have opened with. Never a plain
     * java.exe (a development run), which would need its whole command line; that run just closes.
     */
    fun relaunchCommand(command: String?): List<String>? {
        val path = command?.takeIf { it.isNotBlank() } ?: return null
        val name = File(path).name.lowercase(Locale.ROOT)
        return if (name == "java.exe" || name == "javaw.exe") null else listOf(path)
    }

    /** Reset everything, part two, as SkyWing closes: starts it again. Does nothing when it can't. */
    fun relaunch() {
        val command = relaunchCommand(ProcessHandle.current().info().command().orElse(null)) ?: return
        runCatching {
            ProcessBuilder(command).apply { environment()[PREVIOUS_PID] = ProcessHandle.current().pid().toString() }.start()
        }
    }
}

private const val PICTURES = "pictures"
private const val EVERYTHING = "everything"

/**
 * The Reset SkyWing popup (owner, 2026-12-01: two choices in short, easy words). Nothing is picked at first, so Reset
 * waits for a choice; Esc, a click outside and Cancel do nothing.
 */
@Composable
internal fun ResetDialog(onDismiss: () -> Unit, onPictures: () -> Unit, onEverything: () -> Unit) {
    val theme = LocalSkyTheme.current
    var choice by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = theme.menu,
        titleContentColor = theme.ink,
        textContentColor = theme.ink,
        title = { Text("Reset SkyWing") },
        text = {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ResetChoice(
                    "Reset pictures",
                    "Removes all covers, portraits, photos you added and thumbnails. Your videos, folders, history and settings stay.",
                    choice == PICTURES,
                ) { choice = PICTURES }
                ResetChoice(
                    "Reset everything",
                    "Removes everything SkyWing saved (library, pictures, watch history, settings, StashDB key and network drives). " +
                        "SkyWing restarts and you set it up from the start.",
                    choice == EVERYTHING,
                ) { choice = EVERYTHING }
                Text("Your video files are never touched. This can't be undone.", color = theme.muted, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { SkyButton("Reset", { if (choice == EVERYTHING) onEverything() else onPictures() }, enabled = choice != null) },
        dismissButton = { SkyButton("Cancel", onDismiss, primary = false) },
    )
}

/** One choice: a round mark, its name and what it does. */
@Composable
private fun ResetChoice(title: String, text: String, selected: Boolean, onSelect: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (selected) c.accentSubtle else Color.Transparent)
            .border(1.dp, if (selected) c.accent else c.stroke, shape)
            .selectable(selected, onClick = onSelect, role = Role.RadioButton)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.padding(top = 2.dp).size(18.dp).border(2.dp, if (selected) c.accent else c.textSecondary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(c.accent))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = c.text, style = MaterialTheme.typography.bodyMedium)
            Text(text, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}
