package com.deepak.videolibrary.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp

/** One line of a long-press menu: its words and what it does. */
internal class MenuAction(val label: String, val onClick: () -> Unit)

/** How many lines a long-press menu shows at once (design phase, owner 2026-12-14). */
internal const val MENU_LINES = 5

/**
 * The lines a menu shows first and the ones behind "More…": all of them when they fit in [MENU_LINES]; otherwise the
 * first four, then "More…" for the rest. [actions] are in order of use.
 */
internal fun <T> menuLines(actions: List<T>): Pair<List<T>, List<T>> =
    if (actions.size <= MENU_LINES) actions to emptyList() else actions.take(MENU_LINES - 1) to actions.drop(MENU_LINES - 1)

/**
 * Every long-press menu: at most five lines; "More…" swaps the menu to the rest, with "Back" at the top. Choosing a
 * line closes the menu, then runs it. In Cinema Glass the menu grows out of its button ([LiquidMenuPanel]); the other
 * themes keep Material's menu.
 */
@Composable
internal fun CompactMenu(expanded: Boolean, onDismiss: () -> Unit, actions: List<MenuAction>) {
    var more by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) { if (!expanded) more = false }
    val (first, rest) = menuLines(actions)
    val haptics = rememberHaptics()
    val liquid = LocalLibraryTheme.current.liquid
    // Cinema Glass folds the menu away after it closes. Meanwhile it keeps the lines it had: going back to the first
    // lines would change its size under the fold.
    var lastMore by remember { mutableStateOf(false) }
    SideEffect { if (liquid && expanded) lastMore = more }
    val showMore = if (liquid && !expanded) lastMore else more
    val dismiss = { more = false; onDismiss() }
    val lines: @Composable () -> Unit = {
        if (showMore) {
            DropdownMenuItem(
                text = { Text("Back") },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) },
                onClick = { haptics.tap(); more = false },
            )
        }
        (if (showMore) rest else first).forEach { action ->
            DropdownMenuItem(text = { Text(action.label) }, onClick = {
                haptics.tap()
                more = false
                onDismiss()
                action.onClick()
            })
        }
        if (!showMore && rest.isNotEmpty()) {
            DropdownMenuItem(
                text = { Text("More…") },
                trailingIcon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                onClick = { haptics.tap(); more = true },
            )
        }
    }
    if (liquid) LiquidMenuPanel(expanded, dismiss, lines)
    else DropdownMenu(expanded = expanded, onDismissRequest = dismiss, shape = RoundedCornerShape(16.dp)) { lines() }
}
