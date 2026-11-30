package com.skywing.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import java.nio.file.Files
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Next build Part 3, boards 3, 5 and 6: Settings in four groups, a breadcrumb, and Back that keeps your place. */
class SettingsStructureTest {
    @get:Rule val compose = createComposeRule()

    private val folder = Files.createTempDirectory("skywing-settingsstructure")

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    @Test fun theListHasFourGroupsSortedByWhatTheyAreFor() {
        assertEquals(listOf("Your library", "Look", "Watching", "Help"), SETTINGS_GROUPS.map { it.name })
        assertEquals(
            listOf(
                "Library and scanning", "Folder options", "Artwork", "Network drives",
                "Appearance", "Pages and cards",
                "Playback", "Keyboard shortcuts",
                "Performance", "About",
            ),
            SETTINGS_GROUPS.flatMap { group -> group.pages.map { it.title } },
        )
        // Room for the network drive (M4) and Performance (M5) pages: shown, but not open yet.
        assertEquals(listOf("Network drives", "Performance"), SETTINGS_GROUPS.flatMap { it.pages }.filter { it.later }.map { it.title })
    }

    @Test fun aRowOpensItsPageAndALaterRowDoesNothing() {
        val nav = SettingsNavigation()
        compose.setContent { SettingsList(nav, twoPanes = false) }
        compose.onNodeWithText("Your library").assertExists()
        compose.onNodeWithText("Help").assertExists()
        compose.onNodeWithText("Network drives").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
        compose.onNodeWithText("Pages and cards").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals("Pages and cards", nav.open)
    }

    @Test fun backFromAPartGoesToItsPageThenToTheList() {
        val nav = SettingsNavigation()
        nav.openPage("Artwork")
        nav.openPart("Online matching")
        assertEquals(listOf("Settings", "Artwork", "Online matching"), nav.breadcrumb())
        assertEquals(true, nav.back(listShown = true))
        assertEquals("Artwork", nav.open)
        assertNull(nav.part)
        assertEquals("Online matching", nav.returnTo)
        assertEquals(false, nav.back(listShown = true))
        assertEquals(true, nav.back(listShown = false))
        assertNull(nav.open)
        assertEquals("Artwork", nav.returnTo)
    }

    @Test fun afterBackTheRowThatWasOpenHasTheFocus() {
        val nav = SettingsNavigation()
        nav.openPage("Folder options")
        nav.back(listShown = false)
        compose.setContent { SettingsList(nav, twoPanes = false) }
        compose.waitForIdle()
        compose.onNodeWithText("Folder options").assertIsFocused()
        assertNull(nav.returnTo)
    }

    @Test fun theBreadcrumbsLinksGoUp() {
        val nav = SettingsNavigation()
        nav.openPage("Artwork")
        nav.openPart("Online matching")
        compose.setContent { SettingsBreadcrumb(nav, twoPanes = false) }
        // The title under the breadcrumb names where you are, so a screen reader doesn't hear the last step twice.
        compose.onNodeWithText("Online matching").assertDoesNotExist()
        compose.onNodeWithText("Artwork").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertNull(nav.part)
        assertEquals("Online matching", nav.returnTo)
        compose.onNodeWithText("Settings").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertNull(nav.open)
        assertEquals("Artwork", nav.returnTo)
    }

    @Test fun libraryAndScanningHoldsTheCountsTheSharesButtonAndRescans() {
        val library = LibraryModel(WindowsMediaIndex(folder.resolve("media-index.bin")))
        val organizer = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))
        compose.setContent { Column { LibraryScanningPage(library, organizer, LibrarySync(library), onOpenFiles = {}) } }
        compose.onNodeWithText("0 videos in your library").assertExists()
        compose.onNodeWithText("Manage folders and shares").assertExists()
        compose.onNodeWithText("Rescan automatically").assertExists()
        compose.onNodeWithText("Refresh library").assertExists()
    }

    @Test fun foldersHoldsTheTabsAndTheNameRules() {
        val organizer = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))
        compose.setContent { Column { FoldersSettingsPage(organizer) } }
        compose.onNodeWithText("Folder tabs").assertExists()
        compose.onNodeWithText("Folders made from file names").assertExists()
        // Each kind is named twice: once as a tab, once over its three name rules.
        compose.onAllNodesWithText("Virtual folders").assertCountEquals(2)
        compose.onAllNodesWithText("Custom folders").assertCountEquals(2)
    }

    @Test fun pagesAndCardsHoldsTheViewSettingsAndTheActorLayout() {
        val views = LibraryViews(LibraryViewStore(null), FolderPrefs())
        val organizer = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))
        compose.setContent {
            CompositionLocalProvider(LocalLibraryViews provides views) { Column { PagesAndCardsPage(organizer) } }
        }
        listOf("Grid columns", "Picture size", "Show as list", "Actor page layout", "Reset view settings").forEach {
            compose.onNodeWithText(it).assertExists()
        }
    }
}
