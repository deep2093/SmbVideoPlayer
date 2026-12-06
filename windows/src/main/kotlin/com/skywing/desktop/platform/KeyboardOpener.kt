package com.skywing.desktop.platform

/** A rectangle on the screen in pixels, as Windows reports the touch keyboard; empty while it is closed. */
internal data class ScreenRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val isEmpty: Boolean get() = right <= left || bottom <= top
}

/** The Windows calls the touch keyboard needs (`WindowsKeyboard`); tests play them back. */
internal interface KeyboardWindows {
    /** Where the keyboard is (`IFrameworkInputPane::Location`): empty while closed, null when Windows can't say. */
    fun position(): ScreenRect?

    /** Windows' documented way (`IInputPane2::TryShow` for [window]). Its answer is not trusted. */
    fun tryShow(window: Long): Boolean

    /** `IInputPane2::TryHide` for [window]. */
    fun tryHide(window: Long): Boolean

    /** The backup (`ITipInvocation::Toggle`): opens a closed keyboard and closes an open one. False when it can't be reached. */
    fun toggle(): Boolean

    /** Starts Windows' keyboard program (TabTip), which the backup needs; returns at once. */
    fun startProgram()

    /** Tells Windows the box with the cursor in [focusWindow] holds a password, or no longer does. */
    fun passwordScope(focusWindow: Long, password: Boolean)
}

internal enum class Way { DOCUMENTED, BACKUP }

/** What an open did: whether the keyboard is open now, the way that opened it (null: it was open already, or none), and how long it took. */
internal data class Opened(val opened: Boolean, val way: Way?, val millis: Long)

/**
 * Opens and closes the touch keyboard (spec 6.1). Windows' documented way goes first and only the keyboard's position
 * says whether it worked; the backup toggle is used only while the position says the keyboard is closed. The way that
 * worked is remembered for the rest of the run, and a way Windows undoes right after it opened goes second
 * ([preferOtherWay]). Only a keyboard SkyWing opened ([ours]) is ever closed. Calls Windows
 * and waits, so it runs on the keyboard's own thread, never on the screen thread.
 */
internal class KeyboardOpener(
    private val windows: KeyboardWindows,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val pause: (Long) -> Unit = Thread::sleep,
) {
    /** Whether the open keyboard is one SkyWing opened. */
    var ours: Boolean = false
        private set

    /** The way that opened the keyboard last, tried first next time. */
    var remembered: Way? = null
        private set

    fun open(window: Long): Opened {
        val start = now()
        val first = windows.position()
        if (first != null && !first.isEmpty) return Opened(true, null, now() - start)
        if (remembered != Way.BACKUP) {
            windows.tryShow(window)
            if (waitFor(open = true, DOCUMENTED_WAIT_MS)) return opened(Way.DOCUMENTED, start)
        }
        // Read once more just before the toggle: it must never close a keyboard that has just opened.
        val before = windows.position() ?: return Opened(false, null, now() - start)
        if (!before.isEmpty) return opened(Way.DOCUMENTED, start)
        if (!windows.toggle()) {
            // The keyboard program isn't running: start it, then read again, since starting it can show the keyboard.
            windows.startProgram()
            pause(START_WAIT_MS)
            val started = windows.position() ?: return Opened(false, null, now() - start)
            if (!started.isEmpty) return opened(Way.BACKUP, start)
            if (!windows.toggle()) return Opened(false, null, now() - start)
        }
        return if (waitFor(open = true, BACKUP_WAIT_MS)) opened(Way.BACKUP, start) else Opened(false, null, now() - start)
    }

    /** Closes the keyboard if SkyWing opened it; true when it did something. */
    fun close(window: Long): Boolean {
        if (!ours) return false
        ours = false
        val now = windows.position()
        if (now != null && now.isEmpty) return true
        windows.tryHide(window)
        if (waitFor(open = false, HIDE_WAIT_MS)) return true
        val still = windows.position()
        if (still != null && !still.isEmpty && windows.toggle()) waitFor(open = false, BACKUP_WAIT_MS)
        return true
    }

    /**
     * A position read elsewhere: a closed keyboard is no longer SkyWing's (Windows or the user closed it). Returns how
     * many ms after SkyWing opened it that was, once; null when the keyboard is open or wasn't SkyWing's.
     */
    fun seen(position: ScreenRect?): Long? {
        if (position == null || !position.isEmpty || !ours) return null
        ours = false
        return now() - openedAt
    }

    /**
     * Windows closed the keyboard the [remembered] way had just opened: the other way goes first from now on, for this
     * run. On the OneXPlayer 3 Windows hides a keyboard the documented way opened as a box gets the cursor (M5 hand
     * check); the backup's keyboard is the one Windows' own keyboard button opens.
     */
    fun preferOtherWay() {
        remembered = if (remembered == Way.BACKUP) Way.DOCUMENTED else Way.BACKUP
    }

    /** When SkyWing last opened the keyboard ([now]'s ms), for [seen]. */
    private var openedAt = 0L

    private fun opened(way: Way, start: Long): Opened {
        ours = true
        remembered = way
        openedAt = now()
        return Opened(true, way, openedAt - start)
    }

    /** Reads the position every [CHECK_MS] until it says [open], for at most [limitMs]. */
    private fun waitFor(open: Boolean, limitMs: Long): Boolean {
        var waited = 0L
        while (waited < limitMs) {
            pause(CHECK_MS)
            waited += CHECK_MS
            val position = windows.position() ?: continue
            if (!position.isEmpty == open) return true
        }
        return false
    }

    internal companion object {
        const val DOCUMENTED_WAIT_MS = 300L
        const val BACKUP_WAIT_MS = 500L
        const val HIDE_WAIT_MS = 300L
        const val CHECK_MS = 50L
        /** How long the keyboard program gets to start before the position is read again. */
        const val START_WAIT_MS = 300L
    }
}
