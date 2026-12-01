package com.skywing.desktop.automation

import java.awt.Robot
import java.awt.event.InputEvent
import kotlin.math.roundToInt

/**
 * Real pointer and keyboard input (java.awt.Robot) for the few steps a posted message can't stand in for: a click that
 * moves the focus as a mouse does, and shortcuts with Ctrl held (a posted message carries no modifier state). It takes
 * the pointer and the keyboard, so only tests that are given the desktop (verify.ps1 -AllowDesktopFocus) use it.
 */
internal object RealInput {
    private val robot by lazy { Robot() }

    /** Clicks the middle of [node]. Java Access Bridge gives its bounds in screen pixels (checked at 150 %). */
    fun click(node: JabNode) = clickAt(node.bounds.centreX.roundToInt(), node.bounds.centreY.roundToInt())

    /** Clicks the left button at the screen pixel ([x], [y]). */
    fun clickAt(x: Int, y: Int) {
        Win32.moveCursor(x, y)
        robot.delay(200)
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
        robot.delay(60)
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
        robot.delay(400)
    }

    /** Presses [keys] in order (java.awt.event.KeyEvent codes), then lets them go in reverse, as a person types a shortcut. */
    fun press(vararg keys: Int) {
        keys.forEach { robot.keyPress(it); robot.delay(40) }
        keys.reversed().forEach { robot.keyRelease(it); robot.delay(40) }
        robot.delay(400)
    }
}
