package com.skywing.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.nio.file.Files
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Search in Settings (next build Part 3, board 4): every setting by its name, words or place, and a result opens it. */
@OptIn(ExperimentalTestApi::class)
class SettingsSearchTest {
    @get:Rule val compose = createComposeRule()

    private val folder = Files.createTempDirectory("skywing-settingssearch")

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    @Test fun portraitFindsTheArtworkSettingsTitlesFirst() {
        assertEquals(
            listOf(
                "Allow internet portraits", "Portraits on folders", "Portraits on videos", "How portraits are chosen",
                "Look up portraits now", "Clear looked-up portraits", "Review matches",
            ),
            searchSettings("portrait").map { it.title },
        )
    }

    @Test fun everyTypedWordMustMatch() {
        assertEquals("Let VRR control refresh (fullscreen)", searchSettings("vrr").first().title)
        assertEquals(listOf("Portraits on videos"), searchSettings("portraits videos").map { it.title })
        // The place counts too: "artwork thumbnails" is the Thumbnails part of Artwork.
        assertTrue(searchSettings("artwork thumbnails").any { it.title == "Thumbnails" })
        assertTrue(searchSettings("  ").isEmpty())
        assertTrue(searchSettings("zzzz").isEmpty())
    }

    @Test fun idsAreUniqueAndEveryPlaceIsAPage() {
        assertEquals(SETTINGS_INDEX.size, SETTINGS_INDEX.map { it.id }.toSet().size)
        val pages = SETTINGS_GROUPS.flatMap { it.pages }.filterNot { it.later }.map { it.title }
        SETTINGS_INDEX.forEach { entry ->
            assertTrue(entry.page in pages, "${entry.id}: no page ${entry.page}")
            entry.part?.let { assertTrue(it in ARTWORK_PARTS, "${entry.id}: no part $it") }
        }
        assertEquals("Artwork › Online matching", SETTINGS_INDEX.single { it.id == "allow-internet-portraits" }.place)
    }

    // Every setting the index names is marked on its page, and every mark is in the index, so a result always has
    // somewhere to land. Read from the source: a page shows some settings only in some states (artwork on, consent).
    @Test fun everyEntryHasItsAnchorAndEveryAnchorIsInTheIndex() {
        val anchor = Regex("""SettingAnchor\("([a-z0-9-]+)"""")
        val used = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }
            .flatMap { file -> anchor.findAll(file.readText()).map { it.groupValues[1] } }.toList()
        assertTrue(used.isNotEmpty(), "no SettingAnchor found under src/main/kotlin")
        assertEquals(used.size, used.toSet().size, "an anchor is used twice: $used")
        // A row that opens a popup (Reset SkyWing) has no page: its result opens the popup.
        val popups = SETTINGS_GROUPS.flatMap { it.pages }.filter { it.dialog }.map { it.title }
        assertEquals(SETTINGS_INDEX.filterNot { it.page in popups }.map { it.id }.sorted(), used.sorted())
    }

    @Test fun searchingResetFindsItAndItOpensThePopup() {
        val entry = searchSettings("reset skywing").first()
        assertEquals("Reset SkyWing", entry.title)
        // Pictures 2026-12-01: its place said "Reset SkyWing" again; the row lives in Help.
        assertEquals("Help", entry.place)
        val nav = SettingsNavigation()
        nav.openSetting(entry)
        assertTrue(nav.askReset)
        assertNull(nav.open)
        assertNull(nav.target)
    }

    private fun list(nav: SettingsNavigation = SettingsNavigation()): SettingsNavigation {
        compose.setContent { Box(Modifier.searchKey(nav.search)) { SettingsList(nav, twoPanes = false) } }
        compose.waitForIdle()
        return nav
    }

    /** Opens the search from its icon, then types. */
    private fun type(text: String) {
        compose.onNodeWithText("Search settings").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Search settings").performTextInput(text)
        compose.waitForIdle()
    }

    // Small batch (owner, 2026-12-01: "make all search box just search icons").
    @Test fun settingsSearchIsAnIconUntilOpened() {
        val nav = list()
        compose.onNodeWithContentDescription("Search settings").assertDoesNotExist()
        compose.onNodeWithText("Search settings").assertExists()
        type("vrr")
        compose.onNodeWithText("1 setting found · Enter to open, Esc to clear").assertExists()
        compose.onNodeWithContentDescription("Search settings").performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals("", nav.query)
        compose.onNodeWithContentDescription("Search settings").assertDoesNotExist()
        compose.onNodeWithText("Search settings").assertIsFocused()
        compose.onNodeWithText("Your library").assertExists()
    }

    // With one pane, an open page hides the list and its search icon; Ctrl+F there must still reach the search.
    @Test fun theSearchStaysReachableWhileTheListIsHidden() {
        val nav = SettingsNavigation()
        var listShown by mutableStateOf(true)
        compose.setContent { if (listShown) SettingsList(nav, twoPanes = false) }
        compose.waitForIdle()
        listShown = false
        compose.waitForIdle()
        assertTrue(nav.search.open(), "Ctrl+F opens the search even while the list is hidden")
    }

    @Test fun typingShowsTheResultsWithTheirPlaceInsteadOfTheList() {
        list()
        type("portrait")
        compose.onNodeWithText("7 settings found · ↑ ↓ to move, Enter to open, Esc to clear").assertExists()
        compose.onAllNodesWithText("Artwork › Online matching").assertCountEquals(3)
        compose.onNodeWithText("Your library").assertDoesNotExist()
    }

    @Test fun downAndEnterOpenTheSettingOnItsPage() {
        val nav = list()
        type("portrait")
        compose.onNodeWithContentDescription("Search settings").performKeyInput {
            pressKey(Key.DirectionDown)
            pressKey(Key.Enter)
        }
        compose.waitForIdle()
        assertEquals("Artwork", nav.open)
        assertEquals("Automatic artwork", nav.part)
        assertEquals("portraits-on-folders", nav.target)
    }

    @Test fun noMatchSaysSoAndEscClears() {
        val nav = list()
        type("zzzz")
        compose.onNodeWithText("No settings match").assertExists()
        compose.onNodeWithContentDescription("Search settings").performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals("", nav.query)
        compose.onNodeWithText("Your library").assertExists()
    }

    @Test fun ctrlFPutsTheCursorInTheBox() {
        list()
        compose.onNodeWithText("Appearance").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        compose.onNodeWithText("Appearance").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.F) } }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Search settings").assertIsFocused()
    }

    @Test fun theSettingAResultOpensHasTheFocusAndTheTargetIsDone() {
        val nav = SettingsNavigation()
        nav.openSetting(SETTINGS_INDEX.single { it.id == "show-as-list" })
        val views = LibraryViews(LibraryViewStore(null), FolderPrefs())
        val organizer = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))
        compose.setContent {
            CompositionLocalProvider(LocalLibraryViews provides views, LocalSettingsNavigation provides nav) {
                Column { PagesAndCardsPage(organizer) }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Show as list").assertIsFocused()
        assertNull(nav.target)
    }

    @Test fun openingASearchResultKeepsTheSearch() {
        val nav = list()
        type("vrr")
        compose.onNodeWithContentDescription("Search settings").performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        assertEquals("Playback", nav.open)
        assertEquals("vrr", nav.query)
    }

    // Review 2026-12-01: a newer result opened while an older one scrolls into view cancels the older one. The older
    // one must not ring itself, nor clear the newer one's target (its setting would never get the focus).
    @Test fun aNewerResultCancelsTheOlderOneWithoutTakingItsTarget() = runBlocking(EveryFrameAtOnce) {
        val nav = SettingsNavigation().apply { target = "first" }
        var ringed = false
        val scrolling = CompletableDeferred<Unit>()
        val first = launch {
            nav.arriveAt("first", takeFocus = { true }, bringIntoView = { scrolling.complete(Unit); awaitCancellation() }, ring = { ringed = true })
        }
        scrolling.await()
        nav.target = "second"
        first.cancelAndJoin()
        assertFalse(ringed)
        assertEquals("second", nav.target)
    }

    /** A frame clock whose frames come at once, for [arriveAt] outside a window. */
    private object EveryFrameAtOnce : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            yield()
            return onFrame(0L)
        }
    }

    // Review 2026-12-01: a result is named with its place, so it isn't a second control named like the setting beside it.
    @Test fun aResultIsNamedWithItsPlace() {
        list()
        type("look up portraits")
        compose.onNodeWithText("Look up portraits now, in Artwork, Online matching").assertExists()
    }

}
