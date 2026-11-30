package com.skywing.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import java.nio.file.Files
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Settings › Pages and cards holds the actor page layout (it was on Settings › Library before Part 3), and its chips set it. */
class SettingsLibraryPageTest {
    @get:Rule val compose = createComposeRule()

    private val folder = Files.createTempDirectory("skywing-settingslibrary")

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    @Test fun theActorPageLayoutChipsAreOnPagesAndCardsAndSetTheLayout() {
        val views = LibraryViews(LibraryViewStore(null), FolderPrefs())
        val organizer = Organizer(FolderOrganizerStore(folder.resolve("folders.bin")))
        compose.setContent {
            CompositionLocalProvider(LocalLibraryViews provides views) {
                Column { PagesAndCardsPage(organizer) }
            }
        }
        compose.onNodeWithText("Actor page layout").assertExists()
        compose.onNodeWithText("Studio").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(ActorLayout.STUDIO, views.data.actorLayout)
        compose.onNodeWithText("Header").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(ActorLayout.HEADER, views.data.actorLayout)
    }
}
