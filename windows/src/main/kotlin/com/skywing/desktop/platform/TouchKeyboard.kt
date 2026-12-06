package com.skywing.desktop.platform

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import java.awt.Window
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What text boxes tell the touch keyboard (spec 6.2–6.5). Called on the screen thread; nothing here waits. */
internal interface TouchKeyboardControl {
    /** The keyboard's rectangle on the screen while a box has the cursor and the keyboard is open; null otherwise. */
    val position: State<ScreenRect?>

    /** A box in [window] got the cursor because of [cause]; [secret] when it holds a password. */
    fun gotCursor(window: Window?, cause: FocusCause, secret: Boolean)

    /**
     * A press inside the box that already has the cursor: it reopens a keyboard closed meanwhile, and sets the password
     * scope again ([secret]) after the window was left and came back, which Compose doesn't report.
     */
    fun pressedInBox(window: Window?, cause: FocusCause, secret: Boolean)

    /** The box lost the cursor; the keyboard closes if no box gets it within 150 ms. */
    fun lostCursor()

    /** The box with the cursor now shows (or hides) its password. */
    fun secretChanged(secret: Boolean)

    /** Enter searched or submitted: the keyboard closes now. */
    fun enterUsed()

    /** [window] closed, was minimised or lost the focus; like [lostCursor] when the box with the cursor is in it. */
    fun windowGone(window: Window)
}

/** The keyboard where there is none (previews, tests, any window without one): does nothing. */
internal object NoTouchKeyboard : TouchKeyboardControl {
    private val none = mutableStateOf<ScreenRect?>(null)
    override val position: State<ScreenRect?> get() = none
    override fun gotCursor(window: Window?, cause: FocusCause, secret: Boolean) = Unit
    override fun pressedInBox(window: Window?, cause: FocusCause, secret: Boolean) = Unit
    override fun lostCursor() = Unit
    override fun secretChanged(secret: Boolean) = Unit
    override fun enterUsed() = Unit
    override fun windowGone(window: Window) = Unit
}

internal val LocalTouchKeyboard = staticCompositionLocalOf<TouchKeyboardControl> { NoTouchKeyboard }

/** The window a box is in, for `TryShow` and for closing with the window; each dialog window provides its own. */
internal val LocalKeyboardWindow = staticCompositionLocalOf<Window?> { null }

/**
 * The touch keyboard for the whole app (spec 6.1–6.5). Decides on [worker] whether a box opens it ([shouldOpen] with
 * the setting read at each decision), opens and closes it through [opener], keeps the password scope with the box, and
 * reads the keyboard's position every 200 ms only while a box has the cursor. State changes happen on [scope]'s thread
 * (the screen thread); every Windows call happens on [worker], in order.
 */
internal class TouchKeyboard(
    private val scope: CoroutineScope,
    private val windows: KeyboardWindows = WindowsKeyboard,
    private val preferences: KeyboardPreferences = KeyboardPreferences(),
    private val handheld: () -> HandheldFacts = WindowsHandheld::read,
    private val handleOf: (Window) -> Long = ::windowHandle,
    private val focusHandle: () -> Long? = ::focusedHandle,
    private val worker: CoroutineDispatcher = keyboardThread(),
    private val opener: KeyboardOpener = KeyboardOpener(windows),
) : TouchKeyboardControl {
    private val current = mutableStateOf<ScreenRect?>(null)
    override val position: State<ScreenRect?> get() = current

    private var boxHasCursor = false
    private var cursorWindow: Window? = null
    private var cursorHandle = 0L
    /** The focused window told it holds a password, to be told back when the cursor leaves. */
    private var passwordIn: Long? = null
    private var closeJob: Job? = null
    private var pollJob: Job? = null
    /** Whether the last tap's open may still be repeated once ([closedByOthers]). */
    private var reopenLeft = false

    override fun gotCursor(window: Window?, cause: FocusCause, secret: Boolean) {
        hasCursor(window)
        secretChanged(secret)
        requestOpen(cause)
    }

    override fun pressedInBox(window: Window?, cause: FocusCause, secret: Boolean) {
        hasCursor(window)
        secretChanged(secret)
        requestOpen(cause)
    }

    override fun lostCursor() {
        clearPassword()
        boxHasCursor = false
        closeJob?.cancel()
        closeJob = scope.launch {
            delay(CLOSE_AFTER_MS)
            if (!boxHasCursor) {
                stopPoll()
                close()
            }
        }
    }

    override fun secretChanged(secret: Boolean) {
        if (!secret) return clearPassword()
        if (passwordIn != null) return
        val handle = focusHandle() ?: return
        passwordIn = handle
        scope.launch(worker) { windows.passwordScope(handle, true) }
    }

    override fun enterUsed() {
        closeJob?.cancel()
        close()
    }

    override fun windowGone(window: Window) {
        if (boxHasCursor && window === cursorWindow) lostCursor()
    }

    /**
     * Stops the poll and closes a keyboard SkyWing opened, then ends the keyboard's thread. It waits for that close (up
     * to [EXIT_WAIT_MS]): the thread is a daemon, so SkyWing's exit would otherwise leave its keyboard on screen.
     */
    fun dispose() {
        closeJob?.cancel()
        pollJob?.cancel()
        val thread = worker as? ExecutorCoroutineDispatcher ?: return
        val handle = cursorHandle
        runCatching { thread.executor.execute { runCatching { opener.close(handle) } } }
        thread.close()
        runCatching { (thread.executor as? ExecutorService)?.awaitTermination(EXIT_WAIT_MS, TimeUnit.MILLISECONDS) }
    }

    private fun hasCursor(window: Window?) {
        closeJob?.cancel()
        closeJob = null
        boxHasCursor = true
        cursorWindow = window
        cursorHandle = window?.let(handleOf) ?: 0L
        startPoll()
    }

    private fun requestOpen(cause: FocusCause) {
        val handle = cursorHandle
        reopenLeft = true
        scope.launch(worker) {
            if (!shouldOpen(preferences.setting(), cause) { handheld().handheld }) return@launch
            openNow(handle, again = false)
        }
    }

    /** Opens the keyboard through [opener] and logs how; on [worker]. */
    private fun openNow(handle: Long, again: Boolean) {
        val result = opener.open(handle)
        val what = if (again) "opened again" else "opened"
        when {
            result.way != null -> log("$what by the ${result.way.name.lowercase()} way in ${result.millis} ms")
            !result.opened -> log("did not open in ${result.millis} ms")
        }
    }

    /**
     * The keyboard SkyWing opened was closed by someone else [afterMs] after it opened. On the OneXPlayer 3 Windows hides
     * the one the documented way opened as a box gets the cursor, about half a second after it shows (M5 hand checks);
     * so within [REOPEN_WITHIN_MS], while the box still has the cursor, it opens once more for that tap, the other way,
     * which then goes first. Later, it was the user.
     */
    private fun closedByOthers(afterMs: Long) {
        log("closed by Windows or the user $afterMs ms after opening")
        if (afterMs > REOPEN_WITHIN_MS || !boxHasCursor || !reopenLeft) return
        reopenLeft = false
        val handle = cursorHandle
        scope.launch(worker) {
            opener.preferOtherWay()
            openNow(handle, again = true)
        }
    }

    private fun close() {
        val handle = cursorHandle
        scope.launch(worker) {
            val start = System.nanoTime()
            if (opener.close(handle)) log("closed in ${(System.nanoTime() - start) / 1_000_000} ms")
        }
    }

    private fun clearPassword() {
        val handle = passwordIn ?: return
        passwordIn = null
        scope.launch(worker) { windows.passwordScope(handle, false) }
    }

    private fun startPoll() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                val (seen, closedAfter) = withContext(worker) { windows.position().let { it to opener.seen(it) } }
                current.value = seen?.takeUnless { it.isEmpty }
                if (closedAfter != null) closedByOthers(closedAfter)
                delay(POLL_MS)
            }
        }
    }

    private fun stopPoll() {
        pollJob?.cancel()
        pollJob = null
        current.value = null
    }

    private fun log(what: String) = System.err.println("Touch keyboard: $what")

    internal companion object {
        const val CLOSE_AFTER_MS = 150L
        const val POLL_MS = 200L
        /** How soon after opening a close by someone else is taken for Windows' and undone, once. */
        const val REOPEN_WITHIN_MS = 1_000L
        /** The longest SkyWing's exit waits for its keyboard to close (a hide's 300 ms, then the backup's 500 ms). */
        const val EXIT_WAIT_MS = 1_000L
    }
}

/** The touch keyboard's own thread: one daemon thread, with COM set up before its first task. */
internal fun keyboardThread(): ExecutorCoroutineDispatcher =
    Executors.newSingleThreadExecutor { task ->
        Thread({
            WindowsKeyboard.initThread()
            task.run()
        }, "SkyWing touch keyboard").apply { isDaemon = true }
    }.asCoroutineDispatcher()
