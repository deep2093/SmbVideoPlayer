package com.skywing.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule

/**
 * Small batch (owner, 2026-12-01): artwork loading shows on every page, and closing SkyWing while it loads asks first
 * ("if you quit it will going to stop the fetching of artwork", wording approved: "wording is fine").
 */
class ArtworkLoadingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun theLineShowsTheCountAndOpensArtwork() {
        var opened = false
        compose.setContent { ArtworkLoading(3 to 40, wide = true) { opened = true } }
        compose.onNodeWithText("Loading artwork 3 of 40").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(opened)
    }

    @Test fun foldedItIsARingWithTheSameName() {
        var opened = false
        compose.setContent { ArtworkLoading(3 to 40, wide = false) { opened = true } }
        compose.onNodeWithText("Loading artwork 3 of 40").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(opened)
    }

    @Test fun theMenuShowsItOnlyWhileArtworkLoads() {
        var loading by mutableStateOf<Pair<Int, Int>?>(null)
        compose.setContent {
            NavRail(wide = true, selected = "Home", nowPlaying = null, onSelect = {}, onTogglePause = {}, artwork = loading, onArtwork = {})
        }
        compose.onNodeWithText("Loading artwork", substring = true).assertDoesNotExist()
        loading = 12 to 40
        compose.waitForIdle()
        compose.onNodeWithText("Loading artwork 12 of 40").assertExists()
    }

    @Test fun theTopTabsShowTheRingWhileArtworkLoads() {
        compose.setContent { TopTabs("Home", null, {}, artwork = 12 to 40, onArtwork = {}) }
        compose.onNodeWithText("Loading artwork 12 of 40").assertExists()
    }

    @Test fun closeAsksOnlyWhileArtworkLoads() {
        var loading: Pair<Int, Int>? = null
        val guard = CloseGuard().apply { this.loading = { loading } }
        assertTrue(guard.mayClose(), "nothing loads: it closes")
        assertNull(guard.asking)
        loading = 12 to 40
        assertFalse(guard.mayClose(), "artwork loads: it asks first")
        assertEquals(12 to 40, guard.asking)
        guard.answered()
        assertNull(guard.asking)
    }

    @Test fun thePopupSaysItShortly() {
        var kept = false
        var closed = false
        compose.setContent { CloseWhileLoadingDialog(12 to 40, onKeepOpen = { kept = true }, onCloseAnyway = { closed = true }) }
        compose.onNodeWithText("Artwork is still loading (12 of 40)").assertExists()
        compose.onNodeWithText("If you close SkyWing now, loading stops.").assertExists()
        compose.onNodeWithText("Keep open").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(kept && !closed)
        compose.onNodeWithText("Close anyway").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(closed)
    }
}
