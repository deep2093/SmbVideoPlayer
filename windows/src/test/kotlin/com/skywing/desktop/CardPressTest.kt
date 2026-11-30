package com.skywing.desktop

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What a hold or a right click on a card does (owner, 2026-11-30, after the OneXPlayer test): "on videos and folder when
 * right click and hold into it will act like select button". A hold selects; a mouse right click (or the controller's
 * trigger) opens the menu, which no longer has Select. Windows turns a finger hold into a right click.
 */
class CardPressTest {
    private fun press(rightClick: Boolean, touch: Boolean = false, selecting: Boolean = false, canSelect: Boolean = true, hasMenu: Boolean = true) =
        cardPress(rightClick = rightClick, touch = touch, selecting = selecting, canSelect = canSelect, hasMenu = hasMenu)

    @Test fun aHoldStartsSelecting() = assertEquals(CardPress.SELECT, press(rightClick = false))

    @Test fun aMouseRightClickOpensTheMenu() = assertEquals(CardPress.MENU, press(rightClick = true))

    @Test fun aRightClickWindowsMadeFromAFingerHoldSelects() = assertEquals(CardPress.SELECT, press(rightClick = true, touch = true))

    @Test fun whileSelectingAHoldAndARightClickBothPick() {
        assertEquals(CardPress.SELECT, press(rightClick = false, selecting = true))
        assertEquals(CardPress.SELECT, press(rightClick = true, selecting = true))
    }

    @Test fun aCardThatCantBeSelectedOpensItsMenuEitherWay() {
        assertEquals(CardPress.MENU, press(rightClick = false, canSelect = false))
        assertEquals(CardPress.MENU, press(rightClick = true, canSelect = false))
        assertEquals(CardPress.NONE, press(rightClick = true, canSelect = false, hasMenu = false))
    }

    @Test fun aRightClickOnACardWithNoMenuSelects() = assertEquals(CardPress.SELECT, press(rightClick = true, hasMenu = false))

    // One finger hold may reach a card twice: Compose's long press, then the right click Windows makes from the same
    // hold when the finger lifts. The second must not unpick what the first picked (review, 2026-11-30).

    @Test fun aRightClickSoonAfterTheCardsHoldIsDropped() {
        val echo = HoldEcho()
        assertTrue(echo.take(rightClick = false, now = 10_000))
        assertFalse(echo.take(rightClick = true, now = 10_900))
    }

    @Test fun aRightClickLongAfterTheHoldCounts() {
        val echo = HoldEcho()
        echo.take(rightClick = false, now = 10_000)
        assertTrue(echo.take(rightClick = true, now = 10_000 + HoldEcho.WINDOW_MS + 1))
    }

    @Test fun aRightClickWithNoHoldBeforeItCounts() = assertTrue(HoldEcho().take(rightClick = true, now = 0))

    @Test fun onlyOneRightClickIsDroppedPerHold() {
        val echo = HoldEcho()
        echo.take(rightClick = false, now = 10_000)
        assertFalse(echo.take(rightClick = true, now = 10_500))
        assertTrue(echo.take(rightClick = true, now = 10_700), "a second right click is the person's own")
    }

    @Test fun ctrlSpaceAloneIsTheSelectKey() {
        assertTrue(isSelectKey(Key.Spacebar, ctrl = true, alt = false, shift = false))
        assertFalse(isSelectKey(Key.Spacebar, ctrl = false, alt = false, shift = false), "Space alone opens the card")
        assertFalse(isSelectKey(Key.Spacebar, ctrl = true, alt = true, shift = false))
        assertFalse(isSelectKey(Key.Spacebar, ctrl = true, alt = false, shift = true))
        assertFalse(isSelectKey(Key.Enter, ctrl = true, alt = false, shift = false))
    }
}
