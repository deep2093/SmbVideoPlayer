package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkMode
import com.deepak.videolibrary.artwork.ArtworkSettings
import com.deepak.videolibrary.artwork.PortraitSelection
import com.deepak.videolibrary.artwork.ProviderIds
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app's two settings types and the server's one, field by field (Phase 3B, D-107). */
class ServerArtSettingsTest {
    private val art = ArtworkSettings(
        enabled = true,
        videoMode = ArtworkMode.FRAME,
        smbFolderMode = ArtworkMode.COLLAGE,
        virtualFolderMode = ArtworkMode.PORTRAIT,
        adultConsent = true,
        portraitsOnFolders = true,
        portraitsOnVideos = true,
        autoFetchOnScan = true,
        wifiOnly = false,
        allowMetered = true,
        collageTiles = 6,
        providerOrder = listOf(ProviderIds.TPDB, ProviderIds.STASH_DB),
        disabledProviders = setOf(ProviderIds.TPDB),
        videoUseFirstName = false,
        folderUseWholeName = false,
        customEndpoints = mapOf(ProviderIds.STASH_DB to "https://stash.example.test/graphql"),
        smbFolderSelection = PortraitSelection.MANUAL,
        virtualFolderSelection = PortraitSelection.CUSTOM,
    )
    private val scenes = SceneMetadataSettings(
        enabled = true,
        primary = SceneMetadataSettings.TPDB,
        phash = true,
        nameOnly = true,
        allowedOnlineLookup = true,
        videoPosters = false,
        movieSections = setOf("original"),
        portraitSections = setOf("virtual", "custom"),
        virtualGeneratedVideoScenes = false,
    )

    @Test fun roundTripKeepsEveryField() {
        val server = ServerArtSettings.toServer(art, scenes)
        assertEquals("autoFrame", server.videoMode)
        assertEquals("collage", server.smbFolderMode)
        assertEquals("portrait", server.virtualFolderMode)
        assertEquals(listOf("tpdb"), server.disabledProviders)
        assertEquals("https://stash.example.test/graphql", server.stashDbEndpoint)
        assertEquals("manual", server.smbFolderSelection)
        assertEquals("custom", server.virtualFolderSelection)
        assertEquals(listOf("custom", "virtual"), server.portraitSections)
        assertEquals((art to scenes), ServerArtSettings.fromServer(server, art, scenes))
        val fresh = ServerArtSettings.fromServer(server, ArtworkSettings(), SceneMetadataSettings())
        assertEquals(server, ServerArtSettings.toServer(fresh.first, fresh.second))
    }

    @Test fun deviceOnlyFieldsStayTheDevices() {
        val (back, _) = ServerArtSettings.fromServer(ServerArtSettings.toServer(ArtworkSettings(), SceneMetadataSettings()), art, scenes)
        assertEquals(art.wifiOnly, back.wifiOnly)
        assertEquals(art.allowMetered, back.allowMetered)
        assertEquals(art.autoFetchOnScan, back.autoFetchOnScan)
        assertEquals(art.portraitsOnVideos, back.portraitsOnVideos)
        assertEquals(art.providerOrder, back.providerOrder)
        assertFalse(back.enabled)
    }

    @Test fun matchOnlineNeedsBothSceneSwitches() {
        assertTrue(ServerArtSettings.toServer(art, scenes).matchOnline)
        assertFalse(ServerArtSettings.toServer(art, scenes.copy(enabled = false)).matchOnline)
        assertFalse(ServerArtSettings.toServer(art, scenes.copy(allowedOnlineLookup = false)).matchOnline)
    }

    @Test fun serverOffKeepsTheDevicesSceneSwitch() {
        val off = ServerArtSettings.toServer(art, scenes).copy(matchOnline = false)
        val (_, back) = ServerArtSettings.fromServer(off, art, scenes.copy(enabled = true))
        assertTrue(back.enabled)
        assertFalse(back.allowedOnlineLookup)
        val on = off.copy(matchOnline = true)
        val (_, turnedOn) = ServerArtSettings.fromServer(on, art, scenes.copy(enabled = false, allowedOnlineLookup = false))
        assertTrue(turnedOn.enabled)
        assertTrue(turnedOn.allowedOnlineLookup)
    }

    @Test fun portraitProviderIdsMap() {
        assertEquals("tpdb", ServerArtSettings.toServer(art, scenes.copy(primary = SceneMetadataSettings.TPDB)).portraitsFirst)
        assertEquals("stashdb", ServerArtSettings.toServer(art, scenes.copy(primary = SceneMetadataSettings.STASHDB)).portraitsFirst)
        val back = ServerArtSettings.fromServer(ServerArtSettings.toServer(art, scenes).copy(portraitsFirst = "stashdb"), art, scenes).second
        assertEquals(SceneMetadataSettings.STASHDB, back.primary)
        assertEquals(setOf(ProviderIds.STASH_DB), ServerArtSettings.fromServer(ServerArtSettings.toServer(art, scenes).copy(disabledProviders = listOf("stashdb")), art, scenes).first.disabledProviders)
    }

    @Test fun unknownWireValuesFallBackToDefaults() {
        val odd = ServerArtSettings.toServer(art, scenes).copy(videoMode = "sideways", smbFolderSelection = "sometimes")
        val (back, _) = ServerArtSettings.fromServer(odd, art, scenes)
        assertEquals(ArtworkMode.EXISTING, back.videoMode)
        assertEquals(PortraitSelection.AUTOMATIC, back.smbFolderSelection)
    }

    /** Phase 6C (D-202): whose scene a film gets when both services know it. */
    @Test fun whoseScenesComeFirstGoesBothWays() {
        val row = ServerArtSettings.toServer(art, scenes.copy(scenesFirst = SceneMetadataSettings.TPDB))
        assertEquals("tpdb", row.scenesFirst)
        val back = ServerArtSettings.fromServer(row.copy(scenesFirst = "stashdb"), art, scenes).second
        assertEquals(SceneMetadataSettings.STASHDB, back.scenesFirst)
        assertEquals("stashdb", ServerArtSettings.toServer(art, back).scenesFirst)
    }

    /** A server from before it says nothing of it and refuses a field it doesn't know. */
    @Test fun anOlderServersSettingsStayWithoutIt() {
        assertNull(ServerArtSettings.toServer(art, scenes).scenesFirst)
        val older = ServerArtSettings.toServer(art, scenes)
        val back = ServerArtSettings.fromServer(older, art, scenes.copy(scenesFirst = SceneMetadataSettings.TPDB)).second
        assertNull(back.scenesFirst)
        assertNull(ServerArtSettings.toServer(art, back).scenesFirst)
    }
}
