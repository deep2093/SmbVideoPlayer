package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkMode
import com.deepak.videolibrary.artwork.ArtworkSettings
import com.deepak.videolibrary.artwork.ProviderIds
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.deepak.videolibrary.metadata.SceneMetadataSettings.Companion.SECTION_CUSTOM
import com.deepak.videolibrary.metadata.SceneMetadataSettings.Companion.SECTION_ORIGINAL
import com.deepak.videolibrary.metadata.SceneMetadataSettings.Companion.SECTION_VIRTUAL
import com.skywing.api.KeyTestResult
import com.skywing.client.connect.ApiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.skywing.api.ArtworkSettings as SharedRow

/** The guided artwork setup's steps and choices (Build 2, design 5.3). */
class ArtworkSetupTest {
    private val device = ArtworkSettings()
    private val scenes = SceneMetadataSettings()

    /** A server's row with something in every field the setup must leave alone. */
    private val row = SharedRow(
        enabled = true, videoMode = "autoFrame", collageTiles = 6, adultConsent = true, portraitsOnFolders = true,
        disabledProviders = listOf("tpdb"), stashDbEndpoint = "https://stash.example.test/graphql", matchOnline = false,
        portraitsFirst = "tpdb", phash = true, videoPosters = false, movieSections = listOf("original"),
        portraitSections = listOf("custom", "virtual"), neverSet = false,
    )

    private fun sent(start: SetupStart, choices: SetupChoices): SharedRow =
        applySetupChoices(start.art, start.scenes, choices).let { (art, sc) -> ServerArtSettings.toServer(art, sc) }

    @Test fun startsFromTheServersValues() {
        val choices = setupStart(row, device, scenes).choices
        assertEquals(SetupChoices(SceneMetadataSettings.TPDB, false, setOf(SECTION_ORIGINAL), setOf(SECTION_VIRTUAL, SECTION_CUSTOM)), choices)
        // Portraits that are off for any reason show no tick, as on the Performer portraits page.
        for (off in listOf(row.copy(enabled = false), row.copy(adultConsent = false), row.copy(portraitsOnFolders = false))) {
            assertEquals(emptySet<String>(), setupStart(off, device, scenes).choices.portraitSections)
        }
    }

    @Test fun aSetRowStartsFromTheServers() {
        val own = device.copy(videoMode = ArtworkMode.COLLAGE, collageTiles = 3)
        val start = setupStart(row, own, scenes)
        assertEquals(ServerArtSettings.fromServer(row, own, scenes), start.art to start.scenes)
        assertEquals(ArtworkMode.FRAME, start.art.videoMode)
    }

    // The server takes a device's own settings while its row was never set (D-093); the setup must not beat them to it.
    @Test fun aRowNeverSetStartsFromTheDevicesOwn() {
        val own = ArtworkSettings(
            enabled = true, videoMode = ArtworkMode.COLLAGE, collageTiles = 3, adultConsent = true, portraitsOnFolders = true,
            customEndpoints = mapOf(ProviderIds.STASH_DB to "https://own.example.test/graphql"),
        )
        val ownScenes = SceneMetadataSettings(
            enabled = true, allowedOnlineLookup = true, primary = SceneMetadataSettings.TPDB, videoPosters = false,
            movieSections = setOf(SECTION_CUSTOM), portraitSections = setOf(SECTION_VIRTUAL),
        )
        val start = setupStart(SharedRow(), own, ownScenes)
        assertEquals(SetupChoices(SceneMetadataSettings.TPDB, false, setOf(SECTION_CUSTOM), setOf(SECTION_VIRTUAL)), start.choices)
        val asRow = ServerArtSettings.toServer(start.art, start.scenes)
        assertEquals("collage" to 3, asRow.videoMode to asRow.collageTiles)
        assertFalse("permissions are given to the server anew", asRow.adultConsent || asRow.matchOnline)
        assertNull("a saved key would be sent to the address", asRow.stashDbEndpoint)
    }

    @Test fun allowTurnsOnOnlyTheLookUps() {
        for (before in listOf(row, SharedRow())) {
            val start = setupStart(before, device, scenes)
            val (art, sc) = allowLookUps(start)
            assertEquals(ServerArtSettings.toServer(start.art, start.scenes).copy(matchOnline = true), ServerArtSettings.toServer(art, sc))
        }
    }

    @Test fun finishTurnsOnMatchOnlineAndKeepsTheRest() {
        val start = setupStart(row, device, scenes)
        val choices = SetupChoices(SceneMetadataSettings.STASHDB, true, setOf(SECTION_VIRTUAL), setOf(SECTION_ORIGINAL))
        assertEquals(
            row.copy(
                matchOnline = true, portraitsFirst = "stashdb", videoPosters = true, movieSections = listOf("virtual"),
                portraitSections = listOf("original"), neverSet = true,
            ),
            sent(start, choices),
        )
    }

    @Test fun portraitsTickedTurnOnPortraitConsent() {
        val start = setupStart(row.copy(enabled = false, adultConsent = false, portraitsOnFolders = false), device.copy(portraitsOnVideos = true), scenes)
        val (art, sc) = applySetupChoices(start.art, start.scenes, start.choices.copy(portraitSections = setOf(SECTION_VIRTUAL)))
        assertTrue(art.enabled && art.adultConsent && art.portraitsOnFolders)
        assertFalse(art.portraitsOnVideos)
        assertEquals(setOf(SECTION_VIRTUAL), sc.portraitSections)
    }

    @Test fun noPortraitsLeavesConsentAsItWas() {
        for (consent in listOf(true, false)) {
            val start = setupStart(row.copy(adultConsent = consent), device, scenes)
            val (art, sc) = applySetupChoices(start.art, start.scenes, start.choices.copy(portraitSections = emptySet()))
            assertFalse(art.portraitsOnFolders)
            assertEquals(consent, art.adultConsent)
            assertEquals(emptySet<String>(), sc.portraitSections)
        }
    }

    @Test fun stepsGoInOrderAndBackLeavesFromTheFirst() {
        assertEquals(SetupStep.entries, generateSequence(SetupStep.PERMISSION) { if (it == SetupStep.DONE) null else it.next() }.toList())
        assertEquals(SetupStep.DONE, SetupStep.DONE.next())
        assertNull(SetupStep.PERMISSION.back())
        assertEquals(listOf(SetupStep.PERMISSION, SetupStep.KEYS, SetupStep.ORDER), listOf(SetupStep.KEYS, SetupStep.ORDER, SetupStep.PLACES).map { it.back() })
        assertNull("finished: nothing to go back to", SetupStep.DONE.back())
    }

    @Test fun stepLines() = assertEquals(
        listOf("Step 1 of 4 · Permission", "Step 2 of 4 · Keys", "Step 3 of 4 · Which service first", "Step 4 of 4 · Where pictures go"),
        (SetupStep.entries - SetupStep.DONE).map(::setupStepLine),
    )

    @Test fun leaveAsksOnlyAfterChanges() {
        val start = setupStart(row, device, scenes).choices
        assertFalse(leaveNeedsConfirm(start, start.copy(), finished = false))
        assertTrue(leaveNeedsConfirm(start, start.copy(videoPosters = !start.videoPosters), finished = false))
        assertFalse(leaveNeedsConfirm(start, start.copy(videoPosters = !start.videoPosters), finished = true))
    }

    @Test fun keyStatusTexts() {
        val busy = "Provider error: The provider's rate limit was reached (429). Try again later."
        assertEquals("No key yet", keyStatusText(false, null))
        assertEquals("No key yet", keyStatusText(false, ApiResult.Ok(KeyTestResult(true, "sample"))))
        assertEquals("Key saved", keyStatusText(true, null))
        assertEquals("Key saved · Works ✓", keyStatusText(true, ApiResult.Ok(KeyTestResult(true, "Connected successfully."))))
        // The server's own sentence: a service that is only busy has not refused the key.
        assertEquals(busy, keyStatusText(true, ApiResult.Ok(KeyTestResult(false, busy))))
        assertEquals("The server didn't answer", keyStatusText(true, ApiResult.Unreachable))
        assertEquals("The server had a problem. Try again.", keyStatusText(true, ApiResult.ServerError(500, null)))
    }
}
