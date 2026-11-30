package com.skywing.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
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
import java.nio.file.Files
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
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
        assertEquals(SETTINGS_INDEX.map { it.id }.sorted(), used.sorted())
    }

    private fun list(nav: SettingsNavigation = SettingsNavigation()): SettingsNavigation {
        compose.setContent { Box(Modifier.searchKey(nav.search)) { SettingsList(nav, twoPanes = false) } }
        compose.waitForIdle()
        return nav
    }

    private fun type(text: String) {
        compose.onNodeWithContentDescription("Search settings").performTextInput(text)
        compose.waitForIdle()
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
}
