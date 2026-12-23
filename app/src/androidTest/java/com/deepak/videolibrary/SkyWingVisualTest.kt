package com.deepak.videolibrary

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.lifecycle.*
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.thumbs.ThumbStore
import com.deepak.videolibrary.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/** Opt-in screenshots of real composables with isolated synthetic library data, not marketing mockups.
 * The player image is explicitly a chrome preview, not evidence of video decoding or HDR performance.
 */
class SkyWingVisualTest {
    @get:Rule val rule = appComposeRule()

    @Test fun captureThemesAcrossRealSurfaces() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("skywingVisual") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val services = ServiceLocator(app, "skywing-visual-${UUID.randomUUID()}", SettingsStore(app))
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
        })[LibraryViewModel::class.java]
        val prefs = app.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE)
        val prior = prefs.getString("theme", DEFAULT_FAMILY)
        val priorMode = prefs.getString("theme_mode", null)
        val priorReduction = prefs.getBoolean("reduce_transparency", false)
        val theme = mutableStateOf(DEFAULT_FAMILY)
        val player = mutableStateOf(false)
        val showing = mutableStateOf(true)
        val output = File(app.getExternalFilesDir(null), "skywing-visual").apply { mkdirs() }
        val device = args.getString("visualDevice", "phone")
        try {
            ThumbStore.thumbDir(services.artworkContext).mkdirs()
            repeat(12) { i ->
                val title = listOf("Mountain", "Ocean", "Night Sky")[i % 3]
                val id = services.db.dao().insertVideo(VideoEntity(
                    relativePath = "Demo/$title - ${i + 1}.mp4", name = "$title - ${i + 1}.mp4",
                    parentDir = "Demo", size = 100_000, modified = 1, groupKey = title,
                    thumbStatus = "DONE", lastSeenSession = 1, addedAt = 1,
                ))
                val bitmap = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.drawColor(listOf(0xFF244A66.toInt(), 0xFF356879.toInt(), 0xFF332E69.toInt())[i % 3])
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE; textSize = 26f }
                canvas.drawCircle(230f, 115f, 60f, paint.apply { alpha = 100 })
                paint.alpha = 255
                canvas.drawText(title, 22f, 380f, paint)
                ThumbStore.thumbFile(services.artworkContext, id).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                bitmap.recycle()
            }
            val set = vm.createVirtualSet("Demo library")!!
            vm.setVirtualSetMembers(set, com.deepak.videolibrary.data.FolderMembers(emptyList(), emptyList()), com.deepak.videolibrary.data.FolderMembers(listOf("Demo"), emptyList()))
            vm.openVirtualSetId = set
            // The release notes would sit on top of every screen.
            com.deepak.videolibrary.ui.WhatsNew.markSeen(app)
            rule.setContent {
                if (showing.value) key(theme.value, player.value) {
                    VideoLibraryTheme {
                        if (player.value) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF377C95), Color(0xFF09233B))))) {
                            LibraryPlayerControls(title = "SkyWing controls preview", position = 85_000, duration = 360_000,
                                isPlaying = true, canNext = true, queueLabel = "1 / 12", aspectLabel = "Fit",
                                onBack = {}, onTogglePlayback = {}, onSeek = {}, onOptions = {},
                                onRotate = {}, onQueue = {})
                        } else AppRoot(vm)
                    }
                }
            }
            fun back() {
                InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                rule.waitForIdle()
            }
            fun capture(name: String) {
                rule.waitForIdle()
                Thread.sleep(700) // let the screen finish drawing (and the status bar change colour)
                // The whole screen as the phone shows it (open menus and windows too); the node copy fails on
                // software-drawn emulators.
                InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { bitmap ->
                    File(output, "$device-${theme.value}-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
            // Every theme once, by day and by night in turn: both looks of all of them take longer than GitHub's check may.
            themeFamilies.mapIndexed { i, family -> if (i % 2 == 0) family.day else family.night }.forEach { palette ->
                rule.runOnIdle {
                    val family = themeFamilies.first { palette == it.day || palette == it.night }
                    prefs.edit().putString("theme", family.key).putString("theme_mode", if (palette.light) "DAY" else "NIGHT")
                        .putBoolean("reduce_transparency", false).commit()
                    theme.value = palette.id
                    player.value = false
                }
                rule.waitForIdle()
                // Settings begins at the top of its list again, not where the theme before left it.
                rule.runOnIdle { vm.ui.settingsScroll = 0 }
                listOf("Folders", "Videos", "Files", "Settings").forEach { label ->
                    rule.onAllNodesWithText(label).onLast().performClick()
                    capture(label.lowercase())
                    if (label == "Videos") {
                        // The long-press menu, its More… page, and the top bar's ⋮ menu (design phase checks).
                        rule.onAllNodesWithText("Mountain - 1.mp4").onFirst().performTouchInput { longClick() }
                        capture("videos-menu")
                        rule.onNodeWithText("More…").performClick()
                        capture("videos-menu-more")
                        back()
                        rule.onNodeWithContentDescription("More options").performClick()
                        capture("videos-overflow")
                        back()
                        // Scrolled down: the bottom bar shrinks to the page you're on; a tap on it brings it back.
                        rule.onRoot().performTouchInput { swipeUp(startY = height * 0.7f, endY = height * 0.3f) }
                        capture("videos-shrunk")
                        rule.onAllNodesWithText("Videos").onLast().performClick()
                        rule.waitForIdle()
                    }
                }
                capture("settings-list")
                // On a phone a page takes the list's place; on a tablet it opens beside it, with nothing to go back to.
                fun backToTheList() {
                    if (device == "phone") rule.onNodeWithContentDescription("Back to Settings").performClick()
                    // Its last row in sight: the rows further up are clear of the bar that floats over the list's foot.
                    rule.onNodeWithText("What's new").performScrollTo()
                }
                rule.onNodeWithText("Network drive").performClick()
                rule.onNodeWithText("Other addresses (optional)").assertExists()
                capture("settings-connection")
                backToTheList()
                rule.onNodeWithText("Layout").performClick()
                rule.onNodeWithText("Show folders as a list").assertExists()
                capture("settings-appearance")
                backToTheList()
                // The Theme page: the day-and-night tiles, Day/Night, Glass effect and Clear/Tinted.
                rule.onNodeWithText("Theme").performClick()
                rule.onNodeWithText("Haptic feedback").assertExists()
                capture("settings-theme")
                backToTheList()
                rule.runOnIdle { player.value = true }
                capture("player-chrome-preview")
            }
        } finally {
            rule.runOnIdle { showing.value = false }
            rule.waitForIdle()
            prefs.edit().putString("theme", prior).putString("theme_mode", priorMode).putBoolean("reduce_transparency", priorReduction).commit()
            owner.viewModelStore.clear()
            services.db.close()
        }
    }
}
