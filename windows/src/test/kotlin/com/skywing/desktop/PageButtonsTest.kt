package com.skywing.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.Adaptive
import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import java.io.File
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Small batch (owner, 2026-12-01: "Make play button just icon remove play all button also add select button in 3 dot
 * menu also move view toolbar in 3 dot menu", then "Yes, every page").
 */
class PageButtonsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun playIsARoundIconNamedForWhatItPlays() {
        var played = 0
        compose.setContent {
            CompositionLocalProvider(LocalAdaptive provides Adaptive(1280.dp, InputMode.Touch)) {
                PlayIconButton("Play all", { played++ })
            }
        }
        val node = compose.onNodeWithText("Play all")
        node.performClick()
        assertEquals(1, played)
        val bounds = node.fetchSemanticsNode().boundsInRoot
        assertEquals(bounds.width, bounds.height, "round")
        assertTrue(bounds.width <= with(compose.density) { 48.dp.toPx() }, "an icon, not a button with words")
    }

    @Test fun aGreyPlayIconCantBePressed() {
        compose.setContent { PlayIconButton("Play all", {}, enabled = false) }
        compose.onNodeWithText("Play all").assertIsNotEnabled()
    }

    @Test fun thePageMenuStartsWithSelectAndViewThenWhatItHad() {
        val view = MenuAction("View", children = listOf(MenuAction("Size")))
        val menu = pageMenu(selectAction(enabled = true) {}, view, listOf(MenuAction("Sort by"), MenuAction("Show as list")))
        assertEquals(listOf("Select", "View", "Sort by", "Show as list"), menu.map { it.label })
        assertTrue(menu[2].dividerBefore, "what the page had is its own group")
        // A page with nothing to pick has no Select.
        assertEquals(listOf("View", "Sort by"), pageMenu(null, view, listOf(MenuAction("Sort by"))).map { it.label })
    }

    @Test fun selectFromTheMenuStartsSelectingWithNothingPicked() {
        val hub = HubState()
        selectAction(enabled = true) { hub.startSelecting("page") }.action()
        assertEquals("page", hub.folderPage)
        assertEquals(emptySet(), hub.folderKeys)
    }

    // Every page: read from the source, so no page keeps a Play all button or a View button.
    @Test fun noPageHasAPlayAllButtonOrAViewButton() {
        val playAll = Regex("""SkyButton\(\s*"Play all"""")
        val viewButton = Regex("""\b(ViewButton|FolderViewButton)\(""")
        val left = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            val text = file.readText()
            (playAll.findAll(text) + viewButton.findAll(text)).map { "${file.name}: ${it.value}" }
        }.toList()
        assertTrue(left.isEmpty(), left.joinToString("\n"))
    }

    // The actor and Studio pages: one round Play, no Play all button, Shuffle stays.
    @Test fun theActorPagesHaveOnePlayIconAndNoPlayAllButton() {
        for (name in listOf("ActorPage.kt", "ActorStudio.kt")) {
            val text = File("src/main/kotlin/com/skywing/desktop/$name").readText()
            assertTrue("PlayIconButton(resumeLabel" in text, "$name: the round Play")
            assertTrue("SkyButton(resumeLabel" !in text, "$name: no Play button with words")
            assertTrue("\"Shuffle\"" in text, "$name: Shuffle stays")
        }
    }
}
