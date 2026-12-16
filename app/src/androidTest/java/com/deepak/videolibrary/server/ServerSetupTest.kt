package com.deepak.videolibrary.server

import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.ServiceLocator
import com.skywing.api.ArtworkSettingsReply
import com.skywing.api.ProviderKeysSaved
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import com.skywing.api.ArtworkSettings as SharedRow

/**
 * The setup's own calls (Build 2) over a server that does not answer, with a copy of its settings kept from before: an
 * old copy is neither shown as the server's nor written back.
 */
class ServerSetupTest {
    private val device = ServiceLocator.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private var started = false

    @Before fun attach() {
        assumeTrue("this device's library uses a server", device.server == null && device.serverAttachment.read() == null)
        started = true
        device.startServer().keepServerSettings(ArtworkSettingsReply(SharedRow(matchOnline = true, neverSet = false), ProviderKeysSaved(stashdb = true)))
    }

    @After fun detach() {
        if (!started) return
        device.stopServer()
        device.serverAttachment.clear()
    }

    private val setup by lazy { ServerSetup(device.server!!, device.attachedSettings!!) }

    @Test fun anOldCopyIsNotTheServersAnswer() = runBlocking { assertNull(setup.start()) }

    @Test fun nothingIsSavedWithoutAnAnswer() = runBlocking {
        // The kept copy has the look-ups on already: "Saved" would come from that copy alone.
        assertTrue(setup.allow() is SettingsWrite.Failed)
        assertTrue(setup.finish(SetupChoices("stashdb", true, emptySet(), emptySet())) is SettingsWrite.Failed)
    }

    @Test fun theSavedKeysAreTheServers() = assertEquals(listOf(true, false), listOf("stashdb", "tpdb").map(setup::keySaved))
}
