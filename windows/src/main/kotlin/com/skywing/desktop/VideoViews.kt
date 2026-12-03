package com.skywing.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import com.skywing.desktop.ui.adaptive.Adaptive
import com.skywing.desktop.ui.adaptive.AutoColumns
import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import com.skywing.desktop.ui.adaptive.LocalLiveInput
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import com.skywing.desktop.ui.theme.SkyRadius
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.platform.LocalFocusManager

/** The page of the Videos section, for its grid size and card shape. */
internal const val VIDEOS_PAGE = "videos"

/** One card or line in a folder page grid. */
internal sealed interface Tile {
    val key: String
    val title: String
}

/**
 * A folder card. [selected] is null when this page is not selecting; [menu] opens on hold or right click. An [actor] card
 * shows a photo or [initials], the name in a serif font, and a [dot] when it has new videos.
 */
internal data class FolderTile(
    override val key: String,
    override val title: String,
    val detail: String,
    /** The folder's cover key in the artwork store (null: the first video's thumbnail). */
    val coverKey: String?,
    /** The videos the cover may be made from. */
    val coverVideos: List<WindowsMediaEntry>,
    val onOpen: () -> Unit,
    /** Built when the menu opens or a card key arrives, never for every card on every composition. */
    val menu: () -> List<MenuAction> = { emptyList() },
    val selected: Boolean? = null,
    val onSelect: (() -> Unit)? = null,
    val actor: Boolean = false,
    val dot: Boolean = false,
    val initials: String? = null,
    /** The key the picture moves under into the actor page's header ([actorPhotoKey]); null where it does not move. */
    val photoKey: String? = null,
) : Tile

/** A video card; clicking plays it with [queue]. */
internal data class VideoTile(
    override val key: String,
    val entry: WindowsMediaEntry,
    val queue: List<WindowsMediaEntry>,
    /** Built when the menu opens or a card key arrives, never for every card on every composition. */
    val menu: () -> List<MenuAction> = { emptyList() },
    val selected: Boolean? = null,
    val onSelect: (() -> Unit)? = null,
    /** What a click or Enter does when the card is not selecting; null plays the video with [queue]. */
    val open: (() -> Unit)? = null,
    /** The length, watched tick and "New" tag on its picture (the actor page); null shows none of them. */
    val badges: VideoBadges? = null,
) : Tile {
    override val title: String get() = entry.file.name
}

/** What a video card shows on its picture besides the progress bar: its length when known, a tick when watched, and "New". */
internal data class VideoBadges(val length: Double? = null, val watched: Boolean = false, val new: Boolean = false)

/** A heading across the whole grid ("Folders", "Videos"). */
internal data class LabelTile(override val key: String, override val title: String) : Tile

/** The tile key of an actor's card, for [HubState.focusTile]. */
internal fun actorFocusKey(identity: String): String = "group:" + identity

/** The tile key of a video's card, for [HubState.focusTile]. */
internal fun videoFocusKey(file: File): String = "file:" + file.path.lowercase(Locale.ROOT)

/** Whether the card at [index] needs a scroll to be seen: it is not among the [visible] ones (spec 5.5). */
internal fun scrollNeeded(index: Int, visible: List<Int>): Boolean = index !in visible

/** The first of [titles] that starts with [typed], ignoring case; null when none does or nothing was typed. */
internal fun typeToJump(titles: List<String>, typed: String): Int? =
    if (typed.isEmpty()) null else titles.indexOfFirst { it.startsWith(typed, ignoreCase = true) }.takeIf { it >= 0 }

/** How long type-to-jump keeps what was typed: after a second without a key it starts again. */
internal const val TYPE_RESET_MS = 1000L

/** What type-to-jump looks for once [char] is typed at [now], when [typed] was last typed to at [lastAt]. */
internal fun typedText(typed: String, lastAt: Long, char: Char, now: Long): String =
    if (now - lastAt > TYPE_RESET_MS) char.toString() else typed + char

private val LETTER_KEYS = listOf(
    Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
    Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
)
private val DIGIT_KEYS = listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)

/** The letter or digit a key types, for type-to-jump; null for any other key, and with Ctrl, Alt or the Windows key held. */
private fun typedChar(event: KeyEvent): Char? {
    if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return null
    val code = event.utf16CodePoint
    if (code in 1..0xFFFE && Character.isLetterOrDigit(code)) return code.toChar()
    LETTER_KEYS.indexOf(event.key).takeIf { it >= 0 }?.let { return 'a' + it }
    DIGIT_KEYS.indexOf(event.key).takeIf { it >= 0 }?.let { return '0' + it }
    return null
}

/** What type-to-jump has typed so far on one grid, and when, and the jump it is making. */
private class TypeAhead {
    var text = ""
    var at = 0L
    var jump: Job? = null
}

/** Whether a grid still has to take the focus it takes when it first shows (the focusOnStart of [TileGrid]). */
private class StartFocus(var pending: Boolean)

/**
 * The control of a page that has the keyboard focus, so the page can give the focus back when that control goes while
 * it has it: its card or row is no longer shown, or it turns off (spec 5.10: focus is always visible). However late
 * that happens, it is seen while the page is composed without the control, before the control gives the focus up.
 * Focus that moves on purpose (Tab, a field, a menu, a dialog) leaves the control first, so it is left alone.
 */
internal class FocusComeback {
    private var focused: Any? = null
    private var gone = false

    /** Each new value gives the focus to the first card in view of the page's grid ([TileGrid]). */
    val refocus = mutableIntStateOf(0)

    /** The focus of the control [key], from its onFocusChanged. */
    fun focus(key: Any, hasFocus: Boolean) {
        if (hasFocus) focused = key else if (focused == key) focused = null
    }

    /** While composing: the focused control goes when [goes] is true of its key. */
    fun goneIf(goes: (Any) -> Boolean) {
        val key = focused ?: return
        if (!goes(key)) return
        focused = null
        gone = true
    }

    /** Once that composition is applied (a SideEffect): the grid takes the focus if the control went. */
    fun applied() {
        if (!gone) return
        gone = false
        refocus.intValue++
    }
}

/** A grid card's key, as [FocusComeback] knows it. */
private data class CardFocus(val key: String)

/** How many frames a card that is coming into view is waited for before focus is given up. */
internal const val FOCUS_TRIES = 5

/**
 * Whether [requester]'s card took the keyboard focus. requestFocus says false when the card can't take it yet (a new
 * actor's first card, on a slow PC), and throws when no card has the requester: then the grid tries again next frame.
 */
internal fun tookFocus(requester: FocusRequester): Boolean = runCatching { requester.requestFocus() }.getOrDefault(false)

/** Where an arrow key moves the focus (spec 5.10: arrows move between cards); null for other keys and with a modifier held. */
private fun arrowDirection(event: KeyEvent): FocusDirection? {
    if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed || event.isShiftPressed || event.isMetaPressed) return null
    return when (event.key) {
        Key.DirectionUp -> FocusDirection.Up
        Key.DirectionDown -> FocusDirection.Down
        Key.DirectionLeft -> FocusDirection.Left
        Key.DirectionRight -> FocusDirection.Right
        else -> null
    }
}

/**
 * The two places focus passes through for a moment when Tab leaves a one-Tab-stop area: [before] its content for
 * Shift+Tab, [after] it for Tab. Only the one in use can take focus, and only while Tab leaves.
 */
private class TabExits {
    val before = FocusRequester()
    val after = FocusRequester()
    var open = 0

    /** Moves the focus out of the area, backwards with [back]; false when the exit is not there yet. */
    fun leave(back: Boolean, focus: FocusManager): Boolean {
        open = if (back) -1 else 1
        try {
            if (runCatching { (if (back) before else after).requestFocus() }.isFailure) return false
            // Nothing past the area (it is all there is): come back into it.
            if (!focus.moveFocus(if (back) FocusDirection.Previous else FocusDirection.Next)) {
                focus.moveFocus(if (back) FocusDirection.Next else FocusDirection.Previous)
            }
            return true
        } finally {
            open = 0
        }
    }
}

@Composable
private fun TabExit(requester: FocusRequester, open: () -> Boolean) {
    Box(Modifier.focusRequester(requester).focusProperties { canFocus = open() }.focusTarget())
}

/** Tab and Shift+Tab leave the area at once through [exits]; the arrows move to the nearest control that way. */
private fun Modifier.oneTabStop(exits: TabExits, focus: FocusManager): Modifier =
    onPreviewKeyEvent { event ->
        event.type == KeyEventType.KeyDown && event.key == Key.Tab && !event.isCtrlPressed && !event.isAltPressed &&
            exits.leave(event.isShiftPressed, focus)
    }.onKeyEvent { event -> arrowDirection(event)?.let { focus.moveFocus(it) } ?: false }

/**
 * [content] as one Tab stop (spec 5.10: the grid, the actor list and the sort bar are one Tab stop each): Tab and
 * Shift+Tab leave it at once, and the arrows move between the controls in it. Keys a control uses itself (a text
 * field's arrows) stay with it.
 */
@Composable
internal fun OneTabStop(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val exits = remember { TabExits() }
    Box(modifier.oneTabStop(exits, LocalFocusManager.current)) {
        TabExit(exits.before) { exits.open < 0 }
        content()
        TabExit(exits.after) { exits.open > 0 }
    }
}

/**
 * The grid every folder page uses: folders and videos scroll top to bottom together, with the scroll bar (and its
 * letter bubble when [letters] is on) at the right edge and the total at the end.
 */
@Composable
internal fun TileGrid(
    tiles: List<Tile>,
    state: LazyGridState,
    organizer: Organizer,
    page: String,
    history: Map<String, WindowsWatchRecord>,
    onPlay: (File, List<File>) -> Unit,
    modifier: Modifier = Modifier,
    emptyText: String? = null,
    /** A button under [emptyText] ("Clear search"). */
    emptyAction: MenuAction? = null,
    footer: String? = null,
    letters: Boolean = true,
    /** The letters are for the actor cards only, and only when they fill more than about two screens. */
    lettersOnlyForActors: Boolean = false,
    /**
     * The key of the card to give the keyboard focus to ([HubState.focusTile]). It scrolls only when that card is out of
     * view; [onFocused] is called once it is done, and also when no card has that key (focus then stays where it is).
     */
    focusKey: String? = null,
    onFocused: () -> Unit = {},
    /**
     * The grid takes the focus when it first shows (an actor page that opens: the card that had it is gone), on its first
     * card fully in view, without a scroll. A [focusKey] with no card falls back the same way. It takes it again each
     * time this turns true (an actor page opened again while it still fades out).
     */
    focusOnStart: Boolean = false,
    /** Where that focus goes when the grid has no card to take it (the actor page's Back). */
    noCardFocus: FocusRequester? = null,
    /**
     * The page's focused control: when it goes with the focus (a focused card that leaves the grid, or another control of
     * the page), the focus comes to the first card in view, as with [focusOnStart].
     */
    comeback: FocusComeback? = null,
) {
    KeepFirstItemAcrossColumns(state)
    val prefs = organizer.data.prefs
    val views = LocalLibraryViews.current
    val view = views.of(page)
    val current by rememberUpdatedState(tiles)
    var anchor by remember { mutableStateOf<String?>(null) }
    var boxBase by remember { mutableStateOf(emptySet<String>()) }
    fun ticked(tile: Tile) = (tile as? FolderTile)?.selected ?: (tile as? VideoTile)?.selected ?: false
    fun pick(tile: Tile) = (tile as? FolderTile)?.onSelect ?: (tile as? VideoTile)?.onSelect
    /** Ticks exactly the cards whose keys are in [wanted], among the cards that can be ticked. */
    fun tickExactly(wanted: Set<String>) {
        current.forEach { tile -> if (pick(tile) != null && (tile.key in wanted) != ticked(tile)) pick(tile)?.invoke() }
    }
    /** Ctrl+click ticks one card, Shift+click a range from the last card clicked; true when the click was used. */
    fun clicked(tile: Tile, ctrl: Boolean, shift: Boolean): Boolean {
        val result = clickSelection(
            current.filter { pick(it) != null }.map { it.key }, current.filter(::ticked).map { it.key }.toSet(), anchor, tile.key, ctrl, shift,
        )
        // As in M3: a range click keeps the anchor; every other click moves it.
        val keys = current.filter { pick(it) != null }.map { it.key }
        if (!(shift && anchor in keys && tile.key in keys)) anchor = tile.key
        if (result != null) tickExactly(result)
        return result != null
    }
    // The cards on screen, by key, so focus can be given to one of them.
    val requesters = remember { HashMap<String, FocusRequester>() }
    val scope = rememberCoroutineScope()
    val focused by rememberUpdatedState(onFocused)
    val ahead = remember { TypeAhead() }
    val exits = remember { TabExits() }
    val focusManager = LocalFocusManager.current
    /** Gives the keyboard focus to the card at [index], scrolling first only when it is out of view. */
    suspend fun land(index: Int) {
        if (scrollNeeded(index, state.layoutInfo.visibleItemsInfo.map { it.index })) state.scrollToItem(index)
        repeat(FOCUS_TRIES) {
            val requester = current.getOrNull(index)?.let { requesters[it.key] }
            if (requester != null && tookFocus(requester)) return
            withFrameNanos {}
        }
    }
    /** Gives the focus to the first card fully in view, without a scroll; to [noCardFocus] when there is no card. */
    suspend fun landInView() {
        repeat(FOCUS_TRIES) {
            val info = state.layoutInfo
            val cards = info.visibleItemsInfo.filter { item -> current.getOrNull(item.index).let { it != null && it !is LabelTile } }
            val card = (cards.firstOrNull { it.offset.y >= info.viewportStartOffset } ?: cards.firstOrNull())?.let { current[it.index] }
            val requester = if (card != null) requesters[card.key] else noCardFocus.takeIf { current.none { it !is LabelTile } }
            if (requester != null && tookFocus(requester)) return
            withFrameNanos {}
        }
    }
    val start = remember(focusOnStart) { StartFocus(focusOnStart) }
    LaunchedEffect(focusKey, start) {
        val wanted = focusKey
        if (wanted == null && !start.pending) return@LaunchedEffect
        start.pending = false
        // Once the grid has laid out the cards it shows now, so it is known which are on screen.
        withFrameNanos {}
        val index = if (wanted == null) -1 else current.indexOfFirst { it.key == wanted }
        // Focus is never left nowhere: a key with no card (a merged or gone actor) lands on a card in view.
        if (index >= 0) land(index) else landInView()
        if (wanted != null) focused()
    }
    comeback?.goneIf { key -> key is CardFocus && tiles.none { it.key == key.key } }
    SideEffect { comeback?.applied() }
    val refocus = comeback?.refocus?.intValue ?: 0
    LaunchedEffect(refocus) {
        if (refocus == 0) return@LaunchedEffect
        // Once the grid has laid out the cards it shows now.
        withFrameNanos {}
        landInView()
    }
    Box(
        modifier.fillMaxSize().ctrlWheel { views.step(page, it) }.viewKeys(page).boxSelect(state) { inside, additive, started ->
            if (started) boxBase = if (additive) current.filter(::ticked).map { it.key }.toSet() else emptySet()
            tickExactly(boxBase + inside.map { it.toString() })
        }.onKeyEvent { event ->
            // Typing a name jumps to the first card it starts (spec 5.10); a pause of a second starts the name again.
            val char = typedChar(event) ?: return@onKeyEvent false
            val now = System.currentTimeMillis()
            ahead.text = typedText(ahead.text, ahead.at, char, now)
            ahead.at = now
            typeToJump(current.map { if (it is LabelTile) "" else it.title }, ahead.text)?.let { index ->
                // Only the latest name counts: a jump still on its way to an earlier match stops.
                ahead.jump?.cancel()
                ahead.jump = scope.launch { land(index) }
            }
            true
        }.oneTabStop(exits, focusManager),
    ) {
        TabExit(exits.before) { exits.open < 0 }
        LazyVerticalGrid(
            columns = cells(view, prefs.columns, LocalAdaptive.current),
            state = state,
            modifier = Modifier.fillMaxSize().padding(end = 14.dp).fingerScroll(state),
            contentPadding = PaddingValues(bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(if (view.list) 8.dp else 14.dp),
        ) {
            if (tiles.isEmpty() && emptyText != null) {
                item(span = { GridItemSpan(maxLineSpan) }) { EmptyNote(emptyText, action = emptyAction) }
            }
            items(tiles, key = { it.key }, span = { if (it is LabelTile) GridItemSpan(maxLineSpan) else GridItemSpan(1) }) { tile ->
                val requester = remember { FocusRequester() }
                DisposableEffect(tile.key) {
                    requesters[tile.key] = requester
                    onDispose { if (requesters[tile.key] === requester) requesters.remove(tile.key) }
                }
                val card = Modifier.focusRequester(requester)
                TileView(tile, view, history, onPlay, ::clicked, if (comeback == null) card else card.onFocusChanged { comeback.focus(CardFocus(tile.key), it.hasFocus) })
            }
            if (footer != null && tiles.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "total") { ListTotal(footer) }
            }
        }
        GridScrollbar(
            state,
            Modifier.align(Alignment.CenterEnd),
            labelFor = if (letters) ({ index ->
                tiles.getOrNull(index)
                    ?.takeIf { it !is LabelTile && (!lettersOnlyForActors || ((it as? FolderTile)?.actor == true && lettersWanted(tiles.count { t -> (t as? FolderTile)?.actor == true }, state.layoutInfo.visibleItemsInfo.size))) }
                    ?.title?.let(FolderLogic::sectionLetter)
            }) else null,
        )
        TabExit(exits.after) { exits.open > 0 }
    }
}

@Composable
private fun TileView(
    tile: Tile,
    view: PageView,
    history: Map<String, WindowsWatchRecord>,
    onPlay: (File, List<File>) -> Unit,
    /** Ctrl and Shift clicks tick cards as in Windows; returns true when the click was used for that. */
    onModifiedClick: (Tile, Boolean, Boolean) -> Boolean,
    /** Lets the grid give the card the keyboard focus. */
    focus: Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val window = LocalWindowInfo.current
    val input = LocalLiveInput.current
    val echo = remember { HoldEcho() }
    fun cardKeys(items: () -> List<MenuAction>, select: (() -> Unit)?) = focus.cardKeys(items, select) { menu = true }
    fun modified(): Boolean = onModifiedClick(tile, window.keyboardModifiers.isCtrlPressed, window.keyboardModifiers.isShiftPressed)
    // A hold picks the card; a right click opens its menu, unless Windows made it from a finger hold ([cardPress]).
    fun press(rightClick: Boolean, selected: Boolean?, select: (() -> Unit)?, items: () -> List<MenuAction>) {
        if (!echo.take(rightClick, nowMs())) return
        when (cardPress(rightClick, input() == InputMode.Touch, selected != null, select != null, items().isNotEmpty())) {
            CardPress.SELECT -> select?.invoke()
            CardPress.MENU -> menu = true
            CardPress.NONE -> Unit
        }
    }
    when (tile) {
        is LabelTile -> SectionLabel(tile.title, Modifier.padding(top = 4.dp))
        is FolderTile -> Box {
            FolderCard(
                tile.title, tile.detail, tile.coverKey, tile.coverVideos,
                onClick = { if (!modified()) { if (tile.selected != null) tile.onSelect?.invoke() else tile.onOpen() } },
                onLongClick = { press(false, tile.selected, tile.onSelect, tile.menu) },
                onRightClick = { press(true, tile.selected, tile.onSelect, tile.menu) },
                listMode = view.list,
                aspect = view.folderAspect,
                selected = tile.selected,
                modifier = cardKeys(tile.menu, tile.onSelect),
                actor = tile.actor,
                dot = tile.dot,
                initials = tile.initials,
                pictureModifier = tile.photoKey?.let { Modifier.movingPhoto(it) } ?: Modifier,
            )
            SkyMenu(menu, { menu = false }, if (menu) tile.menu() else emptyList())
        }
        is VideoTile -> Box {
            VideoCard(
                entry = tile.entry,
                progress = watchedFraction(history, tile.entry),
                selected = tile.selected,
                listMode = view.list,
                aspect = view.videoAspect,
                badges = tile.badges,
                modifier = cardKeys(tile.menu, tile.onSelect),
                onClick = {
                    if (!modified()) {
                        if (tile.selected != null) tile.onSelect?.invoke()
                        else tile.open?.invoke() ?: onPlay(tile.entry.file, tile.queue.map { it.file })
                    }
                },
                onLongClick = { press(false, tile.selected, tile.onSelect, tile.menu) },
                onRightClick = { press(true, tile.selected, tile.onSelect, tile.menu) },
            )
            SkyMenu(menu, { menu = false }, if (menu) tile.menu() else emptyList())
        }
    }
}

/** What a hold or a right click on a card does ([cardPress]). */
internal enum class CardPress { SELECT, MENU, NONE }

/**
 * What a hold or a right click on a card does (owner, 2026-11-30, after the OneXPlayer test): a hold picks the card and
 * starts selecting; a right click (a mouse, or the handheld's trigger) opens its menu, which has no Select. Windows turns
 * a finger hold into a right click, so a right click while the input is [touch] counts as a hold. While [selecting],
 * both pick or unpick. A card that can't be selected opens its menu; one with no menu is selected.
 */
internal fun cardPress(rightClick: Boolean, touch: Boolean, selecting: Boolean, canSelect: Boolean, hasMenu: Boolean): CardPress = when {
    !canSelect -> if (hasMenu) CardPress.MENU else CardPress.NONE
    selecting || !rightClick || touch || !hasMenu -> CardPress.SELECT
    else -> CardPress.MENU
}

/**
 * Keys on a focused card: its menu's shortcuts (F2, Alt+Enter), Shift+F10 or the menu key for [openMenu], and Ctrl+Space
 * for [select] (pick or unpick, as in File Explorer), since the menu has no Select.
 */
internal fun Modifier.cardKeys(items: () -> List<MenuAction>, select: (() -> Unit)? = null, openMenu: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    val down = event.type == KeyEventType.KeyDown
    val shortcut = if (down) cardKeyShortcut(event.key, event.isAltPressed, event.isShiftPressed) else null
    when {
        select != null && down && isSelectKey(event.key, event.isCtrlPressed, event.isAltPressed, event.isShiftPressed) -> {
            select()
            true
        }
        shortcut == null -> false
        shortcut == MENU_KEY -> items().isNotEmpty().also { if (it) openMenu() }
        else -> shortcutAction(items(), shortcut)?.let { it.action(); true } ?: false
    }
}

/**
 * One finger hold may reach a card twice: Compose's own long press, then the right click Windows makes from the same
 * hold when the finger lifts. [take] drops the first right click within [WINDOW_MS] of the card's hold, so the card
 * isn't picked and then unpicked again; everything else counts.
 */
internal class HoldEcho {
    private var heldAt: Long? = null

    /** Whether this press counts: a hold always; a right click unless it echoes the hold just before it. */
    fun take(rightClick: Boolean, now: Long): Boolean {
        if (!rightClick) {
            heldAt = now
            return true
        }
        val held = heldAt
        heldAt = null
        return held == null || now - held > WINDOW_MS
    }

    companion object {
        const val WINDOW_MS = 1500L
    }
}

/** A clock for [HoldEcho] that doesn't jump when the wall clock is set. */
internal fun nowMs(): Long = System.nanoTime() / 1_000_000

/** Ctrl+Space, and nothing else held: picks or unpicks the focused card. */
internal fun isSelectKey(key: Key, ctrl: Boolean, alt: Boolean, shift: Boolean): Boolean = key == Key.Spacebar && ctrl && !alt && !shift

/** What [cardKeyShortcut] answers for Shift+F10 and the menu key: open the card's menu. */
internal const val MENU_KEY = "Menu"

/** The Windows menu key (VK_APPS) as AWT reports it. Compose's own Key.Menu is a placeholder no desktop key event carries. */
private val WINDOWS_MENU_KEY = Key(java.awt.event.KeyEvent.VK_CONTEXT_MENU)

/** The menu shortcut a key on a focused card stands for ("F2", "Alt+Enter", "Del", or [MENU_KEY]), or null. */
internal fun cardKeyShortcut(key: Key, alt: Boolean, shift: Boolean): String? = when {
    key == WINDOWS_MENU_KEY || (key == Key.F10 && shift) -> MENU_KEY
    key == Key.F2 && !alt && !shift -> "F2"
    (key == Key.Enter || key == Key.NumPadEnter) && alt -> "Alt+Enter"
    key == Key.Delete && !alt && !shift -> "Del"
    else -> null
}

/** Esc or Alt+← (spec 5.10): back, as the mouse back button. */
internal fun isBackShortcut(key: Key, alt: Boolean, ctrl: Boolean, shift: Boolean): Boolean =
    !ctrl && !shift && ((key == Key.Escape && !alt) || (key == Key.DirectionLeft && alt))

/**
 * Esc and Alt+← call [goBack] (spec 5.10). Alt+← always goes back, before what has focus sees it (a text field would take
 * it as a cursor key); Esc only when what has focus did not use it (a search with text clears it first, [escClears]).
 * A back from the keyboard calls [onKeyboardBack], so the card focus lands on shows its ring; the mouse back button
 * does not come through here.
 */
internal fun Modifier.backKeys(goBack: () -> Boolean, onKeyboardBack: () -> Unit): Modifier {
    fun back(event: KeyEvent): Boolean =
        event.type == KeyEventType.KeyDown && isBackShortcut(event.key, event.isAltPressed, event.isCtrlPressed, event.isShiftPressed) &&
            goBack().also { if (it) onKeyboardBack() }
    return onPreviewKeyEvent { it.isAltPressed && back(it) }.onKeyEvent { !it.isAltPressed && back(it) }
}

/**
 * The search of a Folders page or an actor page ([HubState.query]): a button that opens the [box] ([SearchButton]).
 * Esc clears what is typed and closes it before a second Esc goes back.
 */
@Composable
internal fun FolderSearchField(
    hub: HubState,
    box: SearchBox,
    placeholder: String,
    width: Dp = SEARCH_BOX_WIDTH,
    /** After Enter searched: the page's grid gives the first card in view the focus (`FocusComeback.refocus`). */
    onEnter: () -> Unit = {},
) {
    SearchButton(box, hub.query, { hub.query = it }, placeholder, width, onEnter = onEnter)
}

/** Esc in a search field with [text] clears it and keeps the focus there; in an empty one Esc goes on to [backKeys]. */
internal fun Modifier.escClears(text: String, clear: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    val plain = !event.isAltPressed && !event.isCtrlPressed && !event.isShiftPressed && !event.isMetaPressed
    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && plain && text.isNotEmpty()) {
        clear()
        true
    } else false
}

/** The total at the end of a list ("581 folders · 4,200 videos"). */
@Composable
internal fun ListTotal(text: String) {
    val theme = LocalSkyTheme.current
    Text(
        text,
        color = theme.muted,
        style = MaterialTheme.typography.labelMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
    )
}

/**
 * Keeps the video the person was looking at on the first line when the window's width changes the number of columns
 * (M3 design brief 5.4). On its own a grid keeps the start of the first line, which moves back by up to a line at
 * each change, so a few resizes drift the view away. The item stays the anchor while it is on the first line, and
 * the grid scrolls back to it after each change; scrolling past it makes the new first item the anchor.
 */
@Composable
internal fun KeepFirstItemAcrossColumns(state: LazyGridState) {
    LaunchedEffect(state) {
        var columns = 0
        var items = 0
        var anchor = -1
        snapshotFlow { Triple(state.layoutInfo.maxSpan, state.layoutInfo.totalItemsCount, state.firstVisibleItemIndex) }
            .collect { (span, count, first) ->
                val reflowed = columns != 0 && span != columns && count == items && anchor >= 0
                columns = span
                items = count
                // Applied at the next measure: this can run while the grid is being measured.
                if (reflowed) state.requestScrollToItem(anchor)
                else if (anchor !in first until first + span) anchor = first
            }
    }
}

/** A grid of video cards (the Videos page) with optional rows above it and the scroll bar at the right edge. */
@Composable
internal fun VideoGridView(
    entries: List<WindowsMediaEntry>,
    state: LazyGridState,
    organizer: Organizer,
    selection: SelectionState,
    history: Map<String, WindowsWatchRecord>,
    onPlay: (File, List<File>) -> Unit,
    modifier: Modifier = Modifier,
    header: (LazyGridScope.() -> Unit)? = null,
    emptyText: String = "No videos here yet.",
    /** A button under [emptyText], for the step that fills the grid. */
    emptyAction: MenuAction? = null,
    menu: (WindowsMediaEntry) -> List<MenuAction> = { emptyList() },
    /** What a click or Enter does on a card that is not selecting; the default plays it with the page's queue. */
    onOpen: ((WindowsMediaEntry) -> Unit)? = null,
) {
    KeepFirstItemAcrossColumns(state)
    val prefs = organizer.data.prefs
    val views = LocalLibraryViews.current
    val view = views.of(VIDEOS_PAGE)
    val shown by rememberUpdatedState(entries)
    val window = LocalWindowInfo.current
    var anchor by remember { mutableStateOf<String?>(null) }
    var boxBase by remember { mutableStateOf(emptySet<String>()) }
    /** Ctrl+click ticks one video, Shift+click a range from the last one clicked; true when the click was used. */
    fun modifiedClick(entry: WindowsMediaEntry): Boolean {
        val ctrl = window.keyboardModifiers.isCtrlPressed
        val shift = window.keyboardModifiers.isShiftPressed
        val from = anchor?.let { a -> shown.indexOfFirst { it.path == a } } ?: -1
        val at = shown.indexOf(entry)
        return when {
            shift && from >= 0 && at >= 0 -> {
                val range = shown.subList(minOf(from, at), maxOf(from, at) + 1).map { it.path }.toSet()
                selection.set((if (ctrl) selection.paths else emptySet()) + range)
                true
            }
            ctrl || shift -> {
                selection.set(if (entry.path in selection.paths) selection.paths - entry.path else selection.paths + entry.path)
                anchor = entry.path
                true
            }
            else -> {
                anchor = entry.path
                false
            }
        }
    }
    val input = LocalLiveInput.current
    // A hold picks the video; a right click opens [openMenu], unless Windows made it from a finger hold ([cardPress]).
    fun press(rightClick: Boolean, entry: WindowsMediaEntry, echo: HoldEcho, openMenu: () -> Unit) {
        if (!echo.take(rightClick, nowMs())) return
        when (cardPress(rightClick, input() == InputMode.Touch, selection.active, canSelect = true, hasMenu = menu(entry).isNotEmpty())) {
            CardPress.SELECT -> selection.toggle(entry.path)
            CardPress.MENU -> openMenu()
            CardPress.NONE -> Unit
        }
    }
    // One Tab stop, as the folder grids (spec 5.10): Tab leaves the grid at once and the arrows move between cards.
    val exits = remember { TabExits() }
    val focusManager = LocalFocusManager.current
    Box(
        modifier.fillMaxSize().ctrlWheel { views.step(VIDEOS_PAGE, it) }.viewKeys(VIDEOS_PAGE).boxSelect(state) { inside, additive, started ->
            if (started) boxBase = if (additive) selection.paths else emptySet()
            val byKey = shown.associateBy { it.path.lowercase() }
            selection.set(boxBase + inside.mapNotNull { byKey[it.toString()]?.path })
        }.oneTabStop(exits, focusManager),
    ) {
        TabExit(exits.before) { exits.open < 0 }
        LazyVerticalGrid(
            columns = cells(view, prefs.columns, LocalAdaptive.current),
            state = state,
            modifier = Modifier.fillMaxSize().padding(end = 14.dp).fingerScroll(state),
            contentPadding = PaddingValues(bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(if (view.list) 8.dp else 14.dp),
        ) {
            if (header != null) header()
            if (entries.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { EmptyNote(emptyText, action = emptyAction) }
            }
            items(entries, key = { it.path.lowercase() }) { entry ->
                var open by remember { mutableStateOf(false) }
                val echo = remember { HoldEcho() }
                Box {
                    VideoCard(
                        entry = entry,
                        progress = watchedFraction(history, entry),
                        selected = if (selection.active) entry.path in selection.paths else null,
                        listMode = view.list,
                        aspect = view.videoAspect,
                        modifier = Modifier.cardKeys({ menu(entry) }, { selection.toggle(entry.path) }) { open = true },
                        onClick = {
                            if (modifiedClick(entry)) Unit
                            else if (selection.active) selection.toggle(entry.path)
                            else onOpen?.invoke(entry) ?: onPlay(entry.file, entries.map { it.file })
                        },
                        onLongClick = { press(false, entry, echo) { open = true } },
                        onRightClick = { press(true, entry, echo) { open = true } },
                    )
                    if (open) SkyMenu(true, { open = false }, menu(entry))
                }
            }
        }
        GridScrollbar(state, Modifier.align(Alignment.CenterEnd))
        TabExit(exits.after) { exits.open > 0 }
    }
}

/**
 * The line at the top of an opened folder: back arrow, name, how many videos, and its bar ([ToolbarLine]): the
 * [optional] buttons, the [pinned] ones (Search, View), the "Folder options" ⋮ with [more], and [primary] (Play all).
 * It stays on one line: the buttons that don't fit go into the ⋮.
 */
@Composable
internal fun FolderHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Gives the focus to Back, where it goes when the page has no card to take it. */
    backFocus: FocusRequester? = null,
    optional: List<BarButton> = emptyList(),
    more: List<MenuAction> = emptyList(),
    primary: (@Composable () -> Unit)? = null,
    pinned: @Composable () -> Unit = {},
) {
    ToolbarLine(
        modifier.heightIn(min = 56.dp), leadMin = 200.dp, gap = 10.dp,
        lead = {
            SkyIconButton(SkyIcon.Back, "Back", onBack, if (backFocus != null) Modifier.focusRequester(backFocus) else Modifier)
            PageTitle(title, subtitle, Modifier.weight(1f))
        },
        optional = optional, more = more, moreLabel = "Folder options", primary = primary, pinned = pinned,
    )
}

/**
 * The top line while cards are ticked: stop, how many, Select all (Unselect all once everything is ticked), then the
 * page's actions. [confirm] asks first, because it takes things off the page.
 */
@Composable
internal fun FolderSelectionBar(
    count: Int,
    total: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    actions: List<MenuAction>,
    confirm: MenuAction? = null,
    confirmText: String = "They are taken off this page only. Files on your disk are not touched.",
) {
    val theme = LocalSkyTheme.current
    var asking by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).skyPanel(RoundedCornerShape(SkyRadius.card)).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SkyIconButton(SkyIcon.Close, "Stop selecting", onClose)
        Text("$count selected", color = theme.ink, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        // Icons (small batch polish, owner: "Icons only"); no Unselect all, the ✕ ends selecting. What doesn't fit goes
        // into ⋮, from the last one back (owner, 2026-11-29).
        OverflowButtons(
            listOfNotNull(MenuAction("Select all", SkyIcon.SelectAll, action = onSelectAll).takeIf { selectAllShown(count, total) }) +
                actions.map { it.copy(enabled = it.enabled && count > 0) } +
                listOfNotNull(confirm?.let { it.copy(enabled = it.enabled && count > 0, action = { asking = true }) }),
            Modifier.weight(1f),
            accent = confirm?.label,
        )
    }
    if (asking && confirm != null) {
        ConfirmDialog(
            title = "${confirm.label.removeSuffix("…")} $count ${if (count == 1) "item" else "items"}?",
            text = confirmText,
            confirmLabel = confirm.label.removeSuffix("…"),
            onDismiss = { asking = false },
            onConfirm = confirm.action,
        )
    }
}

/** Replaces the Videos page header while videos are ticked. */
@Composable
internal fun SelectionBar(
    selection: SelectionState,
    visible: List<WindowsMediaEntry>,
    organizer: Organizer,
    onPlay: (File, List<File>) -> Unit,
    onSetWatched: (List<File>, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** Asks to delete the ticked videos (Main shows the warning); null leaves Delete out. */
    onDelete: ((List<File>) -> Unit)? = null,
    /** Whether a video counts as watched, so Mark as watched and Mark as unwatched show only when they change something. */
    isWatched: (WindowsMediaEntry) -> Boolean = { false },
) {
    val theme = LocalSkyTheme.current
    val chosen = visible.filter { it.path in selection.paths }
    val (markWatched, markUnwatched) = watchedActions(chosen.count(isWatched), chosen.size)
    var filing by remember { mutableStateOf<Boolean?>(null) }
    Row(
        modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.card)).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SkyIconButton(SkyIcon.Close, "Stop selecting", { selection.clear() })
        Text("${selection.paths.size} selected", color = theme.ink, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        organizer.problem?.let { Text(it, color = theme.accent, style = MaterialTheme.typography.bodySmall) }
        val some = chosen.isNotEmpty()
        // Icons (small batch polish, owner: "Icons only"); no Unselect all, the ✕ ends selecting. What doesn't fit goes
        // into ⋮, from the last one back (owner, 2026-11-29).
        OverflowButtons(
            listOfNotNull(
                MenuAction("Select all", SkyIcon.SelectAll) { selection.paths = selection.paths + visible.map { it.path } }
                    .takeIf { selectAllShown(chosen.size, visible.size) },
                MenuAction("Play", SkyIcon.Play, enabled = some) { chosen.firstOrNull()?.let { onPlay(it.file, chosen.map { c -> c.file }) } },
                MenuAction("Mark as watched", SkyIcon.Visibility) { onSetWatched(chosen.map { it.file }, true); selection.clear() }
                    .takeIf { markWatched },
                MenuAction("Mark as unwatched", SkyIcon.VisibilityOff) { onSetWatched(chosen.map { it.file }, false); selection.clear() }
                    .takeIf { markUnwatched },
                MenuAction("Add to folder", SkyIcon.FolderAdd, enabled = selection.paths.isNotEmpty()) { filing = false },
                MenuAction("Add to virtual folder", SkyIcon.LibraryAdd, enabled = selection.paths.isNotEmpty()) { filing = true },
                onDelete?.let { MenuAction("Delete…", SkyIcon.Delete, enabled = some) { it(chosen.map { c -> c.file }) } },
            ),
            Modifier.weight(1f),
        )
    }
    filing?.let { virtual ->
        FileIntoFolderDialog(organizer, virtual, selection.paths, onDismiss = { filing = null }, onDone = { selection.clear() })
    }
}

/**
 * Puts videos into a Custom folder ([virtual] false) or a Virtual folder ([virtual] true): pick one, or make a new
 * one with a name. The videos stay where they are on disk.
 */
@Composable
internal fun FileIntoFolderDialog(
    organizer: Organizer,
    virtual: Boolean,
    paths: Collection<String>,
    onDismiss: () -> Unit,
    onDone: () -> Unit = {},
) {
    var naming by remember { mutableStateOf(false) }
    val choices = if (virtual) organizer.data.sets.map { it.id to it.name } else organizer.data.own.map { it.id to it.name }
    val noun = if (virtual) "virtual folder" else "custom folder"
    if (naming) {
        NameDialog(
            title = "New $noun",
            initial = "",
            confirmLabel = "Create",
            hint = "The selected videos go into it. Nothing on your disk changes.",
            onDismiss = onDismiss,
            onConfirm = { name ->
                val id = if (virtual) organizer.createSet(name) else organizer.createOwn(name, files = paths)
                if (id != null) {
                    if (virtual) organizer.addToSet(id, paths)
                    onDone()
                }
            },
        )
        return
    }
    PickDialog(
        title = "Add to a $noun",
        choices = choices.sortedBy { it.second.lowercase() },
        onDismiss = onDismiss,
        onPick = { id ->
            if (virtual) organizer.addToSet(id, paths) else organizer.addToOwn(id, paths)
            onDone()
        },
        newLabel = "New $noun…",
        onNew = { naming = true },
    )
}

/** A list of names to choose one from, with an optional New… button. */
@Composable
internal fun PickDialog(
    title: String,
    choices: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
    newLabel: String? = null,
    onNew: (() -> Unit)? = null,
) {
    val theme = LocalSkyTheme.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = theme.menu,
        titleContentColor = theme.ink,
        textContentColor = theme.ink,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).then(rememberScrollState().let { s -> Modifier.fingerScroll(s).verticalScroll(s) }), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { (id, name) ->
                    SkyButton(name, { onPick(id); onDismiss() }, Modifier.width(320.dp), primary = false, icon = SkyIcon.Folder)
                }
                if (newLabel != null && onNew != null) SkyButton(newLabel, onNew, Modifier.width(320.dp), icon = SkyIcon.Add)
            }
        },
        confirmButton = {},
        dismissButton = { SkyButton("Cancel", onDismiss, primary = false) },
    )
}

/** Asks before something is removed. */
@Composable
internal fun ConfirmDialog(title: String, text: String, confirmLabel: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val theme = LocalSkyTheme.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = theme.menu,
        titleContentColor = theme.ink,
        textContentColor = theme.ink,
        title = { Text(title) },
        text = { Text(text, color = theme.muted) },
        confirmButton = { SkyButton(confirmLabel, { onDismiss(); onConfirm() }) },
        dismissButton = { SkyButton("Cancel", onDismiss, primary = false) },
    )
}

/** Shows a few lines of facts (Details). */
@Composable
internal fun InfoDialog(title: String, text: String, onDismiss: () -> Unit) {
    val theme = LocalSkyTheme.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = theme.menu,
        titleContentColor = theme.ink,
        textContentColor = theme.ink,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { SkyButton("Close", onDismiss, primary = false) },
    )
}
