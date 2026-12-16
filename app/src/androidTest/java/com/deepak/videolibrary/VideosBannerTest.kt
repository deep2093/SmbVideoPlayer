package com.deepak.videolibrary

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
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
import com.deepak.videolibrary.ui.ScreenColors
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

    /** Owner, 2026-12-16: "it should shuffle between whole selected folders not just few videos". */
    @Test fun shuffleGoesThroughEveryVideoOfTheTickedFoldersAHandfulAtATime() = runBlocking {
        for (n in 1..12) add("Films/Set$n/Film$n.mp4", n.toLong())
        add("Other/Not.mp4", 99)
        val first = vm.bannerVideos(setOf("Films"), shuffle = true, seed = 4711)
        val second = vm.bannerVideos(setOf("Films"), shuffle = true, seed = 4711, skip = 5)
        val third = vm.bannerVideos(setOf("Films"), shuffle = true, seed = 4711, skip = 10)
        assertEquals(listOf(5, 5, 2), listOf(first.size, second.size, third.size))
        val all = (first + second + third).map { it.relativePath }
        assertEquals("every video once before any comes again", 12, all.toSet().size)
        assertTrue(all.all { it.startsWith("Films/") })
        // Past the end there is nothing: the banner then starts a new order.
        assertTrue(vm.bannerVideos(setOf("Films"), shuffle = true, seed = 4711, skip = 15).isEmpty())
        // Another opening, another order.
        val orders = (1L..8L).map { seed -> vm.bannerVideos(setOf("Films"), shuffle = true, seed = seed).map { it.relativePath } }
        assertTrue(orders.toSet().size > 1)
    }

    @Test fun theBannerNamesTheVideoAndPlaysIt() {
        val videos = runBlocking { listOf(add("Films/B/Some.Great_Film.mp4", 3), add("Films/A/Another One.mp4", 2)) }
        var played: VideoEntity? = null
        rule.setContent { InLook("OCEAN") { VideosBanner(vm, videos, showText = true, onPlay = { played = it }) } }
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

    /** Owner, 2026-12-16: "banners doesnt move automatically". Every few seconds the next video, then round to the first. */
    @Test fun theBannerTurnsToTheNextVideoByItselfAndStartsAgainAfterTheLast() {
        val videos = runBlocking { listOf(add("Films/B/Some.Great_Film.mp4", 3), add("Films/A/Another One.mp4", 2)) }
        rule.setContent { InLook("OCEAN") { VideosBanner(vm, videos, showText = true, turns = true, onPlay = {}) } }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("SOME GREAT FILM", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.autoAdvance = false
        // Not before its time.
        rule.mainClock.advanceTimeBy(com.deepak.videolibrary.ui.BANNER_TURN_MS - 1_000)
        rule.onNodeWithText("SOME GREAT FILM", ignoreCase = true).assertIsDisplayed()
        rule.mainClock.advanceTimeBy(1_000 + com.deepak.videolibrary.ui.BANNER_SLIDE_MS + 1_500L)
        rule.onNodeWithText("ANOTHER ONE", ignoreCase = true).assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("SOME GREAT FILM", ignoreCase = true).fetchSemanticsNodes().size)
        // After the last one, the first again.
        rule.mainClock.advanceTimeBy(com.deepak.videolibrary.ui.BANNER_TURN_MS + 2_500)
        rule.onNodeWithText("SOME GREAT FILM", ignoreCase = true).assertIsDisplayed()
    }

    @Test fun whereItMayNotTurnByItselfTheBannerStaysOnItsVideo() {
        val videos = runBlocking { listOf(add("Films/B/Some.Great_Film.mp4", 3), add("Films/A/Another One.mp4", 2)) }
        rule.setContent { InLook("OCEAN") { VideosBanner(vm, videos, showText = true, turns = false, onPlay = {}) } }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("SOME GREAT FILM", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(com.deepak.videolibrary.ui.BANNER_TURN_MS * 3)
        rule.onNodeWithText("SOME GREAT FILM", ignoreCase = true).assertIsDisplayed()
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

    /** Prism and Gallery colour the page after the pictures on screen: a film still behind the next turn has no say. */
    @Test fun atRestOnlyThePictureOnScreenLendsThePageItsColour() {
        val videos = runBlocking { listOf(add("Films/One.mp4", 3), add("Films/Two.mp4", 2), add("Films/Three.mp4", 1)) }
        val colours = listOf(0xFF1040C0.toInt(), 0xFFC01040.toInt(), 0xFF10C040.toInt())
        videos.zip(colours).forEach { (video, colour) -> paint(video, colour, colour, colour) }
        val before = ScreenColors.current().size
        rule.setContent { InLook("PRISM") { VideosBanner(vm, videos, showText = true, turns = false, onPlay = {}) } }
        rule.waitUntil(10_000) { ScreenColors.current().size > before }
        Thread.sleep(700) // time for another picture to be read, were there one
        rule.waitForIdle()
        assertEquals(before + 1, ScreenColors.current().size)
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
        rule.setContent { InLook("OCEAN") { VideosBanner(vm, videos, showText = false, onPlay = {}) } }
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodesWithText("SOME GREAT FILM", ignoreCase = true).fetchSemanticsNodes().size)
        // Still named for screen readers, and still playable.
        rule.onNodeWithContentDescription("Play Some Great Film").assertIsDisplayed()
    }

    /** One named look, whatever theme this device's app is set to: [key]'s night look, or its day look. */
    @androidx.compose.runtime.Composable
    private fun InLook(key: String, day: Boolean = false, content: @androidx.compose.runtime.Composable () -> Unit) {
        val family = com.deepak.videolibrary.ui.themeFamilies.first { it.key == key }
        VideoLibraryTheme {
            androidx.compose.runtime.CompositionLocalProvider(
                com.deepak.videolibrary.ui.LocalLibraryTheme provides (if (day) family.day else family.night),
                com.deepak.videolibrary.ui.LocalGlassSettings provides com.deepak.videolibrary.ui.GlassSettings(),
                content = content,
            )
        }
    }

    /**
     * "Buttons that split and merge like liquid" (Cinema Glass): the round button splits into Play from start,
     * Details and All options, and takes them back. In the other themes it opens the menu, as before.
     */
    @Test fun inCinemaGlassTheRoundButtonSplitsIntoItsActions() {
        val videos = runBlocking { listOf(add("Films/B/Some.Great_Film.mp4", 3)) }
        var played: VideoEntity? = null
        rule.setContent { InLook("CINEMA_GLASS") { VideosBanner(vm, videos, showText = true, onPlay = { played = it }) } }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Play").fetchSemanticsNodes().isNotEmpty() }
        // Closed: its actions are not there to be tapped or read out.
        assertEquals(0, rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Play from start")).fetchSemanticsNodes().size)
        rule.onNodeWithContentDescription("More options for Some Great Film").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Play from start").assertIsDisplayed()
        rule.onNodeWithContentDescription("Details").assertIsDisplayed()
        rule.onNodeWithContentDescription("All options").assertIsDisplayed()

        // Details shows the file, and the drops have gone back in.
        rule.onNodeWithContentDescription("Details").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Some.Great_Film.mp4", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Close").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Details")).fetchSemanticsNodes().isEmpty() }

        // Out again, and Play from start plays this video.
        rule.onNodeWithContentDescription("More options for Some Great Film").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Play from start").performClick()
        rule.waitUntil(10_000) { played != null }
        assertEquals(videos[0], played)
    }

    @Test fun inTheOtherThemesTheRoundButtonOpensTheMenu() {
        val videos = runBlocking { listOf(add("Films/B/Some.Great_Film.mp4", 3)) }
        rule.setContent { InLook("OCEAN") { VideosBanner(vm, videos, showText = true, onPlay = {}) } }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Play").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("More options for Some Great Film").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Play from start").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("All options")).fetchSemanticsNodes().size)
    }

    /** A video matched while the banner is showing gets its matched title without leaving the page. */
    @Test fun aMatchSavedWhileTheBannerShowsChangesItsTitle() {
        val videos = runBlocking { listOf(add("Films/B/Some.Great_Film.mp4", 3)) }
        rule.setContent { InLook("OCEAN") { VideosBanner(vm, videos, showText = true, onPlay = {}) } }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("SOME GREAT FILM").fetchSemanticsNodes().isNotEmpty() }
        services.sceneMetadataStore.save(
            videos[0], "CONFIRMED",
            """{"provider":"TPDB","method":"name","scene":{"id":"1","title":"The Real Title","date":"2021-05-04","studio":{"name":"Sample Studio"}}}""",
        )
        rule.waitUntil(10_000) { rule.onAllNodesWithText("THE REAL TITLE").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("2021", substring = true).assertIsDisplayed()
    }

    /** The page's two layouts: the list under the top bar inside the margins, or (banner) the whole page with the bar over it. */
    @Test fun withTheBannerTheListTakesTheWholePageAndTheBarLiesOverIt() {
        val bleed = androidx.compose.runtime.mutableStateOf(false)
        rule.setContent {
            com.deepak.videolibrary.ui.VideosPage(bleed.value, androidx.compose.ui.Modifier.fillMaxSize()) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.height(56.dp).testTag("bar"))
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().testTag("list"))
            }
        }
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val margin = with(rule.density) { com.deepak.videolibrary.ui.PAGE_MARGIN.toPx() }
        fun bounds(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        // Without: the list starts where the bar ends, and both keep the side margins.
        assertEquals(bounds("bar").bottom, bounds("list").top, 1f)
        assertEquals(margin, bounds("list").left, 1f)
        assertEquals(root.width - 2 * margin, bounds("list").width, 1f)
        assertEquals(margin, bounds("bar").left, 1f)
        // With: the list is the whole page; the bar keeps its place and its margins.
        rule.runOnIdle { bleed.value = true }
        rule.waitForIdle()
        assertEquals(0f, bounds("list").top, 0.5f)
        assertEquals(0f, bounds("list").left, 0.5f)
        assertEquals(root.width, bounds("list").width, 1f)
        assertEquals(root.height, bounds("list").height, 1f)
        assertEquals(margin, bounds("bar").left, 1f)
        assertEquals(0f, bounds("bar").top, 0.5f)
    }

    /**
     * The Videos page itself with the banner switched on: the banner runs from edge to edge and from the very top,
     * behind the top bar. With `-e bannerShot true` it also saves pictures by night and by day.
     */
    @Test fun onVideosTheBannerRunsEdgeToEdgeBehindTheTopBar() {
        val prefs = app.getSharedPreferences("videos_banner", android.content.Context.MODE_PRIVATE)
        val before = prefs.all.toMap()
        val library = vm.namespace.value
        runBlocking {
            add("Films/A Quiet Morning Before the Long Drive North.mp4", 3).also { paint(it, 0xFF1B2B4D.toInt(), 0xFF7A3B2E.toInt(), 0xCCFFC58A.toInt()) }
            add("Films/Deep/Night Harbour.mp4", 2).also { paint(it, 0xFF06202B.toInt(), 0xFF0F5E63.toInt(), 0xAA7FE3D8.toInt()) }
            for (n in 1..8) add("Other/Clip $n.mp4", 10L + n).also { paint(it, 0xFF2A2A33.toInt(), 0xFF56566A.toInt(), 0x66FFFFFF) }
        }
        prefs.edit().clear().putBoolean("on", true).putBoolean("text", true).putStringSet("folders:$library", setOf("Films")).commit()
        val day = androidx.compose.runtime.mutableStateOf(false)
        try {
            rule.setContent {
                InLook("CINEMA_GLASS", day = day.value) {
                    val look = com.deepak.videolibrary.ui.LocalLibraryTheme.current
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(look.background)) {
                        com.deepak.videolibrary.ui.VideosScreen(vm, androidx.compose.foundation.lazy.grid.rememberLazyGridState(), onPlay = { _, _ -> })
                    }
                }
            }
            rule.waitUntil(15_000) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag(com.deepak.videolibrary.ui.BANNER_TAG)).fetchSemanticsNodes().isNotEmpty() }
            rule.waitForIdle()
            val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
            val banner = rule.onNodeWithTag(com.deepak.videolibrary.ui.BANNER_TAG).fetchSemanticsNode().boundsInRoot
            assertEquals("from the very top", 0f, banner.top, 0.5f)
            assertEquals("from the left edge", 0f, banner.left, 0.5f)
            assertEquals("to the right edge", root.width, banner.width, 1f)
            // The page's buttons lie on the picture, and the first video is still below the banner.
            val search = rule.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot
            assertTrue("the top bar is over the banner", search.bottom < banner.bottom && search.top >= banner.top)
            rule.onNodeWithText("Play").assertIsDisplayed()
            if (InstrumentationRegistry.getArguments().getString("bannerShot") == "true") {
                fun shot(name: String) {
                    rule.mainClock.advanceTimeBy(600)
                    rule.waitForIdle()
                    val image = rule.onRoot().captureToImage().asAndroidBitmap()
                    File(app.getExternalFilesDir(null), name).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
                shot("videos-night.png")
                rule.onNodeWithContentDescription("More options for A Quiet Morning Before the Long Drive North").performClick()
                rule.waitForIdle()
                shot("videos-night-drops.png")
                rule.onNodeWithContentDescription("More options for A Quiet Morning Before the Long Drive North").performClick()
                rule.runOnIdle { day.value = true }
                rule.waitForIdle()
                shot("videos-day.png")
            }
        } finally {
            prefs.edit().clear().commit()
            prefs.edit().apply {
                before.forEach { (key, value) ->
                    @Suppress("UNCHECKED_CAST")
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is String -> putString(key, value)
                        is Set<*> -> putStringSet(key, value as Set<String>)
                    }
                }
            }.commit()
        }
    }
}
