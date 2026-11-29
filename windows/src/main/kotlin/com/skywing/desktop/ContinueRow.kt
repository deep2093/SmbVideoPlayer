package com.skywing.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/**
 * Continue watching on Home and Videos (owner, 2026-11-29): one row of cards, with ‹ › at the right of its heading when
 * the row is wider than the page. Each arrow moves by the cards in view (at once with Windows' Animation effects off);
 * the one at an end is off. A card opens with [onOpen]; its menu (right click, hold, the menu key) is the page's video
 * [menu] and then Remove from Continue watching.
 */
@Composable
internal fun ContinueRow(
    items: List<Pair<WindowsMediaEntry, WindowsWatchRecord>>,
    cardWidth: Dp,
    onOpen: (WindowsMediaEntry, WindowsWatchRecord) -> Unit,
    menu: (WindowsMediaEntry) -> List<MenuAction>,
    onRemove: (WindowsMediaEntry) -> Unit,
    modifier: Modifier = Modifier,
    gap: Dp = 12.dp,
    aspect: Float = CardAspect.SCENE,
    detail: (WindowsWatchRecord) -> String = ::continueTimeLeft,
    /** The heading; the page's own style. */
    title: @Composable (Modifier) -> Unit = { SectionLabel(CONTINUE_TITLE, it) },
    /** Buttons after the arrows (Home's See all). */
    actions: @Composable () -> Unit = {},
) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val animate = LocalAnimationEffects.current
    fun move(forward: Boolean) {
        val info = state.layoutInfo
        // The cards wholly in view; a part-shown one at the edge comes first after the move.
        val inView = info.visibleItemsInfo.count { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
            .coerceAtLeast(1)
        val target = (state.firstVisibleItemIndex + if (forward) inView else -inView).coerceIn(0, (items.size - 1).coerceAtLeast(0))
        scope.launch { if (animate) state.animateScrollToItem(target) else state.scrollToItem(target) }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            title(Modifier.weight(1f))
            if (state.canScrollBackward || state.canScrollForward) {
                SkyIconButton(SkyIcon.ChevronLeft, "Earlier in Continue watching", { move(false) }, enabled = state.canScrollBackward)
                SkyIconButton(SkyIcon.ChevronRight, "More in Continue watching", { move(true) }, enabled = state.canScrollForward)
            }
            actions()
        }
        LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(gap)) {
            items(items, key = { "continue:" + it.first.path.lowercase() }) { (entry, record) ->
                var open by remember { mutableStateOf(false) }
                val options = {
                    menu(entry) + MenuAction("Remove from Continue watching", SkyIcon.Close, dividerBefore = true) { onRemove(entry) }
                }
                Box {
                    VideoCard(
                        entry = entry,
                        progress = if (record.duration > 0) (record.position / record.duration).toFloat().coerceIn(0f, 1f) else null,
                        detail = detail(record),
                        aspect = aspect,
                        onClick = { onOpen(entry, record) },
                        onLongClick = { open = true },
                        modifier = Modifier.width(cardWidth).cardKeys(options) { open = true },
                    )
                    SkyMenu(open, { open = false }, if (open) options() else emptyList())
                }
            }
        }
    }
}
