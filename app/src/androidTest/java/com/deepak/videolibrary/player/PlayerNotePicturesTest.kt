package com.deepak.videolibrary.player

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.appComposeRule
import com.deepak.videolibrary.ui.LibraryPlayerControls
import com.deepak.videolibrary.ui.PlayerNoteLayer
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Pictures of the player's note for a person to look at: the note over a made-up picture with the player's buttons,
 * on a phone upright and sideways, on a tablet, and on a small screen sideways. Only when asked for (`-e pictures 1`): it draws at sizes that are
 * not the emulator's own, which GitHub's emulator does not bear. The pictures land in the app's own files folder.
 */
class PlayerNotePicturesTest {
    @get:Rule val rule = appComposeRule()

    @Test fun theNoteOnAPhoneUprightAndSidewaysAndOnATablet() {
        assumeTrue("pictures were not asked for", InstrumentationRegistry.getArguments().getString("pictures") == "1")
        val scenes = listOf(
            Triple("phone-upright", DpSize(412.dp, 915.dp), NoSixty.HDR.note),
            Triple("phone-sideways", DpSize(915.dp, 412.dp), NoSixty.DOLBY_VISION.note),
            Triple("tablet", DpSize(1280.dp, 800.dp), NoSixty.HDR.note),
            // A small screen sideways: a short note has its place, a long one finds none and lies over the middle buttons.
            Triple("small-sideways-short", DpSize(640.dp, 320.dp), "Smoothing is back at 1080p"),
            Triple("small-sideways-long", DpSize(640.dp, 320.dp), "GPU smoothing could not keep up even at 720p; switched to the CPU engine"),
        )
        var scene by mutableStateOf(scenes.first())
        rule.setContent {
            val size = scene.second
            val device = Configuration(LocalConfiguration.current).apply {
                screenWidthDp = size.width.value.toInt()
                screenHeightDp = size.height.value.toInt()
                smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
                orientation = if (screenWidthDp > screenHeightDp) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            }
            VideoLibraryTheme {
                DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
                    CompositionLocalProvider(LocalConfiguration provides device) {
                        // The emulator's own bars and camera hole belong to its upright screen, not to the made-up
                        // one: the scene is drawn as on a screen without them, as the player has it with its bars hidden.
                        Box(Modifier.fillMaxSize().testTag("scene").consumeWindowInsets(WindowInsets.safeDrawing)) {
                            // A made-up picture in place of a film: an evening sky over hills.
                            Canvas(Modifier.fillMaxSize()) {
                                drawRect(Color.Black)
                                val h = this.size.width * 9f / 16f
                                val top = (this.size.height - h).coerceAtLeast(0f) / 2f
                                val picture = androidx.compose.ui.geometry.Size(this.size.width, minOf(h, this.size.height))
                                drawRect(Brush.verticalGradient(listOf(Color(0xFF1B2A4A), Color(0xFFB5563C), Color(0xFFF2B36B)), top, top + picture.height), Offset(0f, top), picture)
                                drawCircle(Color(0xFFFFE2A8), picture.height * 0.09f, Offset(picture.width * 0.68f, top + picture.height * 0.62f))
                                drawRect(Color(0xFF15202B), Offset(0f, top + picture.height * 0.78f), androidx.compose.ui.geometry.Size(picture.width, picture.height * 0.22f))
                            }
                            LibraryPlayerControls(
                                title = "Sample film", position = 62_000, duration = 5_400_000, isPlaying = true,
                                canPrevious = true, canNext = true, onBack = {}, onTogglePlayback = {}, onSeek = {}, onOptions = {},
                                smoothOn = false, onSmooth = {},
                            )
                            PlayerNoteLayer(scene.third)
                        }
                    }
                }
            }
        }
        val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "note-pictures").apply { mkdirs() }
        for (s in scenes) {
            rule.runOnIdle { scene = s }
            rule.waitForIdle()
            val bitmap = rule.onNodeWithTag("scene").captureToImage().asAndroidBitmap()
            File(folder, "${s.first}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
