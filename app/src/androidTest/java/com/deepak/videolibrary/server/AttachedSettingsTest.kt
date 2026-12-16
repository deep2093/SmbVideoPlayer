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

    @After fun close() {
        scope.cancel()
        context.getSharedPreferences("artwork-settings-$id", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("scene-metadata-$id", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun bothKept() = kept!!.settings.let { it.collageTiles == 6 && it.portraitSections == listOf(SceneMetadataSettings.SECTION_VIRTUAL) }

    // Final review I5: one tap that changes both settings stores keeps both halves on the server.
    @Test fun oneTapChangingBothStoresKeepsBoth() = runBlocking {
        val attached = AttachedSettings(art, scenes, shared, gate, scope) {}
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
        val attached = AttachedSettings(art, scenes, shared, gate, scope) {}
        attached.refresh()
        art.update { it.copy(wifiOnly = !it.wifiOnly) }
        delay(500)
        assertEquals(0, saves)
        assertEquals(null, attached.notice.value)
    }
}

