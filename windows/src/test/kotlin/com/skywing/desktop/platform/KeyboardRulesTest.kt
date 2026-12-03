package com.skywing.desktop.platform

import com.skywing.desktop.platform.FocusCause.FINGER
import com.skywing.desktop.platform.FocusCause.KEY
import com.skywing.desktop.platform.FocusCause.MOUSE
import com.skywing.desktop.platform.KeyboardSetting.ALWAYS
import com.skywing.desktop.platform.KeyboardSetting.AUTOMATIC
import com.skywing.desktop.platform.KeyboardSetting.NEVER
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When SkyWing opens the touch keyboard (M5 Part 1, spec 6.2), and where the choice is kept (spec 6.6). */
class KeyboardRulesTest {
    private val node = Preferences.userRoot().node("com/skywing/desktop/test-input-" + System.nanoTime())

    @AfterTest fun removeNode() = node.removeNode()

    @Test fun automaticOpensForAFinger() {
        assertTrue(shouldOpen(AUTOMATIC, FINGER) { false })
    }

    @Test fun automaticOpensForAMouseOnlyOnAHandheld() {
        assertTrue(shouldOpen(AUTOMATIC, MOUSE) { true })
        assertFalse(shouldOpen(AUTOMATIC, MOUSE) { false })
    }

    @Test fun automaticNeverOpensForKeys() {
        var asked = 0
        assertFalse(shouldOpen(AUTOMATIC, KEY) { asked++; true })
        assertEquals(0, asked, "keys never need the handheld facts")
    }

    @Test fun alwaysAndNever() {
        FocusCause.entries.forEach { cause ->
            assertTrue(shouldOpen(ALWAYS, cause) { false }, "Always, $cause")
            assertFalse(shouldOpen(NEVER, cause) { true }, "Never, $cause")
        }
    }

    @Test fun handheldNeedsTouchTabletAndControllerOrSmallScreen() {
        assertTrue(HandheldFacts(builtInTouch = true, tabletPosture = true, controller = true, screenInches = null).handheld)
        assertTrue(HandheldFacts(builtInTouch = true, tabletPosture = true, controller = false, screenInches = 8.8).handheld)
        assertFalse(HandheldFacts(builtInTouch = true, tabletPosture = true, controller = false, screenInches = 13.3).handheld)
        assertFalse(HandheldFacts(builtInTouch = true, tabletPosture = true, controller = false, screenInches = null).handheld)
        // The laptop: Windows' tablet flag is on, but it has no touch screen.
        assertFalse(HandheldFacts(builtInTouch = false, tabletPosture = true, controller = true, screenInches = 8.8).handheld)
        // Windows says a keyboard is attached.
        assertFalse(HandheldFacts(builtInTouch = true, tabletPosture = false, controller = true, screenInches = 8.8).handheld)
    }

    @Test fun settingIsSavedByName() {
        assertEquals(AUTOMATIC, KeyboardPreferences(node).setting())
        KeyboardPreferences(node).setSetting(NEVER)
        assertEquals("NEVER", node.get("touchKeyboard", null))
        assertEquals(NEVER, KeyboardPreferences(node).setting())
        node.put("touchKeyboard", "BOGUS")
        assertEquals(AUTOMATIC, KeyboardPreferences(node).setting())
    }

    @Test fun choicesReadAsTheSettingShowsThem() {
        assertEquals(listOf("Automatic", "Always", "Never"), KeyboardSetting.entries.map { it.label })
    }
}
