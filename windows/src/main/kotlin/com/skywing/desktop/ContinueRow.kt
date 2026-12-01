package com.skywing.desktop

import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalLiveInput
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The heading of the row; automation finds the row by it. */
internal const val CONTINUE_TITLE = "Continue watching"

/** How many videos Continue watching shows. */
private const val CONTINUE_MAX = 14

/**
 * The videos to show in Continue watching, newest first: half-watched ones in the library that [keep] accepts, without
 * those removed from the row ([WindowsWatchRecord.hidden]). [history] and [byPath] are keyed by lower-cased path.
 */
internal fun continueItems(
    history: Map<String, WindowsWatchRecord>,
    byPath: Map<String, WindowsMediaEntry>,
    keep: (WindowsMediaEntry) -> Boolean = { true },
): List<Pair<WindowsMediaEntry, WindowsWatchRecord>> =
    history.values.asSequence().filterNot { it.hidden }.sortedByDescending { it.updated }
        .mapNotNull { record -> byPath[record.path.lowercase()]?.takeIf(keep)?.let { it to record } }
        .take(CONTINUE_MAX).toList()

/** "1:12:05 left", for a video stopped partway. */
internal fun continueTimeLeft(record: WindowsWatchRecord): String =
    if (record.duration > record.position) formatClock(record.duration - record.position) + " left" else formatClock(record.duration)

/** The page's notice after a Remove from Continue watching (canvas board 5); its Undo puts the videos back. */
internal fun continueRemovedText(count: Int): String =
    if (count == 1) "1 video removed from Continue watching. It keeps where it stopped."
    else "$count videos removed from Continue watching. They keep where they stopped."

/** Ctrl and Shift while a card is pressed; a click reads them once (Enter has none). */
private class PressKeys {
    var ctrl = false
    var shift = false
}

/** The row's videos as last composed, to tell which ones a change put back. */
private class KnownOrder(var order: List<String>)

/**
 * Continue watching on Home and Videos (owner, 2026-11-29): one row of cards, with ‹ › at the right of its heading when
 * the row is wider than the page. Each arrow moves by the cards in view (at once with Windows' Animation effects off);
 * the one at an end is off. A card opens with [onOpen]; its menu (right click, the menu key) is the page's video [menu],
 * then Remove from Continue watching. A hold or Ctrl+Space picks the card and starts this row's selection.
 *
 * Selecting several (owner, 2026-11-30, canvas board 5): Ctrl+click ticks a card, Shift+click the cards between, and
 * while selecting a click ticks. The heading becomes the selection bar: ✕, "N selected · in Continue watching", Select
 * all (every video in the row, also those past the arrows) and Remove from Continue watching. [picks] is the row's
 * own, never the grid's; the page keeps it so that Esc and the back button stop selecting ([shellBack]).
 */
@Composable
internal fun ContinueRow(
    items: List<Pair<WindowsMediaEntry, WindowsWatchRecord>>,
    cardWidth: Dp,
    onOpen: (WindowsMediaEntry, WindowsWatchRecord) -> Unit,
    /** The page's video menu for [entry]. */
    menu: (entry: WindowsMediaEntry) -> List<MenuAction>,
    /** Takes these videos out of the row, in the row's order: the menu's Remove or the selection bar's. */
    onRemove: (List<WindowsMediaEntry>) -> Unit,
    modifier: Modifier = Modifier,
    gap: Dp = 12.dp,
    aspect: Float = CardAspect.SCENE,
    detail: (WindowsWatchRecord) -> String = ::continueTimeLeft,
    /** The heading; the page's own style. */
    title: @Composable (Modifier) -> Unit = { SectionLabel(CONTINUE_TITLE, it) },
    /** Buttons after the arrows (Home's See all). */
    actions: @Composable () -> Unit = {},
    state: LazyListState = rememberLazyListState(),
    picks: SelectionState = remember { SelectionState() },
) {
    val theme = LocalSkyTheme.current
    val input = LocalLiveInput.current
    val scope = rememberCoroutineScope()
    val animate = LocalAnimationEffects.current
    // Each card and gap is rounded to whole pixels, so a card that fits can end a few pixels past the edge.
    val slack = with(LocalDensity.current) { 4.dp.roundToPx() }
    fun move(forward: Boolean) {
        val info = state.layoutInfo
        val visible = info.visibleItemsInfo
        if (visible.isEmpty()) return
        val start = info.viewportStartOffset - slack
        val end = info.viewportEndOffset + slack
        // The cards wholly in view. Forward, the first card cut off at the right edge (or the next one) starts the page;
        // back, the page before the first whole card. A card part-scrolled off at the left never counts as a page.
        val whole = visible.filter { it.offset >= start && it.offset + it.size <= end }
        val target = if (forward) {
            visible.firstOrNull { it.offset + it.size > end }?.index ?: (visible.last().index + 1)
        } else {
            (whole.firstOrNull() ?: visible.first()).index - whole.size.coerceAtLeast(1)
        }.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        scope.launch { if (animate) state.animateScrollToItem(target) else state.scrollToItem(target) }
    }

    val press = remember { PressKeys() }
    var anchor by remember { mutableStateOf<String?>(null) }
    val order = items.map { it.first.path }
    // The row keeps its place by the first card in view, so a video put back before it (Undo) would come back out of
    // sight, to the left: the row moves to it. Read here, before the row measures the new list.
    val known = remember { KnownOrder(order) }
    if (known.order != order) {
        val first = known.order.getOrNull(state.firstVisibleItemIndex)?.let(order::indexOf) ?: -1
        order.withIndex().firstOrNull { (at, path) -> path !in known.order && (first < 0 || at < first) }
            ?.let { state.requestScrollToItem(it.index) }
        known.order = order
    }
    // Videos that leave the row (Remove in a card's menu) leave the selection too; with none left it ends.
    LaunchedEffect(order) {
        val kept = picks.paths.filterTo(HashSet()) { it in order }
        if (picks.active && kept.size != picks.paths.size) if (kept.isEmpty()) picks.clear() else picks.set(kept)
    }
    /** A click on a card: Ctrl ticks it, Shift ticks the cards from the last one clicked, and while selecting it ticks. */
    fun click(entry: WindowsMediaEntry, record: WindowsWatchRecord) {
        val ctrl = press.ctrl
        val shift = press.shift
        press.ctrl = false
        press.shift = false
        val from = anchor?.let(order::indexOf) ?: -1
        val at = order.indexOf(entry.path)
        when {
            shift && from >= 0 && at >= 0 ->
                picks.set((if (ctrl) picks.paths else emptySet()) + order.subList(minOf(from, at), maxOf(from, at) + 1))
            ctrl || shift || picks.active -> {
                picks.toggle(entry.path)
                anchor = entry.path
            }
            else -> {
                anchor = entry.path
                onOpen(entry, record)
            }
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (picks.active) {
            val chosen = items.map { it.first }.filter { it.path in picks.paths }
            ToolbarLine(
                Modifier.heightIn(min = 44.dp),
                lead = {
                    SkyIconButton(SkyIcon.Close, "Stop selecting", { picks.clear() })
                    Text(
                        "${chosen.size} selected", color = theme.ink, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                    )
                    Text(
                        "in $CONTINUE_TITLE", color = theme.muted, style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                // An icon (small batch polish, owner: "Icons only"), there only while something in the row isn't picked.
                optional = listOfNotNull(
                    BarButton(MenuAction("Select all (${items.size})", SkyIcon.SelectAll) { picks.set(order.toSet()) }, iconOnly = true)
                        .takeIf { selectAllShown(chosen.size, items.size) },
                ),
                // A small icon, its name in the tooltip (owner's picture review, 2026-11-30: the wide button was too big).
                primary = {
                    SkyIconButton(
                        SkyIcon.RemoveCircle, "Remove from Continue watching", { onRemove(chosen); picks.clear() },
                        enabled = chosen.isNotEmpty(),
                    )
                },
            )
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                title(Modifier.weight(1f))
                if (state.canScrollBackward || state.canScrollForward) {
                    SkyIconButton(SkyIcon.ChevronLeft, "Earlier in Continue watching", { move(false) }, enabled = state.canScrollBackward)
                    SkyIconButton(SkyIcon.ChevronRight, "More in Continue watching", { move(true) }, enabled = state.canScrollForward)
                }
                actions()
            }
        }
        LazyRow(
            state = state,
            horizontalArrangement = Arrangement.spacedBy(gap),
            // Ctrl and Shift come with the press, so they hold for a click whichever window has the keyboard. They are
            // forgotten once the press ends (after the click read them), so a right click, a hold or a drag off the card
            // leaves nothing for a later Enter.
            modifier = Modifier.fingerScroll(state, Orientation.Horizontal).pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) {
                            press.ctrl = event.keyboardModifiers.isCtrlPressed
                            press.shift = event.keyboardModifiers.isShiftPressed
                            do {
                                val later = awaitPointerEvent(PointerEventPass.Final)
                            } while (later.changes.any { it.pressed })
                            press.ctrl = false
                            press.shift = false
                        }
                    }
                }
            },
        ) {
            items(items, key = { "continue:" + it.first.path.lowercase() }) { (entry, record) ->
                var open by remember { mutableStateOf(false) }
                val options = {
                    menu(entry) +
                        MenuAction("Remove from Continue watching", SkyIcon.Close, dividerBefore = true) { onRemove(listOf(entry)) }
                }
                val pick = { picks.toggle(entry.path); anchor = entry.path }
                val echo = remember { HoldEcho() }
                // A hold picks the card; a right click opens its menu, unless Windows made it from a finger hold
                // ([cardPress]). The menu always has Remove.
                fun press(rightClick: Boolean) {
                    if (!echo.take(rightClick, nowMs())) return
                    when (cardPress(rightClick, input() == InputMode.Touch, picks.active, canSelect = true, hasMenu = true)) {
                        CardPress.SELECT -> pick()
                        CardPress.MENU -> open = true
                        CardPress.NONE -> Unit
                    }
                }
                Box {
                    VideoCard(
                        entry = entry,
                        progress = if (record.duration > 0) (record.position / record.duration).toFloat().coerceIn(0f, 1f) else null,
                        selected = if (picks.active) entry.path in picks.paths else null,
                        detail = detail(record),
                        aspect = aspect,
                        onClick = { click(entry, record) },
                        onLongClick = { press(false) },
                        onRightClick = { press(true) },
                        modifier = Modifier.width(cardWidth).cardKeys(options, pick) { open = true },
                    )
                    SkyMenu(open, { open = false }, if (open) options() else emptyList())
                }
            }
        }
    }
}
