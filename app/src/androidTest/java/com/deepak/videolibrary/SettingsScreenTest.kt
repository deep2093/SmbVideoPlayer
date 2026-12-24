package com.deepak.videolibrary

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.ScanSessionEntity
import com.deepak.videolibrary.data.VirtualSet
import com.deepak.videolibrary.scan.ScanStatus
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.SETTINGS_GROUPS
import com.deepak.videolibrary.ui.SETTINGS_PAGES
import com.deepak.videolibrary.ui.SettingsScreen
import com.deepak.videolibrary.ui.VideoLibraryTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/**
 * Settings as redesigned (owner, 2026-12-15: "make setting easy ... need a linear design with ease of understanding"):
 * one list in four groups, every page one tap away and one tap back, a search over the rows, and on a wide screen the
 * list and the page side by side.
 */
class SettingsScreenTest {
    @get:Rule val rule = appComposeRule()

    /** Runs [body] with Settings on screen over an empty library of its own. [wide] forces a tablet-sized screen. */
    private fun withSettings(wide: Boolean = false, prepare: (ServiceLocator) -> Unit = {}, body: (LibraryViewModel) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val services = ServiceLocator(app, "settings-test-${UUID.randomUUID()}", SettingsStore(app))
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
        })[LibraryViewModel::class.java]
        val visible = mutableStateOf(true)
        try {
            prepare(services)
            rule.setContent {
                if (visible.value) {
                    VideoLibraryTheme {
                        if (wide) {
                            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(1200.dp, 800.dp))) { SettingsScreen(vm) }
                        } else {
                            SettingsScreen(vm)
                        }
                    }
                }
            }
            rule.waitForIdle()
            body(vm)
        } finally {
            rule.runOnIdle { visible.value = false }
            rule.waitForIdle()
            owner.viewModelStore.clear()
            services.db.close()
        }
    }

    /** The pages that open as a Settings page (What's new and Hidden items open something else). */
    private val pages = SETTINGS_PAGES.filter { it.group != null && it.id != "WhatsNew" && it.id != "Hidden" }

    @Test fun theListHasFourGroupsAndEveryPageOnIt() = withSettings {
        SETTINGS_GROUPS.forEach { group -> rule.onNodeWithText(group).performScrollTo().assertIsDisplayed() }
        SETTINGS_PAGES.filter { it.group != null }.forEach { page -> rule.onNodeWithText(page.title).performScrollTo().assertIsDisplayed() }
    }

    @Test fun everyPageOpensWithOneTapAndComesBackWithOne() = withSettings { vm ->
        pages.forEach { page ->
            rule.onNodeWithText(page.title).performScrollTo().performClick()
            rule.waitForIdle()
            rule.runOnIdle { assertEquals(page.id, vm.ui.settingsSection) }
            rule.onNodeWithContentDescription("Back to Settings").performClick()
            rule.waitForIdle()
            rule.runOnIdle { assertNull(page.id, vm.ui.settingsSection) }
        }
    }

    @Test fun searchFindsARowAndOpensItsPage() = withSettings { vm ->
        rule.onNode(hasSetTextAction()).performTextInput("key")
        rule.waitForIdle()
        // The same key is on two pages: SkyWing Server and Online matching.
        rule.onAllNodesWithText("StashDB key").assertCountEquals(2)
        rule.onAllNodesWithText("Network drive").assertCountEquals(0)
        rule.onAllNodesWithText("StashDB key").onFirst().performClick()
        rule.waitForIdle()
        rule.runOnIdle { assertEquals("Server", vm.ui.settingsSection) }
    }

    /** The Videos banner page (owner, 2026-12-15): off until switched on, and its other rows wait for the switch. */
    @Test fun theVideosBannerIsOffUntilYouSwitchItOn() = withBannerChoices { prefs ->
        withSettings { vm ->
            // The Settings list says Off.
            rule.onNodeWithText("Videos banner").performScrollTo().performClick()
            rule.waitForIdle()
            rule.runOnIdle { assertEquals("Banner", vm.ui.settingsSection) }
            rule.onNodeWithText("Show banner").assertIsDisplayed()
            rule.onNodeWithText("Folders").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("None").assertIsDisplayed()
            rule.onNodeWithText("Newest").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Shuffle").performScrollTo().assertIsDisplayed()
            rule.runOnIdle { assertEquals(false, prefs.getBoolean("on", false)) }

            rule.onNodeWithText("Show banner").performScrollTo().performClick()
            rule.waitForIdle()
            rule.runOnIdle { assertEquals(true, prefs.getBoolean("on", false)) }
            rule.onNodeWithText("Shuffle").performScrollTo().performClick()
            rule.waitForIdle()
            rule.runOnIdle { assertEquals("SHUFFLE", prefs.getString("order", null)) }
        }
    }

    /**
     * One switch makes the banner bigger, on a phone as on a tablet (owner, 2026-12-17: "default is standard and bigger
     * as an option toggle"): off at first, and it waits for the banner itself, as the other rows do.
     */
    @Test fun oneSwitchMakesTheBannerBigger() = withBannerChoices { prefs ->
        withSettings {
            rule.onNodeWithText("Videos banner").performScrollTo().performClick()
            rule.waitForIdle()
            val row = rule.onNodeWithText("Bigger banner")
            // On or off is said by the switch at the row's end.
            val switch = rule.onNode(isToggleable() and hasAnyAncestor(hasText("Bigger banner")))
            row.performScrollTo().assertIsNotEnabled()
            switch.assertIsOff()

            rule.onNodeWithText("Show banner").performScrollTo().performClick()
            rule.waitForIdle()
            row.performScrollTo().performClick()
            rule.waitForIdle()
            switch.assertIsOn()
            rule.runOnIdle { assertEquals(true, prefs.getBoolean("large", false)) }
            row.performClick()
            rule.waitForIdle()
            switch.assertIsOff()
            rule.runOnIdle { assertEquals(false, prefs.getBoolean("large", true)) }
        }
    }

    /**
     * Owner's report, 2026-12-15: after a scan the Scan page offers "Scan details", and "when hit on that tab its
     * crashed the app". The sheet opens and shows the scan's numbers.
     */
    @Test fun scanDetailsOpensAndShowsTheScansNumbers() {
        // The page shows the scan of its own library, also on a device whose own library is attached to SkyWing
        // Server: there it showed the server's scan instead, with no "Scan details" (the owner's phone, 2026-12-16).
        val device = ServiceLocator.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val startedHere = device.server == null
        if (startedHere) device.startServer()
        try {
            withSettings(
                prepare = { services ->
                    runBlocking { services.db.dao().insertSession(ScanSessionEntity(mode = "REFRESH", status = ScanStatus.COMPLETED, startedAt = 1)) }
                },
            ) {
                rule.onNodeWithText("Scan").performScrollTo().performClick()
                rule.waitUntil(10_000) { rule.onAllNodesWithText("Scan details").fetchSemanticsNodes().isNotEmpty() }
                rule.onNodeWithText("Scan details").performScrollTo().performClick()
                rule.waitUntil(10_000) { rule.onAllNodesWithText("Folders read").fetchSemanticsNodes().isNotEmpty() }
                rule.onNodeWithText("Folders read").assertIsDisplayed()
                rule.onNodeWithText("Videos found").assertIsDisplayed()
            }
        } finally {
            if (startedHere) device.stopServer()
        }
    }

    /** The artwork setup (Build 2) can be found by search with no server attached: it says so and leads to the way there. */
    @Test fun theArtworkSetupNeedsAServer() {
        val device = ServiceLocator.get(InstrumentationRegistry.getInstrumentation().targetContext)
        org.junit.Assume.assumeTrue("this device's library uses a server", device.server == null)
        withSettings { vm ->
            rule.onNode(hasSetTextAction()).performTextInput("set up artwork")
            rule.waitForIdle()
            rule.onAllNodesWithText("Set up artwork").onFirst().performClick()
            rule.waitForIdle()
            rule.runOnIdle { assertEquals("Server/Setup", vm.ui.settingsSection) }
            rule.onNodeWithText("Pair with your SkyWing Server first.").assertIsDisplayed()
            rule.onNodeWithText("SkyWing Server").performClick()
            rule.waitForIdle()
            rule.runOnIdle { assertEquals("Server", vm.ui.settingsSection) }
        }
    }

    @Test fun searchSaysSoWhenNothingMatches() = withSettings {
        rule.onNode(hasSetTextAction()).performTextInput("zzzz")
        rule.waitForIdle()
        rule.onNodeWithText("No settings match", substring = true).assertIsDisplayed()
    }

    @Test fun onAWideScreenTheListStaysBesideThePage() = withSettings(wide = true) { vm ->
        // Before anything is picked the Theme page is beside the list.
        rule.onNodeWithText("Network drive").assertIsDisplayed()
        rule.onNodeWithText("Glass effect").assertIsDisplayed()
        rule.onNodeWithText("Layout").performScrollTo().performClick()
        rule.waitForIdle()
        rule.runOnIdle { assertEquals("Layout", vm.ui.settingsSection) }
        rule.onNodeWithText("Folder tabs").assertIsDisplayed()
        rule.onNodeWithText("Network drive").assertExists()
    }

    @Test fun smartFramingDefaultsOnAndIsIndependentOfBigger() = withBannerChoices { prefs ->
        withSettings {
            rule.onNodeWithText("Videos banner").performScrollTo().performClick()
            val row = rule.onNodeWithText("Smart framing")
            val switch = rule.onNode(isToggleable() and hasAnyAncestor(hasText("Smart framing")))
            row.performScrollTo().assertIsNotEnabled()
            switch.assertIsOn()
            rule.onNodeWithText("Show banner").performScrollTo().performClick()
            row.performScrollTo().performClick()
            rule.waitForIdle()
            switch.assertIsOff()
            rule.runOnIdle {
                assertEquals(false, prefs.getBoolean("smartFraming", true))
                assertEquals(false, prefs.getBoolean("large", false))
            }
        }
    }

    // ---- The folders from before all devices shared them (Phase 6C, D-206) ----

    private val putBack = "Put back the folders from before sharing"

    @Test fun thePutBackRowIsThereOnlyWithACopy() = withSettings { vm ->
        rule.runOnIdle { vm.ui.settingsSection = "Backup" }
        rule.waitForIdle()
        rule.onNodeWithText("Export library").assertIsDisplayed()
        rule.onAllNodesWithText(putBack).assertCountEquals(0)
    }

    @Test fun puttingBackAddsOnly() {
        lateinit var services: ServiceLocator
        withSettings(prepare = { made ->
            services = made
            runBlocking {
                made.folders.changeVirtual { listOf(VirtualSet("v1", "Sample", listOf("A")), VirtualSet("v2", "Lost")) }
                made.foldersCopy.keep(0)
                made.folders.changeVirtual { listOf(VirtualSet("v1", "Sample", listOf("B")), VirtualSet("v3", "New")) }
            }
        }) { vm ->
            rule.runOnIdle { vm.ui.settingsSection = "Backup" }
            rule.waitForIdle()
            rule.onNodeWithText(putBack).performScrollTo().performClick()
            val day = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.ENGLISH).format(java.util.Date(services.foldersCopy.madeAt().single()))
            rule.onNodeWithText("This device's folders as they were on $day come back. Folders you have now stay.").assertIsDisplayed()
            assertEquals("nothing before the answer", 2, runBlocking { services.folders.virtualNow() }.size)
            rule.onNodeWithText("Put back").performClick()
            rule.waitUntil(10_000) { vm.notice == "The folders from before sharing are back." }
            val now = runBlocking { services.folders.virtualNow() }
            assertEquals(listOf("Sample", "New", "Lost"), now.map { it.name })
            assertEquals(listOf("B", "A"), now.first().folders)
        }
    }
}
