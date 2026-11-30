package com.skywing.desktop.automation

import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.awt.event.KeyEvent
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * End-to-end tests that drive the packaged SkyWing test image through Java Access Bridge, as a screen reader would.
 * Each test starts its own app on temporary data (see [SkyWingTestApp]) and closes it afterwards.
 *
 * They open real windows, so they run only with SKYWING_TEST_AUTOMATION=true, after `createDistributable`.
 */
class SkyWingAutomationTest {
    @Before
    fun requireOptIn() {
        assumeTrue("Set SKYWING_TEST_AUTOMATION=true to run UI automation", System.getenv("SKYWING_TEST_AUTOMATION") == "true")
    }

    @Test
    fun navigatesFromFoldersToPlaybackSettingsAndBack() = SkyWingTestApp.launch("navigation").use { app ->
        // M3: Home is the start page (decision O3).
        assertTrue(app.find("Home", TAB).selected, "SkyWing opens on Home")
        app.activate("Folders", TAB)
        app.find("Add", BUTTON)

        app.openSettingsPage("Playback")

        val switches = app.withScreen { s -> s.nodes.filter { it.roleName == CHECK_BOX } }
        assertEquals(PLAYBACK_SWITCHES, switches.map { it.label }.toSet(), "Playback switches: $switches")
        switches.forEach { switch ->
            assertTrue(switch.enabled && switch.focusable, "$switch can be reached and used")
            assertEquals(listOf("click"), switch.actions, "$switch has one click action")
            assertEquals(if (switch.checked) "1" else "0", switch.value, "$switch value matches its checked state")
            assertEquals("", switch.name, "$switch is labelled by description, so NVDA does not call it read only")
        }

        app.backToSettingsList()
        app.activate("Folders", TAB)
        app.waitUntil("Folders to be selected") { s -> ControlQuery.single(s.nodes, "Folders", TAB).selected }
        app.find("Add", BUTTON)
        assertTrue(app.isAbsent("Back to Settings", BUTTON) && app.isAbsent("Playback", TAB), "Playback settings are closed")
    }

    @Test
    fun playbackSwitchesToggleAndPersistOnlyInIsolatedPreferences() {
        val registryBefore = registry(PLAYBACK_KEY)
        val seeded = SkyWingTestApp.launch("switches") { root, _ ->
            root.node(PLAYBACK_NODE).apply { putBoolean(LOWER, false); putBoolean(VRR, false) }
        }
        // The data stays for a relaunch; delete it whatever happens, even when a step fails.
        try {
            try {
                seeded.openPlayback()
                seeded.toggle(LOWER_LABEL, to = true)
                seeded.toggle(VRR_LABEL, to = true)
                seeded.waitForPreference(LOWER, true)
                seeded.waitForPreference(VRR, true)
            } finally {
                seeded.close(keepData = true)
            }

            SkyWingTestApp.launch("switches-relaunch", dataDir = seeded.dataDir).use { app ->
                app.openPlayback()
                assertTrue(app.find(LOWER_LABEL, CHECK_BOX).checked, "the change survived a restart")
                assertTrue(app.find(VRR_LABEL, CHECK_BOX).checked, "the change survived a restart")
                app.toggle(LOWER_LABEL, to = false)
                app.toggle(VRR_LABEL, to = false)
                app.waitForPreference(LOWER, false)
                app.waitForPreference(VRR, false)
            }
            assertEquals(registryBefore, registry(PLAYBACK_KEY), "the user's registry preferences were not touched")
        } finally {
            seeded.close()
        }
    }

    @Test
    fun folderPickerCheckBoxesRefuseUnsafeActionsAndAddTheTickedFolder() {
        val registryBefore = registry(LOCAL_FOLDERS_KEY)
        lateinit var library: File
        SkyWingTestApp.launch("folder-picker") { root, dir ->
            library = dir.resolve("Library").toFile()
            File(library, "Movies").mkdirs()
            File(library, "Movies/clip.mp4").writeBytes(ByteArray(0))
            root.node(LOCAL_FOLDERS_NODE).apply { putInt("count", 1); put("folder.0", library.absolutePath) }
        }.use { app ->
            // M3: SkyWing opens on Home; Add is on the Folders page. Folders opens on Virtual folders the first time
            // (owner, 2026-11-29), and this is the Custom folders picker.
            app.activate("Folders", TAB)
            app.activate("Custom folders", TAB)
            app.activate("Add", BUTTON)
            app.activate("Add drive folders", LABEL)
            // The menu item (focusable) and the dialog title (not focusable) share a label while the menu fades out.
            // Wait until the dialog is open and the menu has gone, so nothing below can match the menu.
            app.waitUntil("the folder picker to open and the Add menu to close") { s ->
                val same = s.nodes.filter { ControlQuery.matches(it, "Add drive folders", LABEL) }
                val home = s.nodes.firstOrNull { ControlQuery.matches(it, "Home", TAB) }
                if (same.size != 1 || same[0].focusable || home == null || s.nodes.none { ControlQuery.matches(it, "Cancel", BUTTON) }) {
                    return@waitUntil false
                }
                // The menu's popup stays empty for a moment after its items have gone; until it has gone too, the
                // window's layers (the dialog, the page) can still move, and with them the dialog's path.
                val scene = commonPath(same[0].path, home.path)
                val layers = s.nodes.filter { it.path.startsWith("$scene/") && '/' !in it.path.removePrefix("$scene/") }
                layers.all { layer -> s.nodes.any { it.path.startsWith(layer.path + "/") } }
            }
            // The dialog's title: the menu item of the same name can take the focus, the title can't.
            val dialog = app.find("Add drive folders", LABEL, where = { !it.focusable }).parentPath
            val inDialog: (JabNode) -> Boolean = { it.path.startsWith("$dialog/") }

            // Two "Add" buttons now exist: the toolbar's, behind the dialog, and the dialog's. Neither is guessed.
            val ambiguous = assertFailsWith<AssertionError> { app.activate("Add", BUTTON) }
            assertTrue("Ambiguous: 2" in ambiguous.message!!, ambiguous.message)
            assertFalse(app.find("Add", BUTTON, where = inDialog).enabled, "Add waits for a ticked folder")
            val refused = assertFailsWith<AssertionError> { app.activate("Add", BUTTON, where = inDialog) }
            assertTrue("disabled" in refused.message!!, refused.message)
            assertTrue(app.find("0 folders chosen", LABEL).enabled)

            val root = library.absolutePath
            assertFalse(app.find(root, CHECK_BOX).checked)
            app.toggle(root, to = true)
            app.find("1 folder chosen", LABEL)
            assertTrue(app.find("Add", BUTTON, where = inDialog).enabled, "Add is enabled once a folder is ticked")

            app.toggle(SUBFOLDERS_LABEL, to = false)
            app.toggle(SUBFOLDERS_LABEL, to = true)

            app.activate("Add", BUTTON, where = inDialog)
            app.waitUntil("the folder picker to close") { s -> s.nodes.none { ControlQuery.matches(it, "Add drive folders", LABEL) } }
            // M3: a folder card is a button for screen readers (M3 design brief 5.7).
            app.find("Library", BUTTON)
            app.find("Add", BUTTON)
        }
        assertEquals(registryBefore, registry(LOCAL_FOLDERS_KEY), "the user's registry preferences were not touched")
    }

    /**
     * Esc goes back on a page with no back of its own, as the mouse back button does (M3 review), also when nothing has
     * the focus after a click on the rail. Alt+← can't be checked this way: a posted key carries no Alt.
     */
    @Test
    fun escGoesBackFromVideosToHome() = SkyWingTestApp.launch("esc-back").use { app ->
        app.waitUntil("Home to be selected") { s -> ControlQuery.single(s.nodes, "Home", TAB).selected }
        app.activate("Videos", TAB)
        app.waitUntil("Videos to be selected") { s -> ControlQuery.single(s.nodes, "Videos", TAB).selected }
        WindowShots.postEscape(app.mainWindow())
        app.waitUntil("Esc to go back to Home") { s -> ControlQuery.single(s.nodes, "Home", TAB).selected }
    }

    /** A held Esc goes back once: Windows repeats a held key, and back swaps two pages, so repeats must not flip them. */
    @Test
    fun holdingEscGoesBackOnce() = SkyWingTestApp.launch("esc-held").use { app ->
        app.waitUntil("Home to be selected") { s -> ControlQuery.single(s.nodes, "Home", TAB).selected }
        app.activate("Videos", TAB)
        app.waitUntil("Videos to be selected") { s -> ControlQuery.single(s.nodes, "Videos", TAB).selected }
        // Four presses: on a build that goes back on each, the two pages swap four times and it ends on Videos.
        Win32.postKeyHeld(app.mainWindow(), KeyEvent.VK_ESCAPE, SCAN_ESCAPE, repeats = 3, gapMs = 250)
        Thread.sleep(1_000)
        assertTrue(app.find("Home", TAB).selected, "a held Esc went back to Home once and stayed there")
    }

    /** Ctrl+F reaches the page's search after a mouse click on the navigation, where nothing in the page has the focus. */
    @Test
    fun ctrlFAfterAMouseClickOnTheNavigationGoesToTheSearch() = SkyWingTestApp.launch("ctrl-f").use { app ->
        app.waitUntil("Home to be selected") { s -> ControlQuery.single(s.nodes, "Home", TAB).selected }
        RealInput.click(app.find("Videos", TAB))
        app.waitUntil("Videos to be selected") { s -> ControlQuery.single(s.nodes, "Videos", TAB).selected }
        RealInput.press(KeyEvent.VK_CONTROL, KeyEvent.VK_F)
        app.waitUntil("the search box to have the focus") { s ->
            s.nodes.any { it.roleName == "text" && it.description == "Search videos" && "focused" in it.states }
        }
    }

    /**
     * Review focus 1: Esc with a menu open closes only the menu, also after the video was clicked with the mouse (which
     * may leave AWT's focus on the video's Canvas), and never also goes back a page.
     */
    @Test
    fun escWithAMenuOpenClosesOnlyTheMenuAfterTheVideoWasClicked() {
        val media = Files.createTempDirectory("skywing-e2e-esc-menu-").toFile()
        try {
            val clip = TestMedia.encode(media, TestMedia.MP4_H264.copy(seconds = 30))
            SkyWingTestApp.launch("esc-menu", args = listOf(clip.absolutePath)).use { app ->
                val player = PlayerControls(app)
                player.waitAdvancing("the video")
                // A real click on the picture, a little above the middle (the controls are at the top and the bottom).
                val content = WindowShots.client(app.mainWindow())
                RealInput.clickAt((content.left + content.right) / 2, content.top + (content.bottom - content.top) * 2 / 5)
                player.press("Back to the library")
                app.waitUntil("the library to show") { s -> s.nodes.none { ControlQuery.matches(it, "Seek", PlayerControls.LABEL) } }
                app.activate("Videos", TAB)
                app.waitUntil("Videos to be selected") { s -> ControlQuery.single(s.nodes, "Videos", TAB).selected }
                app.activate("View", BUTTON)
                // The View menu's rows (canvas board 2) each show their current choice: "Show as" then "Grid".
                app.waitUntil("the View menu to open") { s -> s.nodes.any { it.label.startsWith("Show as") } }
                RealInput.press(KeyEvent.VK_ESCAPE)
                app.waitUntil("Esc to close the View menu") { s -> s.nodes.none { it.label.startsWith("Show as") } }
                Thread.sleep(800)
                assertTrue(app.find("Videos", TAB).selected, "Esc closed the menu and stayed on Videos")
            }
        } finally {
            media.deleteRecursively()
        }
    }

    /**
     * Esc with a dialog open on a Settings page in one pane closes only the dialog, and the next Esc goes back to the list
     * (layout check, 2026-11-30: the first Esc left the page and took the dialog with it, Review suggestions included).
     */
    @Test
    fun escWithADialogOpenOnANarrowSettingsPageClosesOnlyTheDialog() = SkyWingTestApp.launch("esc-dialog-settings").use { app ->
        app.waitUntil("Home to be selected") { s -> ControlQuery.single(s.nodes, "Home", TAB).selected }
        WindowShots.setContentSizeDp(app.mainWindow(), 680, 720)
        app.openSettingsPage("Pages and cards")
        // The button may be below the fold: Tab to it (the focus scrolls it into view) and press Enter. A click on the
        // page's title first brings SkyWing to the front, so the keys reach it.
        RealInput.click(app.find("Pages and cards", "label"))
        var tabs = 0
        while (app.withScreen { s -> s.nodes.none { ControlQuery.matches(it, "Reset view settings", BUTTON) && "focused" in it.states } }) {
            check(++tabs <= 40) { "Tab never reached Reset view settings" }
            RealInput.press(KeyEvent.VK_TAB)
            Thread.sleep(150)
        }
        RealInput.press(KeyEvent.VK_ENTER)
        app.waitUntil("the dialog to open") { s -> s.nodes.any { it.label == "Reset view settings?" } }
        RealInput.press(KeyEvent.VK_ESCAPE)
        app.waitUntil("Esc to close the dialog") { s -> s.nodes.none { it.label == "Reset view settings?" } }
        Thread.sleep(800)
        assertFalse(app.isAbsent("Back to Settings", BUTTON), "Esc closed the dialog and stayed on Library")
        RealInput.press(KeyEvent.VK_ESCAPE)
        app.waitUntil("the next Esc to go back to the list") { s -> s.nodes.none { ControlQuery.matches(it, "Back to Settings", BUTTON) } }
    }

    /** B13: the Google Images browser (JCEF, about 150 MB) loads only when that tab of Change cover opens. */
    @Test
    fun theGoogleImagesBrowserIsNotLoadedAtStartOrOnOtherPages() = SkyWingTestApp.launch("no-browser").use { app ->
        app.waitUntil("Home to be selected") { s -> ControlQuery.single(s.nodes, "Home", TAB).selected }
        listOf("Videos", "Settings", "Folders").forEach { page ->
            app.activate(page, TAB)
            app.waitUntil("$page to be selected") { s -> ControlQuery.single(s.nodes, page, TAB).selected }
        }
        Thread.sleep(2_000)
        val modules = app.loadedModules()
        assertTrue("jvm.dll" in modules, "the module list is SkyWing's own: $modules")
        assertEquals(emptySet(), modules intersect BROWSER_DLLS, "browser DLLs loaded without the Google Images tab")
        val unpacked = app.dataDir.resolve("LocalAppData").resolve("SkyWing").resolve("browser").toFile()
        assertFalse(unpacked.exists(), "the browser was unpacked without the Google Images tab")
    }

    private fun SkyWingTestApp.openPlayback() = openSettingsPage("Playback")

    /** Toggles a check box once and waits for its new state. The action is never repeated. */
    /** The path two controls' paths share, as the accessibility tree prints it. */
    private fun commonPath(a: String, b: String): String =
        a.split('/').zip(b.split('/')).takeWhile { (x, y) -> x == y }.joinToString("/") { it.first }

    private fun SkyWingTestApp.toggle(label: String, to: Boolean) {
        assertEquals(!to, find(label, CHECK_BOX).checked, "'$label' starts ${if (to) "unchecked" else "checked"}")
        activate(label, CHECK_BOX)
        waitUntil("'$label' to become ${if (to) "checked" else "unchecked"}") { s -> ControlQuery.single(s.nodes, label, CHECK_BOX).checked == to }
    }

    private fun SkyWingTestApp.waitForPreference(key: String, value: Boolean) =
        waitUntil("$key=$value in ${preferencesFile.fileName}") { preferences().node(PLAYBACK_NODE).get(key, null) == value.toString() }

    /** The user's real java.util.prefs registry key, as text, to prove tests leave it alone. */
    private fun registry(key: String): String {
        val process = ProcessBuilder("reg", "query", key, "/s").redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        process.waitFor()
        return text.trim()
    }

    private companion object {
        const val TAB = "page tab"
        const val BUTTON = "push button"
        const val CHECK_BOX = "check box"
        const val LABEL = "label"
        const val SCAN_ESCAPE = 0x01
        val BROWSER_DLLS = setOf("jcef.dll", "libcef.dll", "chrome_elf.dll")

        const val PLAYBACK_NODE = "com/skywing/desktop/playback"
        const val LOCAL_FOLDERS_NODE = "com/skywing/desktop/local-library-folders"
        const val PLAYBACK_KEY = """HKCU\Software\JavaSoft\Prefs\com\skywing\desktop\playback"""
        const val LOCAL_FOLDERS_KEY = """HKCU\Software\JavaSoft\Prefs\com\skywing\desktop\local-library-folders"""
        const val LOWER = "motion.lowerAutomatically"
        const val VRR = "motion.vrr"
        const val LOWER_LABEL = "Lower automatically when needed"
        const val VRR_LABEL = "Let VRR control refresh (fullscreen)"
        const val SCREEN_SIZE_LABEL = "Smooth at screen size"
        const val SUBFOLDERS_LABEL = "Include sub folders"
        val PLAYBACK_SWITCHES = setOf("Motion smoothing", VRR_LABEL, LOWER_LABEL, SCREEN_SIZE_LABEL)
    }
}

/** The matching rule itself, without a window. */
class ControlQueryTest {
    private data class Control(override val name: String, override val description: String, override val roleName: String, override val enabled: Boolean = true) : ControlView

    private val controls = listOf(
        Control("Add", "", "push button"),
        Control("", "Motion smoothing", "check box"),
        Control("Motion smoothing", "", "label"),
        Control("Frame rate", "", "label"),
        Control("Frame rate", "", "label", enabled = false),
        Control("Seek", "Playback position", "label"),
    )

    @Test fun matchesNameAndRole() = assertEquals(controls[0], ControlQuery.single(controls, "Add", "push button"))

    @Test fun fallsBackToDescriptionOnlyWhenTheNameIsEmpty() {
        assertEquals(controls[1], ControlQuery.single(controls, "Motion smoothing", "check box"))
        assertFailsWith<AssertionError> { ControlQuery.single(controls, "Playback position", "label") }
    }

    @Test fun roleIsRequired() {
        assertEquals(controls[2], ControlQuery.single(controls, "Motion smoothing", "label"))
        val missing = assertFailsWith<AssertionError> { ControlQuery.single(controls, "Add", "check box") }
        assertTrue("No check box labelled 'Add'" in missing.message!!, missing.message)
    }

    @Test fun ambiguousMatchesAreRefusedUnlessNarrowed() {
        val error = assertFailsWith<AmbiguousMatchError> { ControlQuery.single(controls, "Frame rate", "label") }
        assertTrue("Ambiguous: 2" in error.message!!, error.message)
        assertEquals(controls[3], ControlQuery.single(controls, "Frame rate", "label") { it.enabled })
    }
}
