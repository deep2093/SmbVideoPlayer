package com.skywing.desktop.platform

import com.skywing.desktop.platform.FocusCause.FINGER
import com.skywing.desktop.platform.FocusCause.KEY
import com.skywing.desktop.platform.FocusCause.MOUSE
import java.awt.Frame
import java.util.prefs.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The touch keyboard service (spec 6.1–6.2, 6.5): when it opens and closes as boxes get and lose the cursor, the 150 ms
 * grace between boxes, the poll that runs only while a box has the cursor, and the password scope. Windows is played
 * back; time is the test's.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TouchKeyboardTest {
    private val node = Preferences.userRoot().node("com/skywing/desktop/test-touch-" + System.nanoTime())
    private val main = Frame()
    private val dialog = Frame()

    @AfterTest fun cleanUp() {
        node.removeNode()
        main.dispose()
        dialog.dispose()
    }

    private fun TestScope.keyboard(windows: FakeKeyboardWindows, handheld: Boolean = false, clock: () -> Long = { 0L }) = TouchKeyboard(
        scope = backgroundScope,
        windows = windows,
        preferences = KeyboardPreferences(node),
        handheld = { HandheldFacts(handheld, handheld, handheld, null) },
        handleOf = { if (it === main) MAIN else DIALOG },
        focusHandle = { FOCUS },
        worker = StandardTestDispatcher(testScheduler),
        opener = KeyboardOpener(windows, now = clock, pause = {}),
    )

    private val FakeKeyboardWindows.shows get() = calls.count { it == "tryShow" }
    private val FakeKeyboardWindows.hides get() = calls.count { it == "tryHide" }
    private val FakeKeyboardWindows.opens get() = calls.filter { it == "tryShow" || it == "toggle" }

    @Test fun aFingerOpensIt() = runTest {
        val windows = FakeKeyboardWindows()
        val keyboard = keyboard(windows)
        keyboard.gotCursor(main, FINGER, secret = false)
        runCurrent()
        assertEquals(1, windows.shows)
        advanceTimeBy(250)
        runCurrent()
        assertNotNull(keyboard.position.value)
    }

    @Test fun boxToBoxKeepsItOpen() = runTest {
        val windows = FakeKeyboardWindows()
        val keyboard = keyboard(windows)
        keyboard.gotCursor(main, FINGER, secret = false)
        runCurrent()
        keyboard.lostCursor()
        advanceTimeBy(100)
        keyboard.gotCursor(main, FINGER, secret = true)
        advanceTimeBy(500)
        runCurrent()
        assertEquals(0, windows.hides)
    }

    @Test fun leavingClosesAfter150ms() = runTest {
        val windows = FakeKeyboardWindows()
        val keyboard = keyboard(windows)
        keyboard.gotCursor(main, FINGER, secret = false)
        runCurrent()
        keyboard.lostCursor()
        advanceTimeBy(149)
        runCurrent()
        assertEquals(0, windows.hides)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, windows.hides)
        val reads = windows.reads
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(reads, windows.reads, "nothing polls once no box has the cursor")
    }

    @Test fun pressInTheFocusedBoxReopens() = runTest {
        val windows = FakeKeyboardWindows()
        val keyboard = keyboard(windows)
        keyboard.gotCursor(main, FINGER, secret = false)
        runCurrent()
        keyboard.enterUsed()
        runCurrent()
        assertEquals(1, windows.hides)
        keyboard.pressedInBox(main, FINGER, secret = false)
        runCurrent()
        assertEquals(2, windows.shows)
    }

    @Test fun aPressAfterTheWindowCameBackSetsThePasswordScopeAgain() = runTest {
        val windows = FakeKeyboardWindows()
        val keyboard = keyboard(windows)
        keyboard.gotCursor(main, FINGER, secret = true)
        runCurrent()
        keyboard.windowGone(main)
        advanceTimeBy(150)
        runCurrent()
        // Back in the window, Compose kept the box's focus and says nothing; the next press in the box is the signal.
        keyboard.pressedInBox(main, FINGER, secret = true)
        runCurrent()
        assertEquals("scope($FOCUS, true)", windows.calls.last { it.startsWith("scope") })
    }

    @Test fun aBoxInAnotherWindowKeepsItAfterTheDialogGoes() = runTest {
        val windows = FakeKeyboardWindows()
        val keyboard = keyboard(windows)
        keyboard.gotCursor(dialog, FINGER, secret = false)
        runCurrent()
        keyboard.windowGone(dialog)
        advanceTimeBy(100)
        keyboard.gotCursor(main, KEY, secret = false)
        advanceTimeBy(500)
        runCurrent()
        assertEquals(0, windows.hides)

        val alone = FakeKeyboardWindows()
        val other = keyboard(alone)
        other.gotCursor(dialog, FINGER, secret = false)
        runCurrent()
        other.windowGone(dialog)
        advanceTimeBy(150)
        runCurrent()
        assertEquals(1, alone.hides)
    }

    @Test fun windowGoneClosesOnlyOurs() = runTest {
        val users = FakeKeyboardWindows().apply { open = true }
        val keyboard = keyboard(users)
        keyboard.gotCursor(main, FINGER, secret = false)
        runCurrent()
        keyboard.windowGone(main)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(emptyList(), users.calls.filter { it == "tryHide" || it.startsWith("toggle") })

        val ours = FakeKeyboardWindows()
        val second = keyboard(ours)
        second.gotCursor(main, FINGER, secret = false)
        runCurrent()
        second.windowGone(main)
        advanceTimeBy(150)
        runCurrent()
        assertEquals(1, ours.hides)
    }

    @Test fun neverStopsOpeningButStillClosesOurs() = runTest {
        val windows = FakeKeyboardWindows()
        val keyboard = keyboard(windows)
        keyboard.gotCursor(main, FINGER, secret = false)
        runCurrent()
        KeyboardPreferences(node).setSetting(KeyboardSetting.NEVER)
        keyboard.lostCursor()
        keyboard.gotCursor(main, FINGER, secret = false)
        runCurrent()
        assertEquals(1, windows.shows)
        keyboard.lostCursor()
        advanceTimeBy(150)
        runCurrent()
        assertEquals(1, windows.hides)
    }

    @Test fun passwordScopeFollowsTheBox() = runTest {
        val windows = FakeKeyboardWindows()
        val keyboard = keyboard(windows)
        keyboard.gotCursor(main, FINGER, secret = true)
        runCurrent()
        keyboard.secretChanged(false)
        runCurrent()
        keyboard.secretChanged(true)
        runCurrent()
        keyboard.lostCursor()
        runCurrent()
        assertEquals(
            listOf("scope($FOCUS, true)", "scope($FOCUS, false)", "scope($FOCUS, true)", "scope($FOCUS, false)"),
            windows.calls.filter { it.startsWith("scope") },
        )
    }

    @Test fun closingSkyWingClosesItsKeyboardBeforeDisposeReturns() {
        // Real thread and real waits: TryHide does nothing here, so the close takes its 300 ms and then the toggle.
        val windows = FakeKeyboardWindows(hideClosesAfter = null)
        val worker = keyboardThread()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val keyboard = TouchKeyboard(
            scope, windows, KeyboardPreferences(node), { HandheldFacts(false, false, false, null) },
            handleOf = { MAIN }, focusHandle = { FOCUS }, worker = worker, opener = KeyboardOpener(windows),
        )
        try {
            keyboard.gotCursor(main, FINGER, secret = false)
            runBlocking { withContext(worker) {} }
            assertTrue("tryShow" in windows.calls, "it opened: ${windows.calls}")
            keyboard.dispose()
            assertTrue("toggle" in windows.calls, "closed before dispose returned: ${windows.calls}")
        } finally {
            scope.cancel()
        }
    }

    @Test fun windowsClosingItJustAfterItOpenedOpensItOnceMoreTheOtherWay() = runTest {
        // The OneXPlayer 3 hand checks: Windows hid the keyboard the documented way opened about half a second after it
        // showed, each time a tap moved the cursor into a box; a second open stayed.
        val windows = FakeKeyboardWindows()
        val keyboard = keyboard(windows, clock = { testScheduler.currentTime })
        keyboard.gotCursor(main, FINGER, secret = false)
        runCurrent()
        advanceTimeBy(250)
        runCurrent()
        assertNotNull(keyboard.position.value)
        windows.open = false
        advanceTimeBy(200)
        runCurrent()
        assertEquals(listOf("tryShow", "toggle"), windows.opens, "opened once more, the backup way")
        advanceTimeBy(250)
        runCurrent()
        assertNotNull(keyboard.position.value)
        windows.open = false
        advanceTimeBy(400)
        runCurrent()
        assertEquals(listOf("tryShow", "toggle"), windows.opens, "only once for each tap")
    }

    @Test fun theNextTapUsesTheWayThatStayed() = runTest {
        val windows = FakeKeyboardWindows()
        val keyboard = keyboard(windows, clock = { testScheduler.currentTime })
        keyboard.gotCursor(main, FINGER, secret = false)
        runCurrent()
        advanceTimeBy(250)
        runCurrent()
        windows.open = false
        advanceTimeBy(450)
        runCurrent()
        keyboard.enterUsed()
        advanceTimeBy(300)
        runCurrent()
        keyboard.pressedInBox(main, FINGER, secret = false)
        runCurrent()
        assertEquals(listOf("tryShow", "toggle", "toggle"), windows.opens)
    }

    @Test fun aKeyboardClosedMoreThanASecondAfterOpeningStaysClosed() = runTest {
        val windows = FakeKeyboardWindows()
        val keyboard = keyboard(windows, clock = { testScheduler.currentTime })
        keyboard.gotCursor(main, FINGER, secret = false)
        runCurrent()
        advanceTimeBy(1_100)
        runCurrent()
        windows.open = false
        advanceTimeBy(400)
        runCurrent()
        assertEquals(1, windows.shows)
    }

    @Test fun enterClosingItIsNotUndone() = runTest {
        val windows = FakeKeyboardWindows()
        val keyboard = keyboard(windows, clock = { testScheduler.currentTime })
        keyboard.gotCursor(main, FINGER, secret = false)
        runCurrent()
        // The box keeps the cursor; SkyWing closed the keyboard itself.
        keyboard.enterUsed()
        advanceTimeBy(600)
        runCurrent()
        assertEquals(1, windows.hides)
        assertEquals(1, windows.shows)
    }

    @Test fun mouseOpensOnlyOnAHandheld() = runTest {
        val laptop = FakeKeyboardWindows()
        keyboard(laptop, handheld = false).gotCursor(main, MOUSE, secret = false)
        runCurrent()
        assertEquals(0, laptop.shows)

        val handheld = FakeKeyboardWindows()
        keyboard(handheld, handheld = true).gotCursor(main, MOUSE, secret = false)
        runCurrent()
        assertEquals(1, handheld.shows)
    }

    private companion object {
        const val MAIN = 11L
        const val DIALOG = 22L
        const val FOCUS = 77L
    }
}
