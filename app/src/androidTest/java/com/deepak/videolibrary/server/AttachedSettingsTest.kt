package com.deepak.videolibrary.server

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.artwork.ArtworkPreferences
import com.deepak.videolibrary.metadata.SceneMetadataPreferences
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.skywing.api.ArtworkSettingsReply
import com.skywing.api.ProviderKeysSaved
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import com.skywing.api.ArtworkSettings as SharedRow

/** The settings while attached (Phase 3B, D-107): changes reach the server's one row whole. */
class AttachedSettingsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val id = "attached-settings-test-${System.nanoTime()}"
    private val art = ArtworkPreferences(context, id)
    private val scenes = SceneMetadataPreferences(context, id)
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    @Volatile private var kept: ArtworkSettingsReply? = ArtworkSettingsReply(
        SharedRow(enabled = true, videoMode = "autoFrame", adultConsent = true, matchOnline = false, neverSet = false),
        ProviderKeysSaved(),
    )
    private val firstSave = CompletableDeferred<Unit>()
    @Volatile private var saves = 0
    private val gate = AdminGate({ ApiResult.Ok(Unit) })
    private val shared = SharedSettings(
        kept = { kept },
        save = { row ->
            saves++
            firstSave.await()
            ApiResult.Ok(ArtworkSettingsReply(row.copy(neverSet = false), ProviderKeysSaved()))
        },
        keep = { kept = it },
        gate = gate,
    )

    /** The server's row as it is kept: nobody changed it meanwhile. */
    private val reread: suspend () -> ApiResult<ArtworkSettingsReply> = { ApiResult.Ok(kept!!) }

    /** On for this device alone; it stays on only with the device's own consent. */
    private fun portraitsOnVideosHere() {
        art.update { it.copy(adultConsent = true, portraitsOnVideos = true) }
        assertEquals(true, art.deviceSettings.value.portraitsOnVideos)
    }

    @After fun close() {
        scope.cancel()
        context.getSharedPreferences("artwork-settings-$id", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("scene-metadata-$id", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun bothKept() = kept!!.settings.let { it.collageTiles == 6 && it.portraitSections == listOf(SceneMetadataSettings.SECTION_VIRTUAL) }

    // Final review I5: one tap that changes both settings stores keeps both halves on the server.
    @Test fun oneTapChangingBothStoresKeepsBoth() = runBlocking {
        val attached = AttachedSettings(art, scenes, shared, scope) {}
        attached.refresh()
        scenes.update { it.copy(portraitSections = setOf(SceneMetadataSettings.SECTION_VIRTUAL)) }
        art.update { it.copy(collageTiles = 6) }
        firstSave.complete(Unit)
        val deadline = System.currentTimeMillis() + 3_000
        while (!bothKept() && System.currentTimeMillis() < deadline) delay(20)
        delay(300)
        assertEquals(6, kept!!.settings.collageTiles)
        assertEquals(listOf(SceneMetadataSettings.SECTION_VIRTUAL), kept!!.settings.portraitSections)
    }

    // M6 (re-graded): a device-only change (Wi-Fi only) sends nothing, so a device that is not the admin sees no error.
    @Test fun aDeviceOnlyChangeSendsNothing() = runBlocking {
        firstSave.complete(Unit)
        val attached = AttachedSettings(art, scenes, shared, scope) {}
        attached.refresh()
        art.update { it.copy(wifiOnly = !it.wifiOnly) }
        delay(500)
        assertEquals(0, saves)
        assertEquals(null, attached.notice.value)
    }

    // The guided setup (Build 2, design 5.3): one write of both halves, what is this device's own stays here.
    @Test fun applySetupSendsOnceAndReturnsSaved() = runBlocking {
        firstSave.complete(Unit)
        portraitsOnVideosHere()
        val attached = AttachedSettings(art, scenes, shared, scope) {}
        attached.refresh()
        gate.unlock("sample".toCharArray())
        val choices = attached.setupStart()!!.choices.copy(videoPosters = false, portraitSections = setOf(SceneMetadataSettings.SECTION_VIRTUAL))
        assertEquals(SettingsWrite.Saved, attached.applySetup(reread) { applySetupChoices(it.art, it.scenes, choices) })
        assertEquals(1, saves)
        assertEquals(listOf(SceneMetadataSettings.SECTION_VIRTUAL), kept!!.settings.portraitSections)
        assertEquals(true to false, kept!!.settings.matchOnline to kept!!.settings.videoPosters)
        assertEquals("shown at once", setOf(SceneMetadataSettings.SECTION_VIRTUAL), scenes.settings.value.portraitSections)
        assertEquals("only on this device", false, art.deviceSettings.value.portraitsOnVideos)
    }

    @Test fun applySetupNeedsPasswordWhenTheGateIsClosed() = runBlocking {
        firstSave.complete(Unit)
        val attached = AttachedSettings(art, scenes, shared, scope) {}
        attached.refresh()
        assertEquals(SettingsWrite.NeedsPassword, attached.applySetup(reread, ::allowLookUps))
        assertEquals(0, saves)
        assertEquals("the setup asks itself", false, attached.passwordNeeded.value)
    }

    @Test fun applySetupSendsNothingWhenTheServerAlreadyHasIt() = runBlocking {
        firstSave.complete(Unit)
        kept = kept!!.copy(settings = kept!!.settings.copy(matchOnline = true))
        val attached = AttachedSettings(art, scenes, shared, scope) {}
        attached.refresh()
        assertEquals(SettingsWrite.Saved, attached.applySetup(reread, ::allowLookUps))
        assertEquals(0, saves)
    }

    // Final review 2: another device changed the row since this one read it. Only what the steps showed may change.
    @Test fun applySetupChangesTheNewestRow() = runBlocking {
        firstSave.complete(Unit)
        val attached = AttachedSettings(art, scenes, shared, scope) {}
        attached.refresh()
        gate.unlock("sample".toCharArray())
        val choices = attached.setupStart()!!.choices.copy(videoPosters = false)
        val elsewhere = kept!!.copy(settings = kept!!.settings.copy(collageTiles = 6, stashDbEndpoint = "https://stash.example.test/graphql"))
        val result = attached.applySetup({ kept = elsewhere; ApiResult.Ok(elsewhere) }) { applySetupChoices(it.art, it.scenes, choices) }
        assertEquals(SettingsWrite.Saved, result)
        assertEquals(6 to "https://stash.example.test/graphql", kept!!.settings.collageTiles to kept!!.settings.stashDbEndpoint)
        assertEquals(false, kept!!.settings.videoPosters)
    }

    // "Saved" from an old copy would be untrue: the look-ups were turned off on another device meanwhile.
    @Test fun applySetupLooksAgainBeforeItSaysSaved() = runBlocking {
        firstSave.complete(Unit)
        kept = kept!!.copy(settings = kept!!.settings.copy(matchOnline = true))
        val attached = AttachedSettings(art, scenes, shared, scope) {}
        attached.refresh()
        gate.unlock("sample".toCharArray())
        val off = kept!!.copy(settings = kept!!.settings.copy(matchOnline = false))
        assertEquals(SettingsWrite.Saved, attached.applySetup({ kept = off; ApiResult.Ok(off) }, ::allowLookUps))
        assertEquals(1, saves)
        assertEquals(true, kept!!.settings.matchOnline)
    }

    @Test fun applySetupSendsNothingWithoutTheNewestRow() = runBlocking {
        firstSave.complete(Unit)
        portraitsOnVideosHere()
        val attached = AttachedSettings(art, scenes, shared, scope) {}
        attached.refresh()
        gate.unlock("sample".toCharArray())
        val choices = attached.setupStart()!!.choices.copy(portraitSections = setOf(SceneMetadataSettings.SECTION_VIRTUAL))
        val result = attached.applySetup({ ApiResult.Unreachable }) { applySetupChoices(it.art, it.scenes, choices) }
        assertEquals(SettingsWrite.Failed(NEEDS_SERVER), result)
        assertEquals(0, saves)
        assertEquals("this device's own stays too", true, art.deviceSettings.value.portraitsOnVideos)
    }
}
