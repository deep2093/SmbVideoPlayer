package com.skywing.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import com.skywing.desktop.artwork.ArtworkKeys
import com.skywing.desktop.artwork.ArtworkMode
import com.skywing.desktop.artwork.ArtworkPreferences
import com.skywing.desktop.artwork.ArtworkRepository
import com.skywing.desktop.artwork.ArtworkScope
import com.skywing.desktop.artwork.PerformerCandidate
import com.skywing.desktop.artwork.PortraitLookup
import com.skywing.desktop.artwork.ProviderKeys
import java.io.File
import java.nio.file.Files
import java.util.prefs.Preferences
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Settings › Artwork in five parts, as on Android (next build Part 3, boards 7 and 8). */
class ArtworkSettingsPartsTest {
    @get:Rule val compose = createComposeRule()

    private val root = Files.createTempDirectory("skywing-artparts")
    private val stamp = System.nanoTime()
    private val node = Preferences.userRoot().node("com/skywing/desktop/test-artparts-$stamp")
    // Its own key store, so the test never sees or changes a key saved on this PC.
    private val keyNode = Preferences.userRoot().node("com/skywing/desktop/test-artparts-keys-$stamp")
    private val art = ArtworkRepository(root, ArtworkPreferences(node), ProviderKeys(keyNode))
    private val library = LibraryModel(WindowsMediaIndex(root.resolve("media-index.bin")))
    private val organizer = Organizer(FolderOrganizerStore(root.resolve("folders.bin")))
    private val nav = SettingsNavigation().apply { openPage("Artwork") }

    @AfterTest fun cleanUp() {
        node.removeNode()
        keyNode.removeNode()
        root.toFile().deleteRecursively()
    }

    private fun show(part: String? = null) {
        part?.let { nav.openPart(it) }
        compose.setContent {
            CompositionLocalProvider(LocalCovers provides CoverContext(art, organizer.data.prefs.virtualRules)) {
                Column { ArtworkPage(library, organizer, PortraitLookup(art), nav) }
            }
        }
        compose.waitForIdle()
    }

    private fun click(text: String) {
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun toggle(name: String) {
        compose.onNodeWithContentDescription(name).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    @Test fun theArtworkPageListsReviewMatchesAndFourParts() {
        assertEquals(listOf("Automatic artwork", "Online matching", "Thumbnails", "Advanced"), ARTWORK_PARTS)
        show()
        (listOf("Review matches") + ARTWORK_PARTS).forEach { compose.onNodeWithText(it).assertExists() }
        click("Online matching")
        assertEquals("Online matching", nav.part)
    }

    @Test fun reviewMatchesWithNothingWaitingIsDisabledAndSaysSo() {
        show()
        compose.onNodeWithText("Review matches").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
        compose.onNodeWithText("Nothing to review").assertExists()
    }

    @Test fun reviewMatchesShowsHowManyWait() {
        val person = PerformerCandidate("stashdb", "StashDB", "Actor one", "Actor one", null, "https://cdn.stashdb.org/a.jpg", null)
        runBlocking { art.saveSuggestions(ArtworkKeys.originalFolder(File(root.toFile(), "Folder A").path), listOf(person)) }
        show()
        compose.onNodeWithText("Review matches").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Disabled))
        compose.onNodeWithText("1 waiting").assertExists()
    }

    @Test fun theDefaultCoverIsADropDown() {
        show("Automatic artwork")
        click("Videos")
        click("Auto video frame")
        assertEquals(ArtworkMode.FRAME, art.settings.modeFor(ArtworkScope.VIDEO))
    }

    @Test fun portraitSwitchesWaitForInternetPortraits() {
        show("Automatic artwork")
        compose.onNodeWithContentDescription("Portraits on folders").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Portraits on videos").assertIsNotEnabled()
        compose.onNodeWithText("Allow internet portraits in Online matching first.").assertExists()
        art.updateSettings { it.copy(adultConsent = true) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Portraits on folders").assertIsEnabled()
        compose.onNodeWithText("Allow internet portraits in Online matching first.").assertDoesNotExist()
    }

    @Test fun allowingInternetPortraitsAsksFirst() {
        show("Online matching")
        toggle("Allow internet portraits")
        compose.onNodeWithText("Allow internet portraits?").assertExists()
        assertEquals(false, art.settings.adultConsent)
        click("Allow")
        assertTrue(art.settings.adultConsent)
    }

    @Test fun theSearchWordRulesAreInAdvanced() {
        art.updateSettings { it.copy(adultConsent = true) }
        show("Advanced")
        compose.onNodeWithText("Matching").assertExists()
        toggle("Videos: first name only")
        assertEquals(false, art.settings.videoUseFirstName)
        toggle("Folders: whole name")
        assertEquals(false, art.settings.folderUseWholeName)
    }

    @Test fun resetsAskFirst() {
        show("Advanced")
        click("Reset artwork")
        compose.onNodeWithText("Reset all artwork?").assertExists()
        click("Cancel")
        click("Reset thumbnails")
        compose.onNodeWithText("Reset all thumbnails?").assertExists()
    }

    @Test fun withArtworkOffAPartSaysWhyItsSettingsAreMissing() {
        art.updateSettings { it.copy(enabled = false) }
        show("Online matching")
        compose.onNodeWithText("Artwork is off. Turn it on in Automatic artwork.").assertExists()
        compose.onNodeWithContentDescription("Allow internet portraits").assertDoesNotExist()
    }

    @Test fun withArtworkOffAdvancedStillResets() {
        art.updateSettings { it.copy(enabled = false) }
        show("Advanced")
        compose.onNodeWithText("Artwork is off. Turn it on in Automatic artwork.").assertExists()
        compose.onNodeWithText("Reset artwork").assertExists()
    }

    // Review 2026-12-01: the page title above the part already says Thumbnails.
    @Test fun thumbnailsDoesntRepeatItsTitle() {
        show("Thumbnails")
        compose.onNodeWithText("Thumbnails").assertDoesNotExist()
        compose.onNodeWithText("Generate").assertExists()
    }

    @Test fun backFromAPartPutsTheFocusOnItsRow() {
        show("Advanced")
        nav.back(listShown = true)
        compose.waitForIdle()
        compose.onNodeWithText("Advanced").assertIsFocused()
    }
}
