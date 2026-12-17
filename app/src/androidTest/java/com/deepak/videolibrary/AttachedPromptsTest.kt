package com.deepak.videolibrary

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.ui.AttachedSettingsPrompts
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.skywing.api.ArtworkSettings
import com.skywing.api.ArtworkSettingsReply
import com.skywing.api.ProviderKeysSaved
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** A consent changed on an artwork page while attached (Phase 3B, D-107; Build 2): it waits for the admin unlock. */
class AttachedPromptsTest {
    @get:Rule val rule = createComposeRule()
    private val device = ServiceLocator.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private val why = "Changing what may be looked up online needs SkyWing Server's admin password."
    private val shown = mutableStateOf(true)

    /** Attached here to a server that isn't there, with settings as if read from it. Never on a device really attached. */
    @Before fun attach() {
        assumeTrue("this device's library uses a server", device.server == null && device.serverAttachment.read() == null)
        device.startServer().keepServerSettings(ArtworkSettingsReply(ArtworkSettings(neverSet = false), ProviderKeysSaved()))
    }

    @After fun detach() {
        rule.runOnIdle { shown.value = false }
        rule.waitForIdle()
        if (device.serverAttachment.read() == null) {
            device.stopServer()
            device.serverAttachment.clear()
        }
    }

    // The Artwork page holds the prompts twice, one for each of its sections: the phone's prompt would come up twice.
    @Test fun aPageThatHoldsThePromptsTwiceAsksOnce() {
        rule.setContent {
            VideoLibraryTheme {
                if (shown.value) {
                    AttachedSettingsPrompts()
                    AttachedSettingsPrompts()
                }
            }
        }
        device.sceneMetadataPreferences.update { it.copy(enabled = true, allowedOnlineLookup = true) }
        rule.waitUntil(5_000) { rule.onAllNodesWithText(why).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onAllNodesWithText(why).assertCountEquals(1)
        assertTrue(device.attachedSettings!!.passwordNeeded.value)

        rule.onNodeWithText("Cancel").performClick()
        rule.waitUntil(5_000) { !device.attachedSettings!!.passwordNeeded.value }
        rule.waitForIdle()
        rule.onAllNodesWithText(why).assertCountEquals(0)
        assertFalse("the change was dropped", device.sceneMetadataPreferences.settings.value.allowedOnlineLookup)
    }
}
