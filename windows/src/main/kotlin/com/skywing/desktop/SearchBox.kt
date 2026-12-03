package com.skywing.desktop

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How wide a page's search box opens. */
internal val SEARCH_BOX_WIDTH = 240.dp

/** How long the search box takes to slide open (canvas board 3). */
private const val SEARCH_OPEN_MILLIS = 200

/**
 * Whether a page's search box is open (owner, 2026-11-30, canvas board 3). The page keeps one and passes it to its
 * [SearchButton] and to [searchKey], so Ctrl+F opens the same box.
 */
@Stable
internal class SearchBox(
    /** A search Ctrl+F always reaches, even while its button is off screen (Settings brings its list back for it). */
    internal val stayShown: Boolean = false,
) {
    var open by mutableStateOf(false)

    /** Set while the page shows its [SearchButton]; a page that is selecting doesn't, and Ctrl+F goes on. */
    internal var shown = stayShown

    /** Asks for the cursor in the box ([open]) or back on the button (Esc). */
    internal var focusBox by mutableStateOf(false)
    internal var focusButton by mutableStateOf(false)

    /**
     * Set by [SearchButton]: clears and closes the box when it is open or has text, and says whether it did. [searchKey]
     * calls it for an Esc the page didn't use, so Esc from anywhere on the page clears the search before it goes back.
     */
    internal var closeBox: () -> Boolean = { false }

    internal val box = FocusRequester()
    internal val button = FocusRequester()

    /** Opens the box with the cursor in it (a click, Ctrl+F); false while the page doesn't show its search. */
    fun open(): Boolean {
        if (!shown) return false
        open = true
        focusBox = true
        return true
    }
}

/** Tries to give [requester] the focus for a few frames: the box or button may only be composed next frame. */
private suspend fun focusSoon(requester: FocusRequester) {
    for (attempt in 0 until FOCUS_TRIES) {
        if (tookFocus(requester)) return
        withFrameNanos {}
    }
}

/**
 * A page's search: a button that slides open, to the left, into the box (in 0.2 s, at once with Windows' animation
 * effects off), with the cursor in it. It stays open while it has text. Esc clears the text and closes the box (the
 * focus goes back to the button, so Esc again goes back); an empty box closes when the focus leaves it.
 */
@Composable
internal fun SearchButton(
    box: SearchBox,
    text: String,
    onText: (String) -> Unit,
    placeholder: String,
    width: Dp = SEARCH_BOX_WIDTH,
    modifier: Modifier = Modifier,
    /** After Enter searched (the touch keyboard closes): a page with a grid gives the first card in view the focus. */
    onEnter: () -> Unit = {},
) {
    val animate = LocalAnimationEffects.current
    val current by rememberUpdatedState(text)
    val textChanged by rememberUpdatedState(onText)
    DisposableEffect(box) {
        box.shown = true
        // The keyboard stays where it is (the grid keeps its place); only the box's own Esc moves it to the button.
        box.closeBox = {
            (box.open || current.isNotEmpty()).also { closing ->
                if (closing) {
                    if (current.isNotEmpty()) textChanged("")
                    box.open = false
                }
            }
        }
        onDispose {
            box.shown = box.stayShown
            box.closeBox = { false }
        }
    }
    val expanded = box.open || text.isNotEmpty()
    val shownWidth by animateDpAsState(
        if (expanded) width else 40.dp,
        if (animate) tween(SEARCH_OPEN_MILLIS) else snap(),
        label = "search box",
    )
    if (expanded) {
        // Whether the box had the cursor: only a box that had it closes when the cursor leaves.
        var had by remember { mutableStateOf(false) }
        SkyField(
            text, onText, placeholder,
            modifier.width(shownWidth).focusRequester(box.box)
                .onFocusChanged { state ->
                    if (state.hasFocus) had = true
                    else if (had && current.isEmpty()) {
                        had = false
                        box.open = false
                    }
                }
                .onPreviewKeyEvent { event ->
                    val plain = !event.isAltPressed && !event.isCtrlPressed && !event.isShiftPressed && !event.isMetaPressed
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && plain) {
                        had = false
                        if (current.isNotEmpty()) onText("")
                        box.open = false
                        box.focusButton = true
                        true
                    } else false
                },
            leading = SkyIcon.Search,
            enter = EnterAction.Search(onEnter),
        )
    } else {
        SkyIconButton(SkyIcon.Search, placeholder, { box.open() }, modifier.focusRequester(box.button))
    }
    if (box.focusBox) LaunchedEffect(box) {
        focusSoon(box.box)
        box.focusBox = false
    }
    if (box.focusButton) LaunchedEffect(box) {
        focusSoon(box.button)
        box.focusButton = false
    }
}
