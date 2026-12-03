package com.skywing.desktop.platform

/**
 * The Windows keyboard calls, played back: a show, a hide or a toggle takes effect after a set number of later
 * position reads (null: never). Records every call except position reads.
 */
internal class FakeKeyboardWindows(
    var documentedOpensAfter: Int? = 1,
    var toggleTakes: Int? = 1,
    var hideClosesAfter: Int? = 1,
    /** Whether ITipInvocation answers without starting the keyboard program, and after starting it. */
    var reachable: Boolean = true,
    var reachableAfterStart: Boolean = true,
    /** Whether starting the keyboard program shows the keyboard by itself (some Windows builds do). */
    var startShows: Boolean = false,
) : KeyboardWindows {
    var open = false
    var known = true
    var reads = 0
    val calls = mutableListOf<String>()
    private var change: Pair<Int, Boolean>? = null

    override fun position(): ScreenRect? {
        reads++
        change?.let { (at, value) ->
            if (reads >= at) {
                open = value
                change = null
            }
        }
        if (!known) return null
        return if (open) OPEN else CLOSED
    }

    override fun tryShow(window: Long): Boolean {
        calls += "tryShow"
        documentedOpensAfter?.let { change = reads + it to true }
        return true
    }

    override fun tryHide(window: Long): Boolean {
        calls += "tryHide"
        hideClosesAfter?.let { change = reads + it to false }
        return true
    }

    override fun toggle(): Boolean {
        calls += "toggle"
        if (!reachable) return false
        val goal = !open
        toggleTakes?.let { change = reads + it to goal }
        return true
    }

    override fun startProgram() {
        calls += "start"
        reachable = reachableAfterStart
        if (startShows) change = reads + 1 to true
    }

    override fun passwordScope(focusWindow: Long, password: Boolean) {
        calls += "scope($focusWindow, $password)"
    }

    companion object {
        /** The OneXPlayer 3's floating keyboard, as the check saw it (spec section 3). */
        val OPEN = ScreenRect(597, 536, 1323, 1136)
        val CLOSED = ScreenRect(0, 0, 0, 0)
    }
}
