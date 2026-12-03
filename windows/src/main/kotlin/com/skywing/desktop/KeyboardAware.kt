package com.skywing.desktop

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogState
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.DialogWindowScope
import com.skywing.desktop.platform.DialogLift
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import com.skywing.desktop.platform.ScreenRect
import com.skywing.desktop.platform.coverIn
import com.skywing.desktop.platform.dialogAbove
import com.skywing.desktop.platform.pageSpace
import java.awt.GraphicsConfiguration
import java.awt.Rectangle
import java.awt.Toolkit
import javax.swing.RootPaneContainer
import kotlin.math.roundToInt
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
                        box.keyboard.pressedInBox(box.window, cause, box.secret)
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

/**
 * Provides [LocalKeyboardCover] for the window in [LocalKeyboardWindow]: the keyboard's position turned into that
 * window's content units. Used at the main window's root and inside each dialog window.
 */
@Composable
internal fun ProvideKeyboardCover(content: @Composable () -> Unit) {
    val position = LocalTouchKeyboard.current.position.value
    val window = LocalKeyboardWindow.current
    val cover = if (position == null || window == null) null else coverFor(window, position)
    CompositionLocalProvider(LocalKeyboardCover provides cover, content = content)
}

/** [keyboard] as [window]'s content area sees it; null while the window isn't on screen. */
private fun coverFor(window: Window, keyboard: ScreenRect): KeyboardCover? = runCatching {
    val content = (window as? RootPaneContainer)?.contentPane ?: return null
    if (!content.isShowing) return null
    val at = content.locationOnScreen
    val scale = window.graphicsConfiguration?.defaultTransform?.scaleX?.toFloat() ?: return null
    coverIn(keyboard, scale, Rectangle(at.x, at.y, content.width, content.height))
}.getOrNull()

/**
 * The page's space for a docked keyboard (spec 6.3): as tall as the keyboard covers of the window, growing and
 * shrinking over 200 ms (at once with Windows' animation effects off), so everything can scroll above it. A floating
 * keyboard gives no space.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.keyboardSpace(): Modifier {
    val cover = LocalKeyboardCover.current
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val target = pageSpace(cover, height.value).dp
    val space by animateDpAsState(target, if (LocalAnimationEffects.current) tween(SPACE_MS) else snap(), label = "keyboard space")
    return padding(bottom = space)
}

/**
 * A dialog inside the window moves up to sit above the keyboard, with either kind, and gets shorter when it is taller
 * than the room above the keyboard (spec 6.3). Nothing changes while no keyboard covers the window.
 */
@Composable
internal fun Modifier.keyboardLift(): Modifier {
    val cover = LocalKeyboardCover.current
    val density = LocalDensity.current.density
    val top = remember { mutableStateOf<Float?>(null) }
    if (cover == null) return this
    return this
        .onGloballyPositioned { top.value = it.positionInRoot().y / density }
        .layout { measurable, constraints ->
            val room = ((cover.top - 2 * MARGIN) * density).roundToInt().coerceAtLeast(0)
            val fitted = if (constraints.maxHeight > room) {
                constraints.copy(minHeight = minOf(constraints.minHeight, room), maxHeight = room)
            } else constraints
            val placeable = measurable.measure(fitted)
            val lift = top.value?.let { liftFor(it, it + placeable.height / density, cover, MARGIN) } ?: 0f
            layout(placeable.width, placeable.height) { placeable.place(0, -(lift * density).roundToInt()) }
        }
}

/**
 * Keeps a dialog window above the keyboard (spec 6.3): moved up so its bottom is above the keyboard's top, or from the
 * top of its screen's work area and shorter when it can't fit; put back when the keyboard goes, unless the user moved
 * or resized it meanwhile. Runs on the event thread.
 */
@Composable
internal fun KeepDialogAboveKeyboard(window: Window) {
    val position = LocalTouchKeyboard.current.position.value
    val lift = remember(window) { DialogLift() }
    LaunchedEffect(window, position) {
        if (position == null || position.isEmpty) {
            lift.restore(window.bounds)?.let { window.bounds = it }
            return@LaunchedEffect
        }
        val config = window.graphicsConfiguration ?: return@LaunchedEffect
        val scale = config.defaultTransform.scaleX.toFloat()
        val current = window.bounds
        val placed = dialogAbove(current, workArea(config), (position.top / scale).roundToInt()) ?: return@LaunchedEffect
        lift.lifted(current, placed)
        window.bounds = placed
    }
}

/**
 * A dialog window with its part of the touch keyboard (spec 6.2, 6.3): its boxes open the keyboard for this window,
 * the window keeps above the keyboard, and the keyboard closes when the window closes, is minimised or loses the focus.
 */
@Composable
internal fun KeyboardDialogWindow(
    onCloseRequest: () -> Unit,
    state: DialogState,
    title: String,
    onPreviewKeyEvent: (KeyEvent) -> Boolean = { false },
    onKeyEvent: (KeyEvent) -> Boolean = { false },
    content: @Composable DialogWindowScope.() -> Unit,
) = DialogWindow(
    onCloseRequest = onCloseRequest,
    state = state,
    title = title,
    onPreviewKeyEvent = onPreviewKeyEvent,
    onKeyEvent = onKeyEvent,
) {
    val keyboard = LocalTouchKeyboard.current
    DisposableEffect(window, keyboard) {
        val listener = object : WindowAdapter() {
            override fun windowDeactivated(e: WindowEvent) = keyboard.windowGone(window)
            override fun windowIconified(e: WindowEvent) = keyboard.windowGone(window)
        }
        window.addWindowListener(listener)
        onDispose {
            window.removeWindowListener(listener)
            keyboard.windowGone(window)
        }
    }
    CompositionLocalProvider(LocalKeyboardWindow provides window) {
        KeepDialogAboveKeyboard(window)
        ProvideKeyboardCover { content() }
    }
}

/** The work area (the screen less the taskbar) of the screen [config] belongs to, in user space. */
private fun workArea(config: GraphicsConfiguration): Rectangle {
    val screen = config.bounds
    val insets = Toolkit.getDefaultToolkit().getScreenInsets(config)
    return Rectangle(
        screen.x + insets.left, screen.y + insets.top,
        screen.width - insets.left - insets.right, screen.height - insets.top - insets.bottom,
    )
}

/** The gap kept between a box and the keyboard (dp). */
private const val MARGIN = 8f

/** How long the page's space takes to grow or shrink. */
private const val SPACE_MS = 200

/** How long after a press in a box the cursor arriving in it counts as that press's. */
private const val PRESS_COUNTS_NS = 1_000_000_000L
