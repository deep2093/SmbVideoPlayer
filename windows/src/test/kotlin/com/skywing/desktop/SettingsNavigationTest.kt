package com.skywing.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** M3 item 7 (M3 design brief 5.6): Back, Esc, the mouse back button and Settings again return to the list. */
class SettingsNavigationTest {
    @Test fun backClosesTheOpenPageWhenTheListIsHidden() {
        val nav = SettingsNavigation()
        nav.open = "Playback"
        assertTrue(nav.back(listShown = false))
        assertNull(nav.open)
    }

    @Test fun backOnTheListIsLeftToTheShell() {
        val nav = SettingsNavigation()
        assertFalse(nav.back(listShown = false))
    }

    @Test fun withTwoPanesTheListStaysAndBackKeepsThePage() {
        val nav = SettingsNavigation()
        nav.open = "Playback"
        assertFalse(nav.back(listShown = true))
        assertEquals("Playback", nav.open)
    }

    /* Small batch polish (owner, 2026-12-01: "no back button in setting still"). */

    private val first = SETTINGS_GROUPS.first().pages.first().title

    @Test fun twoPanesBackGoesToThePageBeforeThenLeavesItToTheShell() {
        val nav = SettingsNavigation()
        nav.openPage("Appearance")
        nav.openPage("Playback")

        assertTrue(nav.back(listShown = true))
        assertEquals("Appearance", nav.open)
        assertTrue(nav.back(listShown = true))
        assertNull(nav.open, "the first page, which two panes show unasked")
        assertFalse(nav.back(listShown = true), "nothing before: the shell leaves Settings")
    }

    @Test fun openingThePageAlreadyShownAddsNothingToGoBackTo() {
        val nav = SettingsNavigation()
        nav.openPage("Playback")
        nav.openPage("Playback")
        assertTrue(nav.back(listShown = true))
        assertNull(nav.open)
        assertFalse(nav.back(listShown = true))
    }

    // Review fix (owner's yes, 2026-12-01): two panes show the first page unasked, so choosing its row adds nothing to
    // go back to; a Back that stayed on the same page looked dead.
    @Test fun choosingTheFirstPagesRowAddsNothingToGoBackTo() {
        val nav = SettingsNavigation()
        nav.openPage(first)
        assertNull(nav.backLabel(listShown = true, leaveTo = null), "no arrow back to the page already shown")
        assertFalse(nav.back(listShown = true), "Back leaves Settings instead of staying on the same page")
        nav.openPage("Appearance")
        assertTrue(nav.back(listShown = true))
        assertEquals(first, nav.open)
    }

    @Test fun theArrowIsNamedForWhereItGoes() {
        val nav = SettingsNavigation()
        assertEquals("Back to Home", nav.backLabel(listShown = true, leaveTo = "Home"))
        assertNull(nav.backLabel(listShown = true, leaveTo = null), "nowhere to go: no arrow")
        nav.openPage("Appearance")
        assertEquals("Back to $first", nav.backLabel(listShown = true, leaveTo = "Home"))
        nav.openPart("Themes")
        assertEquals("Back to Appearance", nav.backLabel(listShown = true, leaveTo = "Home"))
    }

    @Test fun onePaneKeepsItsNames() {
        val nav = SettingsNavigation()
        nav.openPage("Playback")
        assertEquals("Back to Settings", nav.backLabel(listShown = false, leaveTo = "Home"))
        nav.openPart("Smoothing")
        assertEquals("Back to Playback", nav.backLabel(listShown = false, leaveTo = "Home"))
    }

    @Test fun backToTheListInOnePaneForgetsThePagesBefore() {
        val nav = SettingsNavigation()
        nav.openPage("Appearance")
        nav.openPage("Playback")
        assertTrue(nav.back(listShown = false))
        assertNull(nav.open)
        // Widened to two panes now: nothing left to go back to.
        assertFalse(nav.back(listShown = true))
    }
}
