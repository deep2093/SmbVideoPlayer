package com.skywing.desktop

import com.skywing.desktop.ui.theme.SkyRadius
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.awt.event.KeyEvent

/**
 * The player's keys, as the window's key dispatcher reads them (Main.kt) and Settings › Keyboard shortcuts lists them.
 * [keyCodes] are AWT key codes; [keys] is how the page writes them ("or" is a word, the rest are keys).
 */
internal enum class PlayerKey(val keyCodes: Set<Int>, val keys: List<String>, val what: String) {
    PLAY_PAUSE(setOf(KeyEvent.VK_SPACE, KeyEvent.VK_K), listOf("Space", "or", "K"), "Play or pause"),
    BACK(setOf(KeyEvent.VK_LEFT), listOf("←"), "Back 5 s"),
    FORWARD(setOf(KeyEvent.VK_RIGHT), listOf("→"), "Forward 10 s"),
    VOLUME_UP(setOf(KeyEvent.VK_UP), listOf("↑"), "Volume up"),
    VOLUME_DOWN(setOf(KeyEvent.VK_DOWN), listOf("↓"), "Volume down"),
    MUTE(setOf(KeyEvent.VK_M), listOf("M"), "Mute"),
    FULLSCREEN(setOf(KeyEvent.VK_F), listOf("F"), "Full screen"),
    STOP(setOf(KeyEvent.VK_S), listOf("S"), "Stop"),
}

/** The player key an AWT [keyCode] is, or null. */
internal fun playerKeyFor(keyCode: Int): PlayerKey? = PlayerKey.entries.firstOrNull { keyCode in it.keyCodes }

/** One line of the shortcuts page: the [keys] (with plain words such as "or" between them) and what they do. */
internal data class Shortcut(val keys: List<String>, val what: String)

internal data class ShortcutGroup(val name: String, val rows: List<Shortcut>)

/** Words written between keys, not drawn as keys. */
private val PLAIN_WORDS = setOf("or", "/", "to", "then")

/** Every key SkyWing answers to, in groups (board 9). The Player group is made from [PlayerKey]. */
internal val SHORTCUT_GROUPS: List<ShortcutGroup> = listOf(
    ShortcutGroup(
        "Everywhere",
        listOf(
            Shortcut(listOf("Alt+←"), "Go back"),
            Shortcut(listOf("Esc"), "Clear the search first, then go back"),
            Shortcut(listOf("Ctrl+F"), "Search this page (in Settings: search settings)"),
            Shortcut(listOf("Ctrl+Shift+F12"), "Show or hide the performance numbers"),
        ),
    ),
    ShortcutGroup(
        "Cards: videos, folders, actors",
        listOf(
            Shortcut(listOf("←", "↑", "→", "↓"), "Move between cards"),
            Shortcut(listOf("Enter"), "Open or play"),
            Shortcut(listOf("A", "to", "Z"), "Jump to a name (letters and digits)"),
            Shortcut(listOf("Ctrl+Space"), "Pick or unpick a card"),
            Shortcut(listOf("Ctrl+click", "or", "Shift+click"), "Pick several"),
            Shortcut(listOf("F2"), "Rename"),
            Shortcut(listOf("Alt+Enter"), "Details"),
            Shortcut(listOf("Del"), "Delete"),
            Shortcut(listOf("Shift+F10", "or", "Menu"), "Open the card's menu"),
            Shortcut(listOf("Ctrl+=", "/", "Ctrl+-"), "Bigger or smaller cards"),
            Shortcut(listOf("Ctrl+0"), "Cards back to Medium"),
        ),
    ),
    ShortcutGroup("Player", PlayerKey.entries.map { Shortcut(it.keys, it.what) } + Shortcut(listOf("Esc"), "Leave full screen")),
    ShortcutGroup(
        "Review window",
        listOf(
            Shortcut(listOf("1", "to", "9"), "Use this person"),
            Shortcut(listOf("S"), "Skip this folder"),
            Shortcut(listOf("Esc"), "Close"),
        ),
    ),
    ShortcutGroup("Change picture window", listOf(Shortcut(listOf("Ctrl+V"), "Paste a picture"))),
)

/**
 * The groups and rows that match [query]: a group whose name has every typed word keeps all its rows; otherwise a row
 * is kept when its keys and what it does have every word. A blank query keeps everything.
 */
internal fun filterShortcuts(query: String): List<ShortcutGroup> {
    val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return SHORTCUT_GROUPS
    fun has(text: String) = text.lowercase().let { t -> words.all { it in t } }
    return SHORTCUT_GROUPS.mapNotNull { group ->
        if (has(group.name)) group
        else group.rows.filter { has(it.keys.joinToString(" ") + " " + it.what) }.takeIf { it.isNotEmpty() }?.let { ShortcutGroup(group.name, it) }
    }
}

/** The groups that go in the second column when there are two (board 9). */
private val RIGHT_COLUMN = setOf("Player", "Review window", "Change picture window")

/**
 * Settings › Keyboard shortcuts: a filter, then every group, in two columns where each has room (a page 760 dp wide,
 * from a 1440 dp window with the Settings list beside it) and in one below that.
 */
@Composable
internal fun ShortcutsPage() {
    val theme = LocalSkyTheme.current
    var filter by remember { mutableStateOf("") }
    val box = remember { SearchBox() }
    SettingAnchor("keyboard-shortcuts") {
        // The filter is a search icon that slides open, like every page's search (owner, 2026-12-01).
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("The Player keys come from the same list the player uses, so they always match.", color = theme.muted,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            SearchButton(box, filter, { filter = it }, "Filter shortcuts")
        }
    }
    val shown = filterShortcuts(filter)
    if (shown.isEmpty()) {
        Text("No shortcuts match", color = theme.muted, style = MaterialTheme.typography.bodyMedium)
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 760.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                listOf(shown.filterNot { it.name in RIGHT_COLUMN }, shown.filter { it.name in RIGHT_COLUMN }).forEach { column ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) { column.forEach { ShortcutPanel(it) } }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) { shown.forEach { ShortcutPanel(it) } }
        }
    }
}

/** One group: its name, then each row with its keys at the left and what they do. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortcutPanel(group: ShortcutGroup) {
    val c = LocalSkyTheme.current.colors
    Column(Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(group.name, color = c.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        group.rows.forEach { row ->
            // One line for a screen reader: the keys, then what they do.
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(Modifier.width(150.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.keys.forEach { key ->
                        if (key in PLAIN_WORDS) {
                            Text(key, color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.CenterVertically))
                        } else {
                            KeyCap(key)
                        }
                    }
                }
                Text(row.what, color = c.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** A key, drawn as a small key cap. */
@Composable
private fun KeyCap(key: String) {
    val c = LocalSkyTheme.current.colors
    val shape = RoundedCornerShape(SkyRadius.control)
    Text(
        key, color = c.text, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.clip(shape).background(c.layer3).border(1.dp, c.stroke, shape).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
