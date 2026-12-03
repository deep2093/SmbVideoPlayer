package com.skywing.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import com.skywing.desktop.platform.FocusCause
import com.skywing.desktop.platform.KeyboardCover
import com.skywing.desktop.platform.LocalKeyboardWindow
import com.skywing.desktop.platform.LocalTouchKeyboard
import com.skywing.desktop.platform.NoTouchKeyboard
import com.skywing.desktop.platform.TouchKeyboardControl
import com.skywing.desktop.platform.liftFor
import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalFingerPress
import com.skywing.desktop.ui.adaptive.LocalFocusVisible
import com.skywing.desktop.ui.adaptive.LocalLiveInput
import java.awt.Window

/**
 * The touch keyboard as this window sees it (spec 6.3), in the window's content units (dp); null while it is closed or
 * covers nothing of the window. Each window provides its own.
 */
internal val LocalKeyboardCover = compositionLocalOf<KeyboardCover?> { null }

/** What Enter does in a text box (spec 6.4). */
internal sealed interface EnterAction {
    /** The page searches as it does today (its own Enter handling still sees the key), [then] runs; the keyboard closes. */
    data class Search(val then: () -> Unit = {}) : EnterAction

    /** The cursor moves to the next box [to]; the keyboard stays open. */
    data class Next(val to: FocusRequester) : EnterAction

    /** The dialog's main button: pressed and the keyboard closed when [enabled]; nothing when it is greyed. */
    data class Done(val enabled: Boolean, val press: () -> Unit) : EnterAction
}

/**
 * A text box's side of the touch keyboard (spec 6.2–6.5): tells the keyboard when the box gets the cursor and why (a
 * press in the box says finger or mouse; otherwise a key when the focus ring is showing, a finger while touch is in
 * use, else the mouse), asks again on a press while the box has the cursor, keeps the password scope with [secret],
 * brings the box above a keyboard that covers it, and acts on Enter as [enter] says (null: Enter is left alone). Put it
 * before the caller's modifier, so the caller's own Enter handling still sees a Search.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.touchKeyboardBox(secret: Boolean, enter: EnterAction?): Modifier {
    val keyboard = LocalTouchKeyboard.current
    val window = LocalKeyboardWindow.current
    val focusVisible = LocalFocusVisible.current
    val liveInput = LocalLiveInput.current
    val fingerPress = LocalFingerPress.current
    val cover = LocalKeyboardCover.current
    val density = LocalDensity.current.density
    val box = remember { KeyboardBox() }
    val requester = remember { BringIntoViewRequester() }
    SideEffect {
        box.keyboard = keyboard
        box.window = window
        box.focusVisible = focusVisible
        box.liveInput = liveInput
        box.fingerPress = fingerPress
        box.secret = secret
    }
    val focused = box.focused.value

    LaunchedEffect(secret) { if (box.focused.value) keyboard.secretChanged(secret) }

    DisposableEffect(box) {
        onDispose {
            if (box.focused.value) {
                box.focused.value = false
                box.keyboard.lostCursor()
            }
        }
    }

    LaunchedEffect(focused, cover) {
        if (!focused || cover == null) return@LaunchedEffect
        val coordinates = box.coordinates?.takeIf { it.isAttached } ?: return@LaunchedEffect
        val below = keyboardBelow(coordinates, cover, density) ?: return@LaunchedEffect
        val size = coordinates.size
        requester.bringIntoView(Rect(0f, 0f, size.width.toFloat(), size.height + below * density))
    }

    return this
        .bringIntoViewRequester(requester)
        .onGloballyPositioned { box.coordinates = it }
        .pointerInput(box) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type != PointerEventType.Press || event.buttons.isSecondaryPressed) continue
                    val finger = event.changes.any { it.type == PointerType.Touch } || box.fingerPress() ||
                        box.liveInput() == InputMode.Touch
                    val cause = if (finger) FocusCause.FINGER else FocusCause.MOUSE
                    if (box.focused.value) {
                        box.keyboard.pressedInBox(box.window, cause)
                    } else {
                        box.pressCause = cause
                        box.pressedAt = System.nanoTime()
                    }
                }
            }
        }
        .onFocusChanged { state ->
            if (state.isFocused == box.focused.value) return@onFocusChanged
            box.focused.value = state.isFocused
            if (state.isFocused) box.keyboard.gotCursor(box.window, box.cause(), box.secret) else box.keyboard.lostCursor()
        }
        .onPreviewKeyEvent { event ->
            val action = enter ?: return@onPreviewKeyEvent false
            if (event.type != KeyEventType.KeyDown || (event.key != Key.Enter && event.key != Key.NumPadEnter)) return@onPreviewKeyEvent false
            if (event.isAltPressed || event.isCtrlPressed || event.isShiftPressed || event.isMetaPressed) return@onPreviewKeyEvent false
            when (action) {
                is EnterAction.Search -> {
                    action.then()
                    keyboard.enterUsed()
                    false
                }
                is EnterAction.Next -> {
                    // A box that isn't on screen just leaves the cursor where it is.
                    runCatching { action.to.requestFocus() }
                    true
                }
                is EnterAction.Done -> {
                    if (action.enabled) {
                        keyboard.enterUsed()
                        action.press()
                    }
                    true
                }
            }
        }
}

/**
 * How much room to bring into view below the box so that it ends above [cover] (dp), or null when the keyboard doesn't
 * cover it. A floating keyboard leaves the page as it is, so the room is the band it covers down to the window's bottom;
 * a docked one has already taken that band from the page (`keyboardSpace`), so only the margin is left.
 */
private fun keyboardBelow(coordinates: LayoutCoordinates, cover: KeyboardCover, density: Float): Float? {
    val position = coordinates.positionInRoot()
    val left = position.x / density
    val right = left + coordinates.size.width / density
    val top = position.y / density
    val bottom = top + coordinates.size.height / density
    if (right <= cover.left || left >= cover.right) return null
    if (liftFor(top, bottom, cover, MARGIN) <= 0f) return null
    if (cover.docked) return MARGIN
    val windowHeight = coordinates.findRootCoordinates().size.height / density
    return windowHeight - cover.top + MARGIN
}

/** What one text box remembers between events; read by its pointer, focus and key handlers. */
private class KeyboardBox {
    var keyboard: TouchKeyboardControl = NoTouchKeyboard
    var window: Window? = null
    var focusVisible = false
    var liveInput: () -> InputMode = { InputMode.Mouse }
    var fingerPress: () -> Boolean = { false }
    var secret = false
    val focused = mutableStateOf(false)
    var coordinates: LayoutCoordinates? = null
    var pressCause: FocusCause? = null
    var pressedAt = 0L

    /** Why the box got the cursor: a press in it just now, else a key while the focus ring shows, else the input in use. */
    fun cause(): FocusCause {
        val pressed = pressCause?.takeIf { System.nanoTime() - pressedAt < PRESS_COUNTS_NS }
        pressCause = null
        return pressed ?: when {
            focusVisible -> FocusCause.KEY
            liveInput() == InputMode.Touch || fingerPress() -> FocusCause.FINGER
            else -> FocusCause.MOUSE
        }
    }
}

/** The gap kept between a box and the keyboard (dp). */
private const val MARGIN = 8f

/** How long after a press in a box the cursor arriving in it counts as that press's. */
private const val PRESS_COUNTS_NS = 1_000_000_000L
