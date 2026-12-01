package com.skywing.desktop

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.Adaptive
import com.skywing.desktop.ui.adaptive.InputMode
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import com.skywing.desktop.ui.adaptive.LocalFingerPress
import java.io.File
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Small batch polish (owner, 2026-12-01: "instead of showing unselect, play, mark watched and other button full text can
 * we just use button? … current buttons look too big", then "Icons only"; "remove unselect button from everywhere as we
 * already have x"; "shuffle button should be shuffle icon only everywhere"; "remove add this to folder text just icon").
 */
@OptIn(ExperimentalTestApi::class)
class SelectionBarIconsTest {
    @get:Rule val compose = createComposeRule()

    private val pressed = mutableListOf<String>()

    private fun bar(count: Int, total: Int, finger: Boolean = false) {
        compose.setContent {
            CompositionLocalProvider(LocalAdaptive provides Adaptive(1280.dp, InputMode.Touch), LocalFingerPress provides { finger }) {
                FolderSelectionBar(
                    count = count, total = total, onClose = { pressed += "close" }, onSelectAll = { pressed += "all" },
                    actions = listOf(
                        MenuAction("Play", SkyIcon.Play) { pressed += "Play" },
                        MenuAction("Add to folder", SkyIcon.FolderAdd) { pressed += "Add to folder" },
                    ),
                )
            }
        }
        compose.waitForIdle()
    }

    private fun assertRoundIcon(name: String) {
        val bounds = compose.onNodeWithText(name).fetchSemanticsNode().boundsInRoot
        assertEquals(bounds.width, bounds.height, "$name is round")
        assertTrue(bounds.width <= with(compose.density) { 48.dp.toPx() }, "$name is an icon, not a button with words")
    }

    @Test fun theBarsShowIconsNamedForTheirAction() {
        bar(count = 1, total = 3)
        assertRoundIcon("Select all")
        assertRoundIcon("Play")
        assertRoundIcon("Add to folder")
        compose.onNodeWithText("Add to folder").performClick()
        assertEquals(listOf("Add to folder"), pressed)
    }

    @Test fun thereIsNoUnselectAll() {
        bar(count = 3, total = 3)
        compose.onAllNodesWithText("Unselect all").assertCountEquals(0)
        compose.onAllNodesWithText("Select all").assertCountEquals(0)
    }

    @Test fun selectAllGoesOnceEverythingIsPicked() {
        assertTrue(selectAllShown(picked = 0, total = 3))
        assertTrue(selectAllShown(picked = 2, total = 3))
        assertTrue(!selectAllShown(picked = 3, total = 3))
        assertTrue(!selectAllShown(picked = 0, total = 0), "nothing to pick")
    }

    @Test fun deleteIsDrawnInTheDangerColour() {
        assertTrue(dangerAction(MenuAction("Delete…")))
        assertTrue(dangerAction(MenuAction("Delete")))
        assertTrue(!dangerAction(MenuAction("Play")))
        assertTrue(!dangerAction(MenuAction("Take out…")))
    }

    @Test fun aFingerTapOnAnIconPressesIt() {
        bar(count = 1, total = 3, finger = true)
        compose.onNodeWithText("Play").performMouseInput { click(center) }
        assertEquals(listOf("Play"), pressed)
    }

    @Test fun whatDoesntFitStillGoesIntoTheMoreMenu() {
        compose.setContent {
            CompositionLocalProvider(LocalAdaptive provides Adaptive(1280.dp, InputMode.Touch)) {
                OverflowButtons(
                    (1..8).map { MenuAction("Action $it", SkyIcon.Play) {} },
                    Modifier.width(200.dp),
                )
            }
        }
        compose.onNodeWithText(MORE_ACTIONS).performClick()
        compose.onNodeWithText("Action 8").assertExists()
    }

    // Every page: read from the source, so no bar keeps Unselect all and Shuffle is an icon everywhere.
    @Test fun noUnselectAllAndShuffleIsAnIconEverywhere() {
        val bad = listOf(
            Regex(""""Unselect all""""),
            Regex("""SkyButton\(\s*"Shuffle""""),
            Regex(""""Shuffle", SkyIcon\.Queue"""),
            Regex("""SkyButton\(\s*"Add to (virtual )?folder"""),
        )
        val left = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            val text = file.readText()
            bad.flatMap { it.findAll(text).toList() }.map { "${file.name}: ${it.value}" }
        }.toList()
        assertTrue(left.isEmpty(), left.joinToString("\n"))
    }

    // The actor and Studio headers: Shuffle is a round icon next to the round Play.
    @Test fun theActorHeadersShuffleIsAnIcon() {
        for (name in listOf("ActorPage.kt", "ActorStudio.kt")) {
            val text = File("src/main/kotlin/com/skywing/desktop/$name").readText()
            assertTrue("RoundIconButton(SkyIcon.Shuffle, \"Shuffle\"" in text, "$name: Shuffle is a round icon")
        }
    }
}
