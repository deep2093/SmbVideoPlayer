package com.skywing.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import java.awt.event.KeyEvent
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Settings › Keyboard shortcuts (next build Part 3, board 9), made from the same list the keys use. */
class KeyboardShortcutsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun eachPlayerKeyIsFoundByItsKeyCodes() {
        PlayerKey.entries.forEach { key -> key.keyCodes.forEach { assertEquals(key, playerKeyFor(it), "code $it") } }
        val codes = PlayerKey.entries.flatMap { it.keyCodes }
        assertEquals(codes.size, codes.toSet().size)
        assertEquals(PlayerKey.STOP, playerKeyFor(KeyEvent.VK_S))
        assertEquals(PlayerKey.PLAY_PAUSE, playerKeyFor(KeyEvent.VK_K))
        assertNull(playerKeyFor(KeyEvent.VK_Q))
    }

    @Test fun thePlayerGroupIsMadeFromThePlayerKeysAndListsStop() {
        val player = SHORTCUT_GROUPS.single { it.name == "Player" }
        assertEquals(PlayerKey.entries.map { Shortcut(it.keys, it.what) }, player.rows.take(PlayerKey.entries.size))
        assertTrue(Shortcut(listOf("S"), "Stop") in player.rows)
        assertTrue(Shortcut(listOf("Esc"), "Leave full screen") in player.rows)
    }

    // Each listed key is the one its handler answers to, so the page can't promise a key that does nothing.
    @Test fun everyListedKeyIsRecognisedByItsHandler() {
        val checks: Map<String, () -> Boolean> = mapOf(
            "Alt+←" to { isAltBack(KeyEvent.VK_LEFT, alt = true, ctrl = false, shift = false, meta = false) },
            "Ctrl+F" to { isSearchKey(Key.F, ctrl = true, alt = false, shift = false) },
            "Ctrl+Space" to { isSelectKey(Key.Spacebar, ctrl = true, alt = false, shift = false) },
            "F2" to { cardKeyShortcut(Key.F2, alt = false, shift = false) == "F2" },
            "Alt+Enter" to { cardKeyShortcut(Key.Enter, alt = true, shift = false) == "Alt+Enter" },
            "Del" to { cardKeyShortcut(Key.Delete, alt = false, shift = false) == "Del" },
            "Shift+F10" to { cardKeyShortcut(Key.F10, alt = false, shift = true) == MENU_KEY },
            "Ctrl+=" to { viewKeyAction(Key.Equals, ctrl = true, inTextField = false) == 1 },
            "Ctrl+-" to { viewKeyAction(Key.Minus, ctrl = true, inTextField = false) == -1 },
            "Ctrl+0" to { viewKeyAction(Key.Zero, ctrl = true, inTextField = false) == 0 },
        )
        val listed = SHORTCUT_GROUPS.flatMap { group -> group.rows.flatMap { it.keys } }.toSet()
        checks.forEach { (key, check) ->
            assertTrue(key in listed, "$key is not on the page")
            assertTrue(check(), "$key isn't what its handler answers to")
        }
        val review = SHORTCUT_GROUPS.single { it.name == "Review window" }.rows
        assertEquals(listOf(listOf("1", "to", "9"), listOf("S"), listOf("Esc")), review.map { it.keys })
        assertEquals(ReviewKey.Use(0), reviewKeyAction(Key.One, people = 9))
        assertEquals(ReviewKey.Use(8), reviewKeyAction(Key.Nine, people = 9))
        assertEquals(ReviewKey.Skip, reviewKeyAction(Key.S, people = 1))
        assertEquals(ReviewKey.Close, reviewKeyAction(Key.Escape, people = 1))
    }

    @Test fun aFilterKeepsTheRowsThatMatch() {
        assertEquals(listOf(ShortcutGroup("Player", listOf(Shortcut(listOf("S"), "Stop")))), filterShortcuts("stop"))
        assertEquals(SHORTCUT_GROUPS, filterShortcuts("  "))
        // A group's name keeps the whole group.
        assertEquals(SHORTCUT_GROUPS.filter { it.name == "Review window" }, filterShortcuts("review"))
        assertTrue(filterShortcuts("zzzz").isEmpty())
    }

    @Test fun thePageShowsEveryGroupAndFiltersAsYouType() {
        compose.setContent { Column { ShortcutsPage() } }
        SHORTCUT_GROUPS.forEach { compose.onNodeWithText(it.name).assertExists() }
        // Small batch (owner, 2026-12-01): the filter is a search icon until it is opened.
        compose.onNodeWithContentDescription("Filter shortcuts").assertDoesNotExist()
        compose.onNodeWithText("Filter shortcuts").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Filter shortcuts").performTextInput("stop")
        compose.waitForIdle()
        compose.onNodeWithText("Stop").assertExists()
        compose.onNodeWithText("Everywhere").assertDoesNotExist()
        compose.onNodeWithContentDescription("Filter shortcuts").performTextInput("zzzz")
        compose.waitForIdle()
        compose.onNodeWithText("No shortcuts match").assertExists()
    }

    // Pictures 2026-12-01: from 680 to 1280 dp windows the page is about 640 dp wide, and two columns squeezed what
    // each key does into three lines. Two columns only where each has room.
    @Test fun twoColumnsOnlyWhereEachHasRoom() {
        var width by mutableStateOf(640.dp)
        compose.setContent { Box(Modifier.width(width)) { Column { ShortcutsPage() } } }
        fun left(name: String) = compose.onNodeWithText(name).getUnclippedBoundsInRoot().left
        assertEquals(left("Everywhere"), left("Player"))
        width = 800.dp
        compose.waitForIdle()
        assertTrue(left("Player") > left("Everywhere"))
    }
}
