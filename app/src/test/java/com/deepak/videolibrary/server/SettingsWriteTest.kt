package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkMode
import com.deepak.videolibrary.artwork.ArtworkSettings
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.skywing.api.ArtworkSettingsReply
import com.skywing.api.ProviderKeysSaved
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.skywing.api.ArtworkSettings as SharedRow

/** While attached, the artwork settings are the server's one shared row (Phase 3B, D-107). */
class SettingsWriteTest {
    private var kept: ArtworkSettingsReply? = ArtworkSettingsReply(
        SharedRow(enabled = true, videoMode = "autoFrame", adultConsent = true, matchOnline = false, stashDbEndpoint = "https://stash.example.test/graphql", neverSet = false),
        ProviderKeysSaved(stashdb = true, tpdb = false),
    )
    private val saved = mutableListOf<SharedRow>()
    private var reply: (SharedRow) -> ApiResult<ArtworkSettingsReply> = { ApiResult.Ok(ArtworkSettingsReply(it.copy(neverSet = false), ProviderKeysSaved())) }
    private var now = 1_000L
    private val gate = AdminGate({ ApiResult.Ok(Unit) }, { now })
    private val shared = SharedSettings(
        kept = { kept },
        save = { row -> saved += row; reply(row) },
        keep = { kept = it },
        gate = gate,
    )
    private val device = ArtworkSettings()
    private val scenes = SceneMetadataSettings()

    @Test fun attachedReadsTheServersSettings() {
        val (art, _) = shared.effective(device, scenes)!!
        assertEquals(ArtworkMode.FRAME, art.videoMode)
        assertTrue(art.adultConsent)
        assertTrue(writesGoToServer(attached = true, kept = kept))
    }

    @Test fun attachedChangeGoesToTheServer() = runBlocking {
        val (art, sc) = shared.effective(device, scenes)!!
        assertEquals(SettingsWrite.Saved, shared.write(art.copy(collageTiles = 6), sc))
        assertEquals(6, saved.single().collageTiles)
        assertEquals(6, kept!!.settings.collageTiles)
    }

    @Test fun consentChangeAsksThePasswordFirst() = runBlocking {
        val (art, sc) = shared.effective(device, scenes)!!
        assertEquals(SettingsWrite.NeedsPassword, shared.write(art.copy(adultConsent = false), sc))
        assertTrue("nothing is sent before the password", saved.isEmpty())
        gate.unlock("sample".toCharArray())
        assertEquals(SettingsWrite.Saved, shared.write(art.copy(adultConsent = false), sc))
        now += 10 * 60_000
        assertEquals("an unlock lasts under 10 minutes here", SettingsWrite.NeedsPassword, shared.write(art.copy(adultConsent = true), sc))
        reply = { ApiResult.UnlockRequired }
        gate.unlock("sample".toCharArray())
        assertEquals(SettingsWrite.NeedsPassword, shared.write(art.copy(adultConsent = true), sc))
    }

    @Test fun notAttachedWritesTheDeviceAsToday() {
        assertFalse(writesGoToServer(attached = false, kept = kept))
        kept = null
        assertFalse(writesGoToServer(attached = true, kept = kept))
        assertNull(shared.effective(device, scenes))
    }

    @Test fun copyButtonSendsTheDevicesOwnAndKeepsTheServersConsentAndAddress() = runBlocking {
        val own = ArtworkSettings(collageTiles = 3, adultConsent = false)
        val ownScenes = SceneMetadataSettings(enabled = true, allowedOnlineLookup = true)
        assertEquals(SettingsWrite.Saved, shared.copyDevice(own, ownScenes))
        val row = saved.single()
        assertEquals(3, row.collageTiles)
        assertTrue(row.adultConsent)
        assertFalse(row.matchOnline)
        assertEquals("https://stash.example.test/graphql", row.stashDbEndpoint)
    }

    @Test fun noAnswerKeepsNothing() = runBlocking {
        val before = kept
        reply = { ApiResult.Unreachable }
        val (art, sc) = shared.effective(device, scenes)!!
        assertEquals(SettingsWrite.Failed("This needs SkyWing Server. Try again when it answers."), shared.write(art.copy(collageTiles = 2), sc))
        assertEquals(before, kept)
    }

    @Test fun startUpNeverWritesTheSharedSettings() {
        assertTrue(startUpSwitchesArtworkOn(attached = false, enabled = false))
        assertFalse(startUpSwitchesArtworkOn(attached = true, enabled = false))
        assertFalse(startUpSwitchesArtworkOn(attached = false, enabled = true))
    }

    /** The row the server sent, field for field, is no change of its own (Phase 6C: also with whose scenes come first). */
    @Test fun theServersOwnRowIsNoChange() {
        kept = kept!!.copy(settings = kept!!.settings.copy(scenesFirst = "stashdb"))
        val (art, sc) = shared.effective(device, scenes)!!
        assertTrue(shared.alreadyHas(art, sc))
        assertFalse(shared.alreadyHas(art, sc.copy(scenesFirst = SceneMetadataSettings.TPDB)))
    }
}
