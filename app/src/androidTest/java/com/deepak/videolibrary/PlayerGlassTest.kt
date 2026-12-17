package com.deepak.videolibrary

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.ui.GlassSettings
import com.deepak.videolibrary.ui.GpuLabDialog
import com.deepak.videolibrary.ui.LocalGlassSettings
import com.deepak.videolibrary.ui.LocalLibraryTheme
import com.deepak.videolibrary.ui.PlayerDarkColors
import com.deepak.videolibrary.ui.SkyWingQueueDialog
import com.deepak.videolibrary.ui.playerGlass
import com.deepak.videolibrary.ui.playerGlassPanel
import com.deepak.videolibrary.ui.themeFamilies
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Cinema Glass in the player (owner, 2026-12-15): its buttons and menus are a dark see-through veil painted over the
 * picture. Every other theme, and Cinema Glass with the glass effect off, keeps the player it had. A white page stands
 * in for a bright video picture. The windows opened from the player (the queue, the GPU lab) are that glass too.
 */
class PlayerGlassTest {
    @get:Rule val rule = createComposeRule()

    private val picture = Color.White
    private val solid = Color(0xFF1A1A1E)

    private fun show(family: String, glassOn: Boolean = true, content: @Composable () -> Unit) {
        val look = themeFamilies.first { it.key == family }.night
        rule.setContent {
            CompositionLocalProvider(
                LocalLibraryTheme provides look,
                LocalGlassSettings provides GlassSettings(glassOn = glassOn),
            ) {
                Box(Modifier.fillMaxSize().background(picture), contentAlignment = Alignment.Center) { content() }
            }
        }
    }

    @Composable private fun GlassButton() = Box(Modifier.size(96.dp).testTag("glass").playerGlass(CircleShape))

    @Composable private fun GlassPanel() = Box(Modifier.size(160.dp).testTag("glass").playerGlassPanel(RoundedCornerShape(16.dp), solid = solid))

    /** The colour drawn in the middle of the glass, and in the top-left corner of the square it sits in. */
    private fun drawn(): Pair<Color, Color> {
        rule.waitForIdle()
        val bounds = rule.onNodeWithTag("glass").fetchSemanticsNode().boundsInRoot
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        return pixels[bounds.center.x.toInt(), bounds.center.y.toInt()] to pixels[bounds.left.toInt() + 1, bounds.top.toInt() + 1]
    }

    /** The same colour, give or take the rounding of a screen capture. */
    private fun assertColour(expected: Color, actual: Color) {
        assertEquals(expected.red, actual.red, 0.01f)
        assertEquals(expected.green, actual.green, 0.01f)
        assertEquals(expected.blue, actual.blue, 0.01f)
    }

    @Test fun inCinemaGlassARoundButtonIsADarkVeilOverThePicture() {
        show("CINEMA_GLASS") { GlassButton() }
        val (middle, corner) = drawn()
        assertTrue("the veil darkens the picture (${middle.luminance()})", middle.luminance() < 0.5f)
        assertTrue("and the picture still shows through (${middle.luminance()})", middle.luminance() > 0.05f)
        // A circle: nothing is drawn in the corners of its square.
        assertColour(picture, corner)
    }

    @Test fun inTheOtherThemesARoundButtonDrawsNothing() {
        show("OCEAN") { GlassButton() }
        val (middle, corner) = drawn()
        assertColour(picture, middle)
        assertColour(picture, corner)
    }

    @Test fun withTheGlassEffectOffARoundButtonDrawsNothing() {
        show("CINEMA_GLASS", glassOn = false) { GlassButton() }
        val (middle, corner) = drawn()
        assertColour(picture, middle)
        assertColour(picture, corner)
    }

    @Test fun inCinemaGlassAPanelIsAThickVeilThePictureShowsThrough() {
        show("CINEMA_GLASS") { GlassPanel() }
        val middle = drawn().first
        assertTrue("dark enough for white words (${middle.luminance()})", middle.luminance() < 0.18f)
        assertTrue("lighter than the solid panel: the picture shows through", middle.luminance() > solid.luminance() + 0.02f)
    }

    @Test fun inTheOtherThemesAPanelKeepsItsSolidColour() {
        show("OCEAN") { GlassPanel() }
        assertColour(solid, drawn().first)
    }

    @Test fun withTheGlassEffectOffAPanelKeepsItsSolidColour() {
        show("CINEMA_GLASS", glassOn = false) { GlassPanel() }
        assertColour(solid, drawn().first)
    }

    /** An icon button's face is smaller than its touch area: the glass is on the face only. */
    @Test fun insetGlassLeavesTheEdgeOfTheTouchAreaClear() {
        show("CINEMA_GLASS") { Box(Modifier.size(96.dp).testTag("glass").playerGlass(CircleShape, inset = 8.dp)) }
        rule.waitForIdle()
        val bounds = rule.onNodeWithTag("glass").fetchSemanticsNode().boundsInRoot
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        fun fromLeft(distance: Dp) = pixels[(bounds.left + with(rule.density) { distance.toPx() }).toInt(), bounds.center.y.toInt()]
        // Inside the bounds' own circle, but outside the glass.
        assertColour(picture, fromLeft(4.dp))
        assertTrue("glass just inside its edge", fromLeft(13.dp).luminance() < 0.5f)
        assertTrue("glass in the middle", fromLeft(48.dp).luminance() < 0.5f)
    }

    /**
     * The glass must not change who gets a tap. The same buttons stand side by side without glass (Ocean) and with it,
     * over something that takes taps as the video's own gesture area does: wherever a tap lands on or beside a button,
     * it goes to the same one in both.
     */
    @Test fun glassDoesNotChangeWhoGetsATap() {
        val taps = mutableListOf<String>()
        val looks = listOf("plain" to "OCEAN", "glass" to "CINEMA_GLASS").map { (name, key) -> name to themeFamilies.first { it.key == key }.night }
        rule.setContent {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { taps += "video" } })
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    looks.forEach { (name, look) ->
                        CompositionLocalProvider(LocalLibraryTheme provides look, LocalGlassSettings provides GlassSettings()) {
                            // As the top bar's buttons: a 40dp face in a 48dp touch area.
                            IconButton(onClick = { taps += "small" }, modifier = Modifier.testTag("$name small").playerGlass(CircleShape, inset = 4.dp)) {}
                            // As the transport buttons: sized, the glass as large as the button.
                            IconButton(onClick = { taps += "large" }, modifier = Modifier.testTag("$name large").size(56.dp).playerGlass(CircleShape)) {}
                        }
                    }
                }
            }
        }
        fun tap(tag: String, right: Dp, down: Dp): String {
            taps.clear()
            val centre = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.center
            val at = with(rule.density) { Offset(centre.x + right.toPx(), centre.y + down.toPx()) }
            rule.onRoot().performTouchInput { click(at) }
            rule.waitForIdle()
            return taps.joinToString()
        }
        // On the face of each button, the button gets it.
        listOf("plain", "glass").forEach { name ->
            assertEquals("$name small", "small", tap("$name small", 0.dp, 0.dp))
            assertEquals("$name large", "large", tap("$name large", 0.dp, 0.dp))
            assertEquals("$name large, near its edge", "large", tap("$name large", 26.dp, 0.dp))
        }
        // Between the small button's face and the edge of its touch area, and in the corners of both squares.
        assertEquals("beside the small face", tap("plain small", 22.dp, 0.dp), tap("glass small", 22.dp, 0.dp))
        assertEquals("the small button's corner", tap("plain small", 21.dp, 21.dp), tap("glass small", 21.dp, 21.dp))
        assertEquals("the large button's corner", tap("plain large", 25.dp, 25.dp), tap("glass large", 25.dp, 25.dp))
    }

    /** The queue list, opened from either player. */
    @Test fun theQueueWindowIsGlassOnlyInCinemaGlass() =
        aPlayerWindowIsGlassOnlyInCinemaGlass(listOf("Playback queue", "More videos load", "1. One.mp4", "2. Two.mp4", "Close")) {
            SkyWingQueueDialog(listOf("One.mp4", "Two.mp4"), current = 1, hasMore = true, onDismiss = {}, onSelect = {})
        }

    /** The GPU lab, opened from the player's Advanced settings. Nothing is started: only Start does that. */
    @Test fun theGpuLabWindowIsGlassOnlyInCinemaGlass() =
        aPlayerWindowIsGlassOnlyInCinemaGlass(listOf("GPU lab", "Runs the advanced smoothing engine", "Start", "Close")) {
            GpuLabDialog(onDismiss = {})
        }

    /**
     * A window opened from the player ([window]), each of [words] written once on it. Shown as the app shows it: the
     * look's own light or dark Material colours outside, and the player's dark colours (AppRoot) round the player and
     * so round its windows. In Cinema Glass, by night and by day, it is the dark veil with every word light on it; in
     * another theme, and with the glass effect off, its panel is the colour Material gives it.
     */
    private fun aPlayerWindowIsGlassOnlyInCinemaGlass(words: List<String>, window: @Composable () -> Unit) {
        fun lookOf(family: String, day: Boolean) = themeFamilies.first { it.key == family }.let { if (day) it.day else it.night }
        var look by mutableStateOf(lookOf("CINEMA_GLASS", day = false))
        var glassOn by mutableStateOf(true)
        var material = Color.Unspecified
        rule.setContent {
            CompositionLocalProvider(LocalLibraryTheme provides look, LocalGlassSettings provides GlassSettings(glassOn = glassOn)) {
                MaterialTheme(colorScheme = if (look.light) lightColorScheme() else darkColorScheme()) {
                    PlayerDarkColors {
                        material = AlertDialogDefaults.containerColor
                        Box(Modifier.fillMaxSize().background(picture))
                        window()
                    }
                }
            }
        }
        listOf(false, true).forEach { day ->
            val name = if (day) "Cinema Glass by day" else "Cinema Glass by night"
            rule.runOnIdle { look = lookOf("CINEMA_GLASS", day); glassOn = true }
            words.forEach { rule.onNodeWithText(it, substring = true).assertIsDisplayed() }
            // The window's picture may keep the veil see-through: seen over the bright picture, as on the screen.
            val veil = windowPanel().compositeOver(picture)
            assertTrue("$name: the panel is dark (${veil.luminance()})", veil.luminance() < 0.18f)
            assertTrue("$name: the panel is the veil, not Material's own colour", abs(veil.red - material.red) > 0.03f)
            words.forEach {
                val ratio = contrast(lightestAt(it), veil)
                assertTrue("$name: \"$it\" is light on the veil ($ratio)", ratio >= 4.5f)
            }
        }
        listOf(Triple("OCEAN", false, true), Triple("OCEAN", true, true), Triple("CINEMA_GLASS", true, false)).forEach { (family, day, glass) ->
            rule.runOnIdle { look = lookOf(family, day); glassOn = glass }
            assertColour(material, windowPanel())
        }
    }

    /** The colour of the open window's own panel: under the middle of its top edge, above everything written on it. */
    private fun windowPanel(): Color {
        rule.waitForIdle()
        val pixels = rule.onNode(isDialog()).captureToImage().toPixelMap()
        return pixels[pixels.width / 2, with(rule.density) { 8.dp.roundToPx() }]
    }

    /** The lightest colour drawn where [words] are written on the open window, seen over the picture: the words, if they are light. */
    private fun lightestAt(words: String): Color {
        rule.waitForIdle()
        val pixels = rule.onNodeWithText(words, substring = true).captureToImage().toPixelMap()
        var lightest = Color.Black
        var most = 0f
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val colour = pixels[x, y].compositeOver(picture)
            val light = colour.luminance()
            if (light > most) { most = light; lightest = colour }
        }
        return lightest
    }

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }
}
