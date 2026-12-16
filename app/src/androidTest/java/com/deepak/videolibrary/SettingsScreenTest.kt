package com.deepak.videolibrary

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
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
    @get:Rule val rule = createComposeRule()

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
            rule.onNodeWithText("Shuffle").assertIsDisplayed()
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
     * Two sizes, one for phones and one for tablets (owner, 2026-12-17), in place of the "Bigger banner" switch: both
     * start where that was, and choosing one leaves the other alone.
     */
    @Test fun theBannerHasASizeForPhonesAndOneForTablets() = withBannerChoices { prefs ->
        prefs.edit().putBoolean("on", true).putBoolean("large", true).commit()
        withSettings {
            rule.onNodeWithText("Videos banner").performScrollTo().performClick()
            rule.waitForIdle()
            rule.onAllNodesWithText("Bigger banner").assertCountEquals(0)
            rule.onNodeWithContentDescription("Phone banner size, Bigger").assertIsSelected()
            rule.onNodeWithContentDescription("Tablet banner size, Bigger").assertIsSelected()

            rule.onNodeWithContentDescription("Phone banner size, XL").performScrollTo().performClick()
            rule.waitForIdle()
            rule.onNodeWithContentDescription("Phone banner size, XL").assertIsSelected()
            rule.onNodeWithContentDescription("Phone banner size, Bigger").assertIsNotSelected()
            rule.onNodeWithContentDescription("Tablet banner size, Bigger").assertIsSelected()
            rule.runOnIdle {
                assertEquals("XL", prefs.getString("size_phone", null))
                assertNull(prefs.getString("size_tablet", null))
            }
        }
    }

    /** With the banner off its sizes show what they are, but take no tap. */
    @Test fun theBannersSizesWaitForTheBanner() = withBannerChoices { prefs ->
        withSettings {
            rule.onNodeWithText("Videos banner").performScrollTo().performClick()
            rule.waitForIdle()
            rule.onNodeWithContentDescription("Tablet banner size, XL").performScrollTo().assertIsNotEnabled().performClick()
            rule.waitForIdle()
            rule.onNodeWithContentDescription("Tablet banner size, Standard").assertIsSelected()
            rule.runOnIdle { assertNull(prefs.getString("size_tablet", null)) }
        }
    }

    /**
     * Runs [body] with no banner choice made. The device's own (its folders, its order) are set aside and put back
     * whole: with folders chosen the page does not say "None", and a test used to drop a saved order (the owner's
     * phone, 2026-12-16).
     */
    private fun withBannerChoices(body: (android.content.SharedPreferences) -> Unit) {
        val prefs = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("videos_banner", android.content.Context.MODE_PRIVATE)
        val before = HashMap(prefs.all)
        prefs.edit().clear().commit()
        try {
            body(prefs)
        } finally {
            prefs.edit().clear().apply {
                for ((key, value) in before) when (value) {
                    is Boolean -> putBoolean(key, value)
                    is String -> putString(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is Float -> putFloat(key, value)
                    is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }.commit()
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
}
