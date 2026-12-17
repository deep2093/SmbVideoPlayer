package com.deepak.videolibrary

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.ui.DEFAULT_FAMILY
import com.deepak.videolibrary.ui.SkyChoice
import com.deepak.videolibrary.ui.SkySwitch
import com.deepak.videolibrary.ui.ThemeMode
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.deepak.videolibrary.ui.glassLook
import com.deepak.videolibrary.ui.themeFamilies
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The choice and the switch as they are drawn, in all 12 looks with the glass effect on and off (owner, 2026-12-15:
 * "these option get confusing as both looks same when one of them selected"). Reads the pixels on the screen, so a
 * control that stops using its checked colours fails here even if the colours themselves are still right.
 */
class ControlsScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun theChosenPartAndTheSwitchShowInEveryLookAsDrawn() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        val savedTheme = prefs.getString("theme", DEFAULT_FAMILY)
        val savedMode = prefs.getString("theme_mode", null)
        val savedGlassOff = prefs.getBoolean("reduce_transparency", false)
        var generation by mutableIntStateOf(0)
        var under by mutableStateOf(Color.Black)
        try {
            rule.setContent {
                key(generation) {
                    VideoLibraryTheme {
                        Column(Modifier.fillMaxWidth().background(under).padding(16.dp)) {
                            SkyChoice(listOf("Nightly", "All now"), 1, Modifier.testTag("choice")) {}
                            SkySwitch(true, {}, Modifier.testTag("on"))
                            SkySwitch(false, {}, Modifier.testTag("off"))
                        }
                    }
                }
            }
            for (family in themeFamilies) for (mode in listOf(ThemeMode.DAY, ThemeMode.NIGHT)) for (glassOff in listOf(false, true)) {
                val look = glassLook(if (mode == ThemeMode.DAY) family.day else family.night, glassOn = !glassOff, tinted = false)
                val name = "${look.id}${if (glassOff) " glass off" else ""}"
                prefs.edit().putString("theme", family.key).putString("theme_mode", mode.name).putBoolean("reduce_transparency", glassOff).commit()
                // A card as drawn over the page.
                rule.runOnIdle {
                    under = (look.panelFill ?: look.card).compositeOver(look.wallpaper.firstOrNull() ?: look.background)
                    generation++ // Recreate the theme composition, forcing a fresh preference read.
                }
                rule.waitForIdle()

                // "All now" (right) is chosen. Sample each half near its left edge, clear of the words.
                val choice = rule.onNodeWithTag("choice").captureToImage().toPixelMap()
                val notChosen = choice.at(0.05f)
                val chosen = choice.at(0.55f)
                assertTrue("$name chosen against not chosen: ${contrast(chosen, notChosen)}", contrast(chosen, notChosen) >= 3f)

                // On: knob at the right, track showing on the left. Off: the other way round.
                val on = rule.onNodeWithTag("on").captureToImage().toPixelMap()
                val off = rule.onNodeWithTag("off").captureToImage().toPixelMap()
                val onTrack = on.at(0.22f)
                val offTrack = off.at(0.78f)
                assertTrue("$name on is green: $onTrack", onTrack.green > onTrack.red + 0.25f && onTrack.green > onTrack.blue + 0.25f)
                assertTrue("$name off is grey: $offTrack", colourfulness(offTrack) <= 0.12f)
                assertTrue("$name knob when on", contrast(on.at(0.69f), onTrack) >= 3f)
                assertTrue("$name knob when off", contrast(off.at(0.31f), offTrack) >= 3f)
            }
        } finally {
            prefs.edit().putString("theme", savedTheme).putString("theme_mode", savedMode).putBoolean("reduce_transparency", savedGlassOff).commit()
        }
    }

    /** The pixel at [x] of the width, half-way down. */
    private fun PixelMap.at(x: Float): Color = this[(width * x).toInt(), height / 2]

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun colourfulness(color: Color): Float = maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue)
}
