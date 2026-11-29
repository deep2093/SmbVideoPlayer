package com.skywing.desktop

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

/** A card title cut with "…" shows in full in a tooltip on hover (M3 review); one that fits gets no tooltip. */
@OptIn(ExperimentalTestApi::class)
class CardTitleTooltipTest {
    @get:Rule val compose = createComposeRule()

    private fun card(title: String) {
        val entry = WindowsMediaEntry(File(System.getProperty("java.io.tmpdir"), "$title.mp4").path, "s", "PC", "Videos", 1, 1)
        compose.setContent { VideoCard(entry, {}, modifier = Modifier.width(120.dp)) }
    }

    /** Hovers the title text itself, waits past the tooltip's delay, and counts the nodes that hold [title]. */
    private fun nodesAfterHover(title: String): Int {
        compose.onNodeWithText(title, useUnmergedTree = true).performMouseInput { moveTo(center) }
        compose.mainClock.advanceTimeBy(700)
        compose.waitForIdle()
        return compose.onAllNodesWithText(title).fetchSemanticsNodes().size
    }

    @Test fun aCutTitleShowsInFullOnHover() {
        val title = "A very long scene title that cannot fit on a small card here"
        card(title)
        assertEquals(2, nodesAfterHover(title), "the card and its tooltip both hold the full title")
    }

    @Test fun aTitleThatFitsHasNoTooltip() {
        card("Short")
        assertEquals(1, nodesAfterHover("Short"), "only the card holds the title")
    }
}
