package com.deepak.videolibrary

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import com.deepak.videolibrary.ui.CINEMA_DROPLET_SHADER
import com.deepak.videolibrary.ui.FloatingLibraryNavigation
import com.deepak.videolibrary.ui.GlassSettings
import com.deepak.videolibrary.ui.LocalGlassSettings
import com.deepak.videolibrary.ui.LocalLensGlass
import com.deepak.videolibrary.ui.LocalLibraryTheme
import com.deepak.videolibrary.ui.rememberLensGlass
import com.deepak.videolibrary.ui.themeFamilies
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 33)
class CinemaDropletTest {
    @get:Rule val rule = createComposeRule()

    @Test fun nativeCompilerAcceptsShaderAndBindings() {
        // Compile explicitly so the production fallback cannot hide a broken shader.
        val shader = RuntimeShader(CINEMA_DROPLET_SHADER)
        shader.setFloatUniform("boundsPx", 360f, 68f)
        shader.setFloatUniform("dp", 1f)
        shader.setFloatUniform("filmTint", 0.11f, 0.11f, 0.14f, 0.5f)
        shader.setFloatUniform("day", 0f)
        shader.setFloatUniform("chroma", 1.45f)
        shader.setFloatUniform("drop", 180f, 34.8f, 28f, 0f)
        RenderEffect.createRuntimeShaderEffect(shader, "content")
    }

    /** The drop is Cinema Droplet's alone: Cinema Glass, its twin, and Glass effect off keep the bar they had. */
    @Test fun onlyCinemaDropletGetsTheDropletBar() {
        val got = mutableMapOf<String, Boolean>()
        rule.setContent {
            val lens = checkNotNull(rememberLensGlass())
            listOf(Triple("CINEMA_DROPLET", true, "droplet"), Triple("CINEMA_GLASS", true, "glass"), Triple("CINEMA_DROPLET", false, "droplet, glass off")).forEach { (family, glassOn, name) ->
                CompositionLocalProvider(
                    LocalLibraryTheme provides themeFamilies.first { it.key == family }.night,
                    LocalGlassSettings provides GlassSettings(glassOn = glassOn, lensOn = true),
                    LocalLensGlass provides lens,
                ) {
                    val film = com.deepak.videolibrary.ui.rememberLiquidFilm(0, androidx.compose.runtime.remember { com.deepak.videolibrary.ui.LiquidDockState() })
                    got[name] = com.deepak.videolibrary.ui.cinemaDropletSurface(androidx.compose.foundation.shape.CircleShape, film, 5, 6.dp, 80.dp) != null
                }
            }
        }
        rule.runOnIdle { org.junit.Assert.assertEquals(mapOf("droplet" to true, "glass" to false, "droplet, glass off" to false), got) }
    }

    @Test fun dockResamplesTheLibraryWhenTheBackdropChanges() {
        val backdrop = mutableStateOf(Color.Red)
        val labels = listOf("Phone", "Folders", "Videos", "Files", "Settings")
        val theme = themeFamilies.first { it.key == "CINEMA_DROPLET" }.night
        rule.setContent {
            val lens = checkNotNull(rememberLensGlass())
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().then(lens.source(true)).background(backdrop.value))
                    // Hide the direct view so only the recorded layer can supply colour.
                    Box(Modifier.fillMaxSize().background(Color.Black))
                    CompositionLocalProvider(
                        LocalLibraryTheme provides theme,
                        LocalGlassSettings provides GlassSettings(lensOn = true),
                        LocalLensGlass provides lens,
                    ) {
                        FloatingLibraryNavigation(
                            2, labels, List(labels.size) { Icons.Filled.Settings },
                            Modifier.align(Alignment.Center).testTag("dock"), onSelect = {},
                        )
                    }
                }
            }
        }
        // Average the middle band to avoid assumptions about density, icon positions or font scale.
        fun redMinusBlue(): Float {
            val pixels = rule.onNodeWithTag("dock").captureToImage().toPixelMap()
            var sum = 0f
            var count = 0
            for (y in pixels.height / 4 until pixels.height * 3 / 4) {
                for (x in pixels.width / 4 until pixels.width * 3 / 4) {
                    val color = pixels[x, y]
                    sum += color.red - color.blue
                    count++
                }
            }
            return sum / count
        }
        assertTrue("red cover is visible through the dock", redMinusBlue() > 0.15f)
        rule.runOnIdle { backdrop.value = Color.Blue }
        rule.waitForIdle()
        assertTrue("blue cover replaced the previous frame", redMinusBlue() < -0.15f)
    }
}
