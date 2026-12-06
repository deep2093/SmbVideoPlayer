package com.skywing.desktop.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Opening and closing the touch keyboard (spec 6.1): Windows' documented way first, its "yes" not trusted, the backup
 * toggle only while the keyboard is known to be closed, the way that worked remembered, and only SkyWing's own keyboard
 * ever closed.
 */
class KeyboardOpenerTest {
    private var time = 0L

    private fun opener(windows: FakeKeyboardWindows) = KeyboardOpener(windows, now = { time }, pause = { time += it })

    @Test fun alreadyOpenIsLeftAloneAndNotOurs() {
        val windows = FakeKeyboardWindows().apply { open = true }
        val opener = opener(windows)
        assertEquals(Opened(true, null, 0), opener.open(WINDOW))
        assertTrue(windows.calls.isEmpty())
        assertFalse(opener.ours)
    }

    @Test fun documentedWayThatWorksIsRemembered() {
        val windows = FakeKeyboardWindows(documentedOpensAfter = 2)
        val opener = opener(windows)
        val opened = opener.open(WINDOW)
        assertTrue(opened.opened)
        assertEquals(Way.DOCUMENTED, opened.way)
        assertEquals(Way.DOCUMENTED, opener.remembered)
        assertEquals(listOf("tryShow"), windows.calls)
        assertTrue(opener.ours)
    }

    @Test fun documentedYesIsNotTrusted() {
        val windows = FakeKeyboardWindows(documentedOpensAfter = null)
        val opener = opener(windows)
        val opened = opener.open(WINDOW)
        assertEquals(listOf("tryShow", "toggle"), windows.calls)
        assertEquals(Way.BACKUP, opened.way)
        assertEquals(Way.BACKUP, opener.remembered)
        assertTrue(time >= 300, "the documented way had its 300 ms")
    }

    @Test fun rememberedBackupSkipsTheDocumentedWay() {
        val windows = FakeKeyboardWindows(documentedOpensAfter = null)
        val opener = opener(windows)
        opener.open(WINDOW)
        assertTrue(opener.close(WINDOW))
        windows.calls.clear()
        val opened = opener.open(WINDOW)
        assertEquals(listOf("toggle"), windows.calls)
        assertEquals(Way.BACKUP, opened.way)
    }

    @Test fun toggleOnlyWhileClosed() {
        // The first read, six reads in the 300 ms wait, then the read just before the toggle: it opens there.
        val windows = FakeKeyboardWindows(documentedOpensAfter = 7)
        val opened = opener(windows).open(WINDOW)
        assertEquals(listOf("tryShow"), windows.calls)
        assertEquals(Way.DOCUMENTED, opened.way)
    }

    @Test fun positionUnknownNeverToggles() {
        val windows = FakeKeyboardWindows(documentedOpensAfter = null).apply { known = false }
        val opened = opener(windows).open(WINDOW)
        assertEquals(listOf("tryShow"), windows.calls)
        assertEquals(Opened(false, null, opened.millis), opened)
    }

    @Test fun startsTheKeyboardProgramOnlyWhenNeeded() {
        val windows = FakeKeyboardWindows(documentedOpensAfter = null, reachable = false)
        val opened = opener(windows).open(WINDOW)
        assertEquals(listOf("tryShow", "toggle", "start", "toggle"), windows.calls)
        assertEquals(Way.BACKUP, opened.way)

        val stuck = FakeKeyboardWindows(documentedOpensAfter = null, reachable = false, reachableAfterStart = false)
        val failed = opener(stuck).open(WINDOW)
        assertFalse(failed.opened)
        assertNull(failed.way)
    }

    @Test fun aKeyboardTheStartedProgramShowsIsNotToggledAway() {
        val windows = FakeKeyboardWindows(documentedOpensAfter = null, reachable = false, startShows = true)
        val opened = opener(windows).open(WINDOW)
        assertEquals(listOf("tryShow", "toggle", "start"), windows.calls, "the position is read again after the start")
        assertTrue(opened.opened)
        assertTrue(windows.open)
    }

    @Test fun closeOnlyOurs() {
        val windows = FakeKeyboardWindows().apply { open = true }
        val opener = opener(windows)
        opener.open(WINDOW)
        assertFalse(opener.close(WINDOW))
        assertTrue(windows.calls.isEmpty())
        assertTrue(windows.open)
    }

    @Test fun closeUsesTryHideThenGuardedToggle() {
        val windows = FakeKeyboardWindows(hideClosesAfter = null)
        val opener = opener(windows)
        opener.open(WINDOW)
        windows.calls.clear()
        assertTrue(opener.close(WINDOW))
        assertEquals(listOf("tryHide", "toggle"), windows.calls)
        assertFalse(windows.open)
        assertFalse(opener.ours)
    }

    @Test fun userClosedItThemselves() {
        val windows = FakeKeyboardWindows()
        val opener = opener(windows)
        opener.open(WINDOW)
        opener.seen(ScreenRect(0, 0, 0, 0))
        assertFalse(opener.ours)
        windows.calls.clear()
        assertFalse(opener.close(WINDOW))
        assertTrue(windows.calls.isEmpty())
    }

    @Test fun seenSaysHowLongAfterOpeningSomeoneElseClosedIt() {
        val windows = FakeKeyboardWindows()
        val opener = opener(windows)
        opener.open(WINDOW)
        val openedAt = time
        time += 300
        assertNull(opener.seen(FakeKeyboardWindows.OPEN), "still open")
        time += 200
        assertEquals(500L, opener.seen(FakeKeyboardWindows.CLOSED))
        assertFalse(opener.ours)
        assertNull(opener.seen(FakeKeyboardWindows.CLOSED), "only once, and only SkyWing's own keyboard")
        assertEquals(500L, time - openedAt)
    }

    @Test fun theWayWindowsUndidGoesSecondNextTime() {
        val windows = FakeKeyboardWindows()
        val opener = opener(windows)
        assertEquals(Way.DOCUMENTED, opener.open(WINDOW).way)
        windows.open = false
        opener.seen(FakeKeyboardWindows.CLOSED)
        opener.preferOtherWay()
        windows.calls.clear()
        assertEquals(Way.BACKUP, opener.open(WINDOW).way)
        assertEquals(listOf("toggle"), windows.calls, "straight to the backup")

        windows.open = false
        opener.seen(FakeKeyboardWindows.CLOSED)
        opener.preferOtherWay()
        windows.calls.clear()
        assertEquals(Way.DOCUMENTED, opener.open(WINDOW).way)
        assertEquals(listOf("tryShow"), windows.calls, "and back, if Windows undoes the backup too")
    }

    private companion object {
        const val WINDOW = 0x1234L
    }
}
