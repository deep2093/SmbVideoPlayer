package com.skywing.desktop.platform

import java.awt.Dimension
import java.awt.Rectangle
import java.awt.Window

/**
 * The touch keyboard as one window sees it, in that window's content units (AWT user space, which is dp): its top and
 * sides measured from the content's top-left, and whether it is docked (it covers the content's full width).
 */
internal data class KeyboardCover(val top: Float, val left: Float, val right: Float, val docked: Boolean)

/**
 * [keyboard] (screen pixels) as the window whose content area on the screen is [content] (user space) sees it, at the
 * window's screen [scale]; null when they don't overlap.
 */
internal fun coverIn(keyboard: ScreenRect, scale: Float, content: Rectangle): KeyboardCover? {
    if (keyboard.isEmpty || scale <= 0f) return null
    val left = keyboard.left / scale
    val top = keyboard.top / scale
    val right = keyboard.right / scale
    val bottom = keyboard.bottom / scale
    val contentRight = (content.x + content.width).toFloat()
    val contentBottom = (content.y + content.height).toFloat()
    if (right <= content.x || left >= contentRight || bottom <= content.y || top >= contentBottom) return null
    val docked = left <= content.x + EDGE && right >= contentRight - EDGE
    return KeyboardCover(top - content.y, left - content.x, right - content.x, docked)
}

/** The space a page keeps free at its bottom: what a docked keyboard covers of [contentHeight]; none for a floating one. */
internal fun pageSpace(cover: KeyboardCover?, contentHeight: Float): Float =
    if (cover == null || !cover.docked) 0f else (contentHeight - cover.top).coerceAtLeast(0f)

/**
 * How far up an element from [top] to [bottom] (content units) moves so that it ends [margin] above the keyboard; its
 * top never goes above [margin]. Nothing when it is clear already.
 */
internal fun liftFor(top: Float, bottom: Float, cover: KeyboardCover?, margin: Float = 8f): Float {
    if (cover == null) return 0f
    val needed = bottom + margin - cover.top
    if (needed <= 0f) return 0f
    return needed.coerceAtMost((top - margin).coerceAtLeast(0f))
}

/**
 * Where a dialog window goes so that its bottom is [margin] above [keyboardTop] (all in user space on the screen): moved
 * up, or, when that would take it past the top of [workArea], from that top and shorter. Null when it is clear already
 * or no room is left above the keyboard.
 */
internal fun dialogAbove(dialog: Rectangle, workArea: Rectangle, keyboardTop: Int, margin: Int = 8): Rectangle? {
    val limit = keyboardTop - margin
    if (dialog.y + dialog.height <= limit) return null
    val y = limit - dialog.height
    if (y >= workArea.y) return Rectangle(dialog.x, y, dialog.width, dialog.height)
    val height = limit - workArea.y
    return if (height > 0) Rectangle(dialog.x, workArea.y, dialog.width, height) else null
}

/** A dialog window moved for the keyboard, put back when it goes, unless the user moved or resized it meanwhile. */
internal class DialogLift {
    private var original: Rectangle? = null
    private var placed: Rectangle? = null

    /** The window moved from [original] to [placed]; lifted again from where it was placed, it keeps its first place. */
    fun lifted(original: Rectangle, placed: Rectangle) {
        if (this.placed == null || this.placed != original) this.original = original
        this.placed = placed
    }

    /** The bounds to put back, given where the window is now; null when the user moved it or nothing was moved. */
    fun restore(current: Rectangle): Rectangle? {
        val back = original.takeIf { current == placed }
        original = null
        placed = null
        return back
    }
}

/**
 * Moves a dialog window above the keyboard and back (spec 6.3), on the event thread. While it is lifted its own minimum
 * height is lowered, so it really gets shorter (Windows would keep it at its minimum and leave the buttons under the
 * keyboard); the minimum comes back with the window.
 */
internal class DialogKeeper(private val window: Window) {
    private val lift = DialogLift()
    private var lowered = false
    /** The window's own minimum while it is lowered; null when it had none set. */
    private var ownMinimum: Dimension? = null

    /** Above a keyboard whose top is at [keyboardTop], inside [workArea] (user space). */
    fun above(keyboardTop: Int, workArea: Rectangle) {
        val current = window.bounds
        val placed = dialogAbove(current, workArea, keyboardTop) ?: return
        val minimum = window.minimumSize
        if (placed.height < minimum.height) {
            if (!lowered) {
                ownMinimum = if (window.isMinimumSizeSet) Dimension(minimum) else null
                lowered = true
            }
            window.minimumSize = Dimension(minimum.width, placed.height)
        }
        window.bounds = placed
        // Where Windows really put it, so the way back recognises it.
        lift.lifted(current, window.bounds)
    }

    /** Back where it was, unless the user moved or resized it meanwhile; its own minimum comes back either way. */
    fun back() {
        val original = lift.restore(window.bounds)
        if (lowered) {
            window.minimumSize = ownMinimum
            ownMinimum = null
            lowered = false
        }
        original?.let { window.bounds = it }
    }
}

/** How close to the content's edges a keyboard must reach to count as docked (user space). */
private const val EDGE = 1f
