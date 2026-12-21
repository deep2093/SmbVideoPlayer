package com.deepak.videolibrary.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Settings as one flat list (owner, 2026-12-15: "make setting easy ... sorting, rephrasing ... need a linear design"):
 * four groups, most used first, every page one tap from the list, and a search over the rows on every page.
 */
class SettingsPagesTest {
    @Test fun fourGroupsMostUsedFirstEachWithItsPages() {
        assertEquals(listOf("Connection", "Library", "Appearance", "Support"), SETTINGS_GROUPS)
        val byGroup = SETTINGS_GROUPS.associateWith { group -> SETTINGS_PAGES.filter { it.group == group }.map { it.title } }
        assertEquals(listOf("Network drive", "SkyWing Server", "Remote access"), byGroup["Connection"])
        assertEquals(listOf("Scan", "Hidden items", "Artwork", "Online matching", "Player"), byGroup["Library"])
        assertEquals(listOf("Theme", "Videos banner", "Layout"), byGroup["Appearance"])
        assertEquals(listOf("Backup", "Diagnostics", "What's new"), byGroup["Support"])
    }

    @Test fun everyPageIsOnTheListOrOpenedFromAPageThatIs() {
        assertEquals(SETTINGS_PAGES.size, SETTINGS_PAGES.map { it.id }.toSet().size)
        SETTINGS_PAGES.forEach { page ->
            assertTrue(page.id, page.title.isNotBlank())
            if (page.group == null) {
                // At most one level below the list.
                val parent = SETTINGS_PAGES.firstOrNull { it.id == settingsParent(page.id) }
                assertTrue(page.id, parent?.group != null)
            } else {
                assertTrue(page.id, page.group in SETTINGS_GROUPS)
                assertNull(page.id, settingsParent(page.id))
            }
        }
    }

    @Test fun backGoesUpOneLevel() {
        assertEquals("Artwork", settingsParent("Artwork/Movies"))
        assertNull(settingsParent("Artwork"))
        assertEquals("Movie posters", settingsTitle("Artwork/Movies"))
        assertEquals("Settings", settingsTitle("Nowhere"))
    }

    @Test fun searchFindsARowOnAnyPageByAWordInItsName() {
        val keys = searchSettings("key")
        assertTrue(keys.any { it.label == "StashDB key" && it.page == "Matching" })
        assertTrue(keys.any { it.label == "ThePornDB key" && it.page == "Matching" })
        assertEquals(listOf("Matching"), searchSettings("WI-FI").map { it.page }.distinct())
        assertTrue(searchSettings("seek").any { it.page == "Server" })
    }

    /** Build 2: opened from the SkyWing Server page, and found by its name. */
    @Test fun theArtworkSetupIsUnderSkyWingServer() {
        assertEquals("Set up artwork", settingsTitle("Server/Setup"))
        assertEquals("Server", settingsParent("Server/Setup"))
        assertEquals("Server/Setup", searchSettings("set up").single().page)
        assertEquals("Server", searchSettings("fingerprint or pin").single().page)
    }

    /** Phase 4C (D-132): a server-only device has no drive: no Network drive page on the list or in search. */
    @Test fun aServerOnlyDeviceHasNoNetworkDrivePage() {
        assertTrue(settingsListPages(serverOnly = true).none { it.id == "Drive" })
        assertEquals(SETTINGS_PAGES, settingsListPages(serverOnly = false))
        assertTrue(searchSettings("share name", serverOnly = true).none { it.page == "Drive" })
        assertTrue(searchSettings("network drive", serverOnly = true).none { it.page == "Drive" })
        assertEquals("Drive", searchSettings("share name").first().page)
    }

    /** What left the player's three-dot menu (owner, 2026-12-21). */
    @Test fun thePlayersSettingsAreFoundByTheirWords() {
        assertEquals("Player", searchSettings("hold").single().page)
        assertEquals("Player", searchSettings("frame rate").single().page)
        assertEquals("Player", searchSettings("smoothing power").single().page)
        assertEquals(listOf("Diagnostics"), searchSettings("GPU").map { it.page }.distinct())
        assertTrue(searchSettings("calls").isEmpty())
    }

    @Test fun searchFindsAPageByItsName() {
        assertEquals("Theme", searchSettings("theme").first().page)
        assertEquals("Vpn", searchSettings("remote").first().page)
    }

    @Test fun searchReflectsTheMotionAndTouchControlsForTheCurrentTheme() {
        for (studio in listOf(false, true)) {
            assertEquals(SettingsSearchEntry("Haptic feedback", "Theme"), searchSettings("haptic", studio).single())
        }
        assertTrue(searchSettings("theme animations", studio = false).isEmpty())
        assertEquals(SettingsSearchEntry("Theme animations", "Theme"), searchSettings("animations", studio = true).single())
    }

    @Test fun searchWithNothingTypedOrNoMatchShowsNothing() {
        assertTrue(searchSettings("").isEmpty())
        // One switch makes the banner bigger, on a phone as on a tablet (owner, 2026-12-17); there are no sizes to choose.
        assertEquals(listOf("Bigger banner"), searchSettings("bigger").map { it.label })
        assertTrue(searchSettings("banner size").isEmpty())
        assertTrue(searchSettings("   ").isEmpty())
        assertTrue(searchSettings("zzzz").isEmpty())
    }

    @Test fun everySearchResultOpensARealPage() {
        val ids = SETTINGS_PAGES.map { it.id }.toSet()
        assertEquals(SETTINGS_SEARCH.size, SETTINGS_SEARCH.toSet().size)
        SETTINGS_SEARCH.forEach { entry ->
            assertTrue("${entry.label} -> ${entry.page}", entry.page in ids)
            assertTrue(entry.label, entry.label.isNotBlank())
        }
        // Every page can be found by at least one of its rows.
        SETTINGS_PAGES.filter { it.group != null }.forEach { page ->
            assertTrue(page.id, SETTINGS_SEARCH.any { it.page == page.id || settingsParent(it.page) == page.id })
        }
    }
}
