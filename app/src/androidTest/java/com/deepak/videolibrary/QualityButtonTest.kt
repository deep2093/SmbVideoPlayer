package com.deepak.videolibrary

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.server.QualityChip
import com.deepak.videolibrary.server.QualityPick
import com.deepak.videolibrary.ui.LibraryPlayerControls
import com.deepak.videolibrary.ui.QualityButton
import com.deepak.videolibrary.ui.QualityList
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Quality in the player (owner, 2026-12-21): a button at the bottom right that opens a small list. */
class QualityButtonTest {
    @get:Rule val rule = appComposeRule()

    private val auto = listOf(
        QualityChip("Auto · 1080p", QualityPick.Auto, selected = true),
        QualityChip("Original", QualityPick.Original, selected = false),
        QualityChip("1080p", QualityPick.Size("1080p"), selected = false),
        QualityChip("720p", QualityPick.Size("720p"), selected = false),
    )
    private val picked = mutableListOf<QualityPick>()
    private var opened = 0

    private fun player(width: Int, height: Int, chips: List<QualityChip>? = auto, note: String? = null) = rule.setContent {
        VideoLibraryTheme {
            Box(Modifier.requiredSize(width.dp, height.dp).testTag("screen")) {
                LibraryPlayerControls(title = "Sample", position = 10_000, duration = 60_000, isPlaying = true, canNext = true, aspectLabel = "Stretch",
                    speedLabel = "1.25×", onBack = {}, onTogglePlayback = {}, onSeek = {}, onOptions = {}, onRotate = {}, onQueue = {}, onLock = {},
                    onSmooth = {}, onSpeed = {}, quality = { wide -> QualityButton("Auto", wide) { opened++ } })
                if (chips != null) QualityList(chips, note) { picked += it }
            }
        }
    }

    private fun bounds(words: String) = rule.onNodeWithText(words).getUnclippedBoundsInRoot()

    @Test fun everySizeIsThereAndTheChosenOneIsMarked() {
        player(400, 700)
        rule.onNodeWithText("Auto · 1080p").assertIsSelected()
        listOf("Original", "1080p", "720p").forEach { rule.onNodeWithText(it).assertIsNotSelected() }
        assertEquals(auto.map { it.label }, auto.map { it.label }.sortedBy { bounds(it).top })
    }

    @Test fun aTapPicks() {
        player(400, 700)
        rule.onNodeWithText("720p").performClick()
        rule.onNodeWithText("Auto · 1080p").performClick()
        rule.runOnIdle { assertEquals(listOf(QualityPick.Size("720p"), QualityPick.Auto), picked) }
    }

    @Test fun theNoteStandsUnderIt() {
        player(400, 700, auto.take(2), "Already small: full size only")
        assertTrue(bounds("Already small: full size only").top >= bounds("Original").bottom)
    }

    /** "dont use 1080 text next to auto only show auto": the button. It opens the list. */
    @Test fun theButtonStandsAtTheRightAndOpensTheList() {
        for (width in listOf(360)) {
            player(width, 640, chips = null)
            val screen = rule.onNodeWithTag("screen").getUnclippedBoundsInRoot()
            val button = rule.onNodeWithContentDescription("Quality: Auto").getUnclippedBoundsInRoot()
            assertTrue("at the right end", screen.right - button.right <= 20.dp)
            listOf("60 fps smoothing", "Playback speed", "Zoom and aspect ratio", "Rotate screen").forEach {
                val other = rule.onNodeWithContentDescription(it, substring = true).getUnclippedBoundsInRoot()
                assertTrue("$it is clear of it", other.right <= button.left && other.left >= screen.left)
            }
            rule.onNodeWithContentDescription("Quality: Auto").performClick()
            rule.runOnIdle { assertEquals(1, opened) }
        }
    }

    @Test fun sidewaysOnAPhoneTheWholeListIsOnScreen() {
        player(640, 320)
        val screen = rule.onNodeWithTag("screen").getUnclippedBoundsInRoot()
        assertTrue(bounds("Auto · 1080p").top >= screen.top)
        val button = rule.onNodeWithContentDescription("Quality: Auto").getUnclippedBoundsInRoot()
        assertTrue("the list ends above the button", bounds("720p").bottom <= button.top)
    }
}
