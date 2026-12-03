package com.skywing.desktop.platform

import java.awt.Dimension
import java.awt.Rectangle
import javax.swing.JDialog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Where the touch keyboard sits as a window sees it, and how pages, boxes and dialogs keep clear of it (spec 6.3).
 * Windows reports the keyboard in screen pixels; windows work in user space (pixels ÷ scale), which is dp.
 */
class KeyboardPlacementTest {
    private val near = 0.01f

    @Test fun theOneXPlayerKeyboardFloats() {
        val cover = assertNotNull(coverIn(ScreenRect(597, 536, 1323, 1136), 1.5f, Rectangle(0, 0, 1280, 752)))
        assertFalse(cover.docked)
        assertEquals(357.33f, cover.top, near)
        assertEquals(398f, cover.left, near)
        assertEquals(882f, cover.right, near)
    }

    @Test fun aFullWidthKeyboardAtTheBottomIsDocked() {
        val cover = assertNotNull(coverIn(ScreenRect(0, 700, 1920, 1200), 1.5f, Rectangle(0, 0, 1280, 800)))
        assertTrue(cover.docked)
        assertEquals(466.67f, cover.top, near)
    }

    @Test fun coverAt200PercentOnAScreenToTheLeft() {
        val cover = assertNotNull(coverIn(ScreenRect(-3840, 1200, -1920, 2160), 2.0f, Rectangle(-1920, 0, 960, 1080)))
        assertEquals(600f, cover.top, near)
        assertTrue(cover.docked)
    }

    @Test fun noOverlapIsNull() {
        assertNull(coverIn(ScreenRect(2000, 700, 3920, 1200), 1.5f, Rectangle(0, 0, 1280, 800)))
    }

    @Test fun pageSpaceOnlyWhenDocked() {
        assertEquals(333.33f, pageSpace(KeyboardCover(466.67f, 0f, 1280f, docked = true), 800f), near)
        assertEquals(0f, pageSpace(KeyboardCover(357.33f, 398f, 882f, docked = false), 800f))
        assertEquals(0f, pageSpace(null, 800f))
    }

    @Test fun liftMovesTheBoxAboveTheKeyboard() {
        val cover = KeyboardCover(357.33f, 398f, 882f, docked = false)
        assertEquals(50.67f, liftFor(300f, 400f, cover), near)
        assertEquals(0f, liftFor(100f, 200f, cover))
        assertEquals(12f, liftFor(20f, 700f, cover), near, "the top never goes above 8")
        assertEquals(0f, liftFor(300f, 400f, null))
    }

    @Test fun dialogMovesUpThenShrinks() {
        val work = Rectangle(0, 0, 1280, 752)
        assertEquals(Rectangle(340, 0, 600, 349), dialogAbove(Rectangle(340, 60, 600, 680), work, keyboardTop = 357))
        assertEquals(Rectangle(340, 49, 600, 300), dialogAbove(Rectangle(340, 200, 600, 300), work, keyboardTop = 357))
        assertNull(dialogAbove(Rectangle(340, 40, 600, 300), work, keyboardTop = 357), "already above")
    }

    @Test fun restoreOnlyWhenNotMovedByTheUser() {
        val original = Rectangle(340, 60, 600, 680)
        val placed = Rectangle(340, 0, 600, 349)
        val lift = DialogLift()
        lift.lifted(original, placed)
        assertEquals(original, lift.restore(placed))
        lift.lifted(original, placed)
        assertNull(lift.restore(Rectangle(500, 0, 600, 349)), "the user moved it")
        assertNull(lift.restore(placed), "nothing to restore after that")
    }

    @Test fun aDialogWithAMinimumSizeStillShrinksAboveTheKeyboardAndGoesBack() {
        // Add network drive's own minimum (520 × 420) and the OneXPlayer's numbers: room for 349 dp above the keyboard.
        val dialog = JDialog()
        try {
            dialog.minimumSize = Dimension(520, 420)
            dialog.bounds = Rectangle(340, 36, 600, 680)
            val keeper = DialogKeeper(dialog)
            val work = Rectangle(0, 0, 1280, 752)
            keeper.above(keyboardTop = 357, workArea = work)
            assertEquals(Rectangle(340, 0, 600, 349), dialog.bounds, "shorter than its minimum while the keyboard is up")
            keeper.above(keyboardTop = 300, workArea = work)
            assertEquals(Rectangle(340, 0, 600, 292), dialog.bounds, "the keyboard was dragged up")
            keeper.back()
            assertEquals(Rectangle(340, 36, 600, 680), dialog.bounds, "back where it was")
            assertEquals(Dimension(520, 420), dialog.minimumSize, "and its minimum back too")
        } finally {
            dialog.dispose()
        }
    }

    @Test fun aSecondLiftKeepsTheFirstPlace() {
        val original = Rectangle(340, 200, 600, 300)
        val first = Rectangle(340, 49, 600, 300)
        val second = Rectangle(340, 20, 600, 300)
        val lift = DialogLift()
        lift.lifted(original, first)
        lift.lifted(first, second)
        assertEquals(original, lift.restore(second), "the keyboard moved; the dialog still goes back to where it was")
        lift.lifted(original, first)
        lift.lifted(Rectangle(500, 100, 600, 300), second)
        assertEquals(Rectangle(500, 100, 600, 300), lift.restore(second), "the user moved it between the lifts")
    }
}
