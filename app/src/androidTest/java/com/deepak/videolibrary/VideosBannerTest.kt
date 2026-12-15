package com.deepak.videolibrary

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.deepak.videolibrary.ui.VideosBanner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/**
 * The Videos banner (owner, 2026-12-15): "if i select one folder for banners and that subfolder have multiple sub
 * folders with videos. it should able to work with all subfolders". A ticked folder brings every video beneath it.
 */
class VideosBannerTest {
    @get:Rule val rule = createComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val services = ServiceLocator(app, "videos-banner-${UUID.randomUUID()}", SettingsStore(app))
    private val vm = ViewModelProvider(object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
    })[LibraryViewModel::class.java]

    private suspend fun add(path: String, addedAt: Long): VideoEntity {
        val row = VideoEntity(
            relativePath = path, name = path.substringAfterLast('/'), parentDir = path.substringBeforeLast('/', ""), size = 100_000, modified = 1,
            groupKey = "Sample", thumbStatus = "DONE", lastSeenSession = 1, addedAt = addedAt,
        )
        return row.copy(id = services.db.dao().insertVideo(row))
    }

    @Test fun aTickedFolderBringsEveryVideoBeneathItNewestFirst() = runBlocking {
        add("Films/A/One.mp4", 1)
        add("Films/A/Deep/Deeper/Two.mp4", 2)
        add("Films/B/Three.mp4", 3)
        add("Films/Top.mp4", 4)
        add("Other/Four.mp4", 5)
        // A folder whose name only starts the same is not inside it.
        add("Filmsy/Five.mp4", 6)

        val shown = vm.bannerVideos(setOf("Films"), shuffle = false, seed = 1)
        assertEquals(listOf("Films/Top.mp4", "Films/B/Three.mp4", "Films/A/Deep/Deeper/Two.mp4", "Films/A/One.mp4"), shown.map { it.relativePath })

        // Two ticked folders together; nothing ticked shows nothing.
        assertEquals(
            listOf("Other/Four.mp4", "Films/B/Three.mp4"),
            vm.bannerVideos(setOf("Films/B", "Other"), shuffle = false, seed = 1).map { it.relativePath },
        )
        assertEquals(emptyList<VideoEntity>(), vm.bannerVideos(emptySet(), shuffle = false, seed = 1))
    }

    @Test fun itShowsAtMostFiveAndShuffleKeepsItsOrderForTheDay() = runBlocking {
        for (n in 1..9) add("Films/Set$n/Film$n.mp4", n.toLong())
        val newest = vm.bannerVideos(setOf("Films"), shuffle = false, seed = 1)
        assertEquals(listOf(9, 8, 7, 6, 5).map { "Films/Set$it/Film$it.mp4" }, newest.map { it.relativePath })

        val mixed = vm.bannerVideos(setOf("Films"), shuffle = true, seed = 20_833)
        assertEquals(5, mixed.size)
        assertEquals(5, mixed.map { it.relativePath }.toSet().size)
        assertEquals(mixed, vm.bannerVideos(setOf("Films"), shuffle = true, seed = 20_833))
        // Over a few days the pick moves on from "the five newest".
        val days = (20_833L..20_840L).map { day -> vm.bannerVideos(setOf("Films"), shuffle = true, seed = day).map { it.relativePath }.toSet() }
        assertTrue("shuffle shows different videos on different days", days.toSet().size > 1)
    }

    @Test fun theBannerNamesTheVideoAndPlaysIt() {
        val videos = runBlocking { listOf(add("Films/B/Some.Great_Film.mp4", 3), add("Films/A/Another One.mp4", 2)) }
        var played: VideoEntity? = null
        rule.setContent {
            VideoLibraryTheme { VideosBanner(vm, videos, showText = true, onPlay = { played = it }) }
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("SOME GREAT FILM", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Play").assertIsDisplayed()
        // One dot for each video, named for screen readers.
        rule.onNodeWithContentDescription("Show Another One").assertIsDisplayed()
        rule.onNodeWithText("Play").performClick()
        rule.waitForIdle()
        assertEquals(videos[0], played)

        // The second dot brings the second video; Play then plays that one.
        rule.onNodeWithContentDescription("Show Another One").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("ANOTHER ONE", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Play").performClick()
        rule.waitForIdle()
        assertEquals(videos[1], played)
    }

    /** A painted picture as a video's thumbnail, so a banner in a test looks like one with real covers. */
    private fun paint(video: VideoEntity, top: Int, bottom: Int, glow: Int) {
        val picture = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(picture)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.shader = android.graphics.LinearGradient(0f, 0f, 1280f, 720f, top, bottom, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1280f, 720f, paint)
        paint.shader = android.graphics.RadialGradient(880f, 250f, 520f, glow, 0x00000000, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1280f, 720f, paint)
        com.deepak.videolibrary.thumbs.ThumbStore.thumbFile(services.artworkContext, video.id).apply { parentFile?.mkdirs() }.outputStream().use {
            picture.compress(Bitmap.CompressFormat.JPEG, 92, it)
        }
        picture.recycle()
    }

    /**
     * Pictures of the banner for the owner's check, only when asked for (`-e bannerShot true`; adb pull from the app's
     * files): Cinema Glass by night on a phone and on a tablet-sized screen, with painted sample covers.
     */
    @Test fun picturesOfTheBannerWhenAskedFor() {
        if (InstrumentationRegistry.getArguments().getString("bannerShot") != "true") return
        val videos = runBlocking {
            listOf(
                add("Films/A Quiet Morning Before the Long Drive North.mp4", 3).also { paint(it, 0xFF1B2B4D.toInt(), 0xFF7A3B2E.toInt(), 0xCCFFC58A.toInt()) },
                add("Films/Night Harbour.mp4", 2).also { paint(it, 0xFF06202B.toInt(), 0xFF0F5E63.toInt(), 0xAA7FE3D8.toInt()) },
                add("Films/Salt.Flats.mp4", 1).also { paint(it, 0xFF3A2A4F.toInt(), 0xFFB5627A.toInt(), 0xBBFFE1B0.toInt()) },
            )
        }
        val wide = androidx.compose.runtime.mutableStateOf(false)
        val look = com.deepak.videolibrary.ui.themeFamilies.first { it.key == "CINEMA_GLASS" }.night
        rule.setContent {
            VideoLibraryTheme {
                androidx.compose.runtime.CompositionLocalProvider(com.deepak.videolibrary.ui.LocalLibraryTheme provides look) {
                    val page: @androidx.compose.runtime.Composable () -> Unit = {
                        androidx.compose.foundation.layout.Box(
                            androidx.compose.ui.Modifier.fillMaxSize().background(look.background).padding(12.dp),
                        ) { VideosBanner(vm, videos, showText = true, onPlay = {}) }
                    }
                    if (wide.value) DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(1100.dp, 640.dp))) { page() } else page()
                }
            }
        }
        fun shot(name: String) {
            rule.waitUntil(10_000) { rule.onAllNodesWithText("Play").fetchSemanticsNodes().isNotEmpty() }
            rule.mainClock.advanceTimeBy(600)
            rule.waitForIdle()
            val image = rule.onRoot().captureToImage().asAndroidBitmap()
            File(app.getExternalFilesDir(null), name).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        shot("banner-phone.png")
        rule.runOnIdle { wide.value = true }
        shot("banner-wide.png")
    }

    @Test fun withTitleAndDetailsOffThePictureStandsAlone() {
        val videos = runBlocking { listOf(add("Films/B/Some.Great_Film.mp4", 3)) }
        rule.setContent {
            VideoLibraryTheme { VideosBanner(vm, videos, showText = false, onPlay = {}) }
        }
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodesWithText("SOME GREAT FILM", ignoreCase = true).fetchSemanticsNodes().size)
        // Still named for screen readers, and still playable.
        rule.onNodeWithContentDescription("Play Some Great Film").assertIsDisplayed()
    }
}
