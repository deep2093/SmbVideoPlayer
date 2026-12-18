package com.deepak.videolibrary

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import com.deepak.videolibrary.ui.BannerFramingPrefs
import com.deepak.videolibrary.ui.BannerPlacement
import com.deepak.videolibrary.ui.bannerPictureId
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.BANNER_TAG
import com.deepak.videolibrary.ui.BannerPrefs
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.ScreenColors
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.deepak.videolibrary.ui.VideosBanner
import com.deepak.videolibrary.ui.VideosScreen
import com.deepak.videolibrary.ui.bannerHeight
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
    @get:Rule val rule = appComposeRule()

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

    /** Details, Rename and Delete are about the video that is showing: the banner stays on it until they are closed. */
    @Test fun theBannerStaysWhileAWindowOfItsMenuIsOpen() {
        val videos = runBlocking { listOf(add("Films/B/Some.Great_Film.mp4", 3), add("Films/A/Another One.mp4", 2)) }
        val look = androidx.compose.runtime.mutableStateOf("OCEAN")
        rule.setContent { InLook(look.value) { VideosBanner(vm, videos, showText = true, turns = true, onPlay = {}) } }
        fun onTheFirst() = rule.onAllNodesWithText("SOME GREAT FILM", ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
        rule.waitUntil(10_000) { onTheFirst() }
        // A window is looked for, not asked whether it is "displayed": GitHub's Android 10 and 15 emulators say it is not, as
        // with the editor in theBannerWaitsWhileItsMenuOrTheEditorIsOpenAndThenTurnsAgain. Gone with a turn, it is not there at all.
        // Details is known by the file's name: where it lies is written another way once a drive is set up (GitHub's tests do that).
        fun staysFor(window: String, close: String) {
            rule.waitUntil(5_000) { rule.onAllNodesWithText(window, substring = true).fetchSemanticsNodes().isNotEmpty() }
            rule.mainClock.autoAdvance = false
            rule.mainClock.advanceTimeBy(com.deepak.videolibrary.ui.BANNER_TURN_MS * 2)
            rule.mainClock.autoAdvance = true
            rule.onNodeWithText(window, substring = true).assertExists()
            rule.onNodeWithText(close).performClick()
            assertTrue("still on the video the window was about", onTheFirst())
        }
        // The usual menu, as every theme has it.
        for ((choice, window, close) in listOf(Triple("Rename", "on your network drive", "Cancel"), Triple("Details", "Some.Great_Film.mp4", "Close"), Triple("Delete…", "cannot be undone", "Cancel"))) {
            rule.onNodeWithContentDescription("More options for Some Great Film").performClick()
            if (rule.onAllNodesWithText(choice).fetchSemanticsNodes().isEmpty()) rule.onNodeWithText("More…").performClick()
            rule.onNodeWithText(choice).performClick()
            staysFor(window, close)
        }
        // Cinema Glass: the drop for Details opens a window of the banner's own.
        rule.runOnIdle { look.value = "CINEMA_GLASS" }
        rule.onNodeWithContentDescription("More options for Some Great Film").performClick()
        rule.onNodeWithContentDescription("Details").performClick()
        staysFor("Some.Great_Film.mp4", "Close")
        // With nothing open it goes on.
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(com.deepak.videolibrary.ui.BANNER_TURN_MS + com.deepak.videolibrary.ui.BANNER_SLIDE_MS + 1_500L)
        assertEquals(false, onTheFirst())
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
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Some Great Film").fetchSemanticsNodes().isNotEmpty() }
        services.sceneMetadataStore.save(
            videos[0], "CONFIRMED",
            """{"provider":"TPDB","method":"name","scene":{"id":"1","title":"The Real Title","date":"2021-05-04","studio":{"name":"Sample Studio"}}}""",
        )
        rule.waitUntil(10_000) { rule.onAllNodesWithText("The Real Title").fetchSemanticsNodes().isNotEmpty() }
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
        val day = androidx.compose.runtime.mutableStateOf(false)
        withTheBannerOn {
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
        }
    }

    /** Runs [body] with the banner on, two films in its folder and eight more beside it, all painted samples. */
    private fun withTheBannerOn(body: () -> Unit) = withBannerChoices { prefs ->
        runBlocking {
            add("Films/A Quiet Morning Before the Long Drive North.mp4", 3).also { paint(it, 0xFF1B2B4D.toInt(), 0xFF7A3B2E.toInt(), 0xCCFFC58A.toInt()) }
            add("Films/Deep/Night Harbour.mp4", 2).also { paint(it, 0xFF06202B.toInt(), 0xFF0F5E63.toInt(), 0xAA7FE3D8.toInt()) }
            for (n in 1..8) add("Other/Clip $n.mp4", 10L + n).also { paint(it, 0xFF2A2A33.toInt(), 0xFF56566A.toInt(), 0x66FFFFFF) }
        }
        prefs.edit().putBoolean("on", true).putBoolean("text", true).putStringSet("folders:${vm.namespace.value}", setOf("Films")).commit()
        body()
    }

    private fun waitForTheBanner() {
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag(BANNER_TAG)).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    /** Scrolls [pixels] down the banner, once the ten films below it are listed: until then there is nothing to scroll. */
    private fun scrollDownTheBanner(list: LazyGridState, pixels: Int) {
        rule.waitUntil("the films are listed", 15_000) { list.layoutInfo.totalItemsCount > 10 }
        rule.runOnIdle { runBlocking { list.scrollToItem(0, pixels) } }
        rule.runOnIdle { assertEquals(0 to pixels, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset) }
    }

    /**
     * Settings > Videos banner > Bigger banner (owner, 2026-12-17: "Apply changes immediately without restarting"): the
     * banner on Videos takes its new height at once, also with the list scrolled a little.
     */
    @Test fun theBannerTakesItsNewHeightAtOnce() = withTheBannerOn {
        val list = LazyGridState()
        var screen = 0.dp
        rule.setContent {
            InLook("CINEMA_GLASS") {
                screen = LocalConfiguration.current.screenHeightDp.dp
                VideosScreen(vm, list, onPlay = { _, _ -> })
            }
        }
        waitForTheBanner()
        val width = with(rule.density) { rule.onRoot().fetchSemanticsNode().size.width.toDp() }
        fun tall() = with(rule.density) { rule.onNodeWithTag(BANNER_TAG).fetchSemanticsNode().size.height.toDp() }
        // What it runs up behind on this screen, from the height it begins with.
        val above = tall() - bannerHeight(width, screen, bleed = true, rise = 0.dp)
        fun choose(large: Boolean) {
            BannerPrefs(app).setLarge(large)
            val wanted = bannerHeight(width, screen, bleed = true, rise = above, large = large)
            rule.waitUntil("bigger: $large is $wanted tall", 5_000) { kotlin.math.abs((tall() - wanted).value) < 1f }
        }
        choose(large = true)
        scrollDownTheBanner(list, 200)
        choose(large = false)
        choose(large = true)
    }

    /**
     * Trying the switch out: from Videos, scrolled a little, to Settings and back. Videos is built anew then and its
     * banner arrives after its list, which used to leave you below the banner, with its new height out of sight.
     */
    @Test fun comingBackFromSettingsTheBannerIsWhereYouLeftIt() = withTheBannerOn {
        val list = LazyGridState()
        val onVideos = androidx.compose.runtime.mutableStateOf(true)
        rule.setContent { InLook("CINEMA_GLASS") { if (onVideos.value) VideosScreen(vm, list, onPlay = { _, _ -> }) } }
        waitForTheBanner()
        scrollDownTheBanner(list, 300)
        val rows = rule.runOnIdle { list.layoutInfo.totalItemsCount }
        rule.runOnIdle { onVideos.value = false }
        rule.waitForIdle()
        BannerPrefs(app).setLarge(true)
        rule.runOnIdle { onVideos.value = true }
        rule.waitUntil("the banner is back", 15_000) { list.layoutInfo.totalItemsCount == rows }
        rule.waitForIdle()
        rule.runOnIdle { assertEquals(0 to 300, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset) }
        rule.onNodeWithTag(BANNER_TAG).assertIsDisplayed()
    }

    /** Turning the device works the height out again: on the owner's tablet Bigger is 31% of the screen upright and 76% on its side. */
    @Test fun theBannerFollowsTheScreenWhenItTurns() = withTheBannerOn {
        BannerPrefs(app).setLarge(true)
        val upright = DpSize(1056.dp, 1691.dp)
        val onItsSide = DpSize(1691.dp, 1056.dp)
        val held = androidx.compose.runtime.mutableStateOf(upright)
        rule.setContent { OnScreen(held.value) { InLook("CINEMA_GLASS") { VideosScreen(vm, rememberLazyGridState(), onPlay = { _, _ -> }) } } }
        for ((screen, share) in listOf(upright to 0.313f, onItsSide to 0.755f, upright to 0.313f)) {
            rule.runOnIdle { held.value = screen }
            waitForTheBanner()
            val whole = rule.onNodeWithTag("screen").fetchSemanticsNode().boundsInRoot
            val banner = rule.onNodeWithTag(BANNER_TAG).fetchSemanticsNode().boundsInRoot
            assertEquals("$screen: from the very top", whole.top, banner.top, 1f)
            assertEquals("$screen: edge to edge", whole.width, banner.width, 1f)
            assertEquals("$screen: its share of the height", share, banner.height / whole.height, 0.003f)
        }
    }

    /**
     * [content] on a screen of [size], made small enough to fit this one; the tag "screen" is all of it. Only laid out, not
     * drawn: drawing a page this small brought GitHub's Android 15 emulator down, which has no graphics card.
     */
    @androidx.compose.runtime.Composable
    private fun OnScreen(size: DpSize, content: @androidx.compose.runtime.Composable () -> Unit) {
        val device = Configuration(LocalConfiguration.current).apply {
            screenWidthDp = size.width.value.toInt()
            screenHeightDp = size.height.value.toInt()
            smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
            orientation = if (screenWidthDp > screenHeightDp) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        }
        DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalConfiguration provides device) {
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier.fillMaxSize().testTag("screen").drawWithContent { },
                ) { content() }
            }
        }
    }

    @Test fun anEditFromAllOptionsIsLocalToTheBannerAndCanBeCancelledOrReset() {
        val video = runBlocking { add("Films/Some.Great_Film.mp4", 3) }
        paint(video, 0xFF06202B.toInt(), 0xFF0F5E63.toInt(), 0xAA7FE3D8.toInt())
        val picture = checkNotNull(vm.videoArtwork(video))
        val id = bannerPictureId(vm.currentLibraryId, vm.namespace.value, video.relativePath, picture)
        fun saved() = BannerFramingPrefs(app).placement(id)
        rule.setContent {
            OnScreen(DpSize(1100.dp, 640.dp)) {
                InLook("CINEMA_GLASS") { VideosBanner(vm, listOf(video), showText = true, bleed = true, large = true, onPlay = {}) }
            }
        }
        fun edit() {
            rule.onNodeWithContentDescription("More options for Some Great Film").performClick()
            rule.onNodeWithContentDescription("All options").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText("Adjust banner").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Adjust banner").performClick()
            rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("banner position")).fetchSemanticsNodes().isNotEmpty() }
        }
        fun lower() {
            rule.onNodeWithTag("banner position").performSemanticsAction(SemanticsActions.SetProgress) { it(60f) }
        }
        edit()
        lower()
        rule.onNodeWithText("Cancel").performClick()
        rule.runOnIdle { assertEquals(BannerPlacement(), saved()) }
        edit()
        lower()
        rule.onNodeWithText("Save").performClick()
        rule.runOnIdle { assertEquals(BannerPlacement(y = 60), saved()) }
        assertEquals(picture, vm.videoArtwork(video))
        edit()
        rule.onNodeWithText("+60%").assertExists()
        rule.onNodeWithText("Reset to automatic").performScrollTo().performClick()
        rule.onNodeWithText("Save").performClick()
        rule.runOnIdle { assertEquals(BannerPlacement(), saved()) }
    }

    /** Placing a picture takes longer than a turn: the banner waits for its menu and for the editor, then goes on. */
    @Test fun theBannerWaitsWhileItsMenuOrTheEditorIsOpenAndThenTurnsAgain() {
        val videos = runBlocking { listOf(add("Films/B/Some.Great_Film.mp4", 3), add("Films/A/Another One.mp4", 2)) }
        videos.forEach { paint(it, 0xFF06202B.toInt(), 0xFF0F5E63.toInt(), 0xAA7FE3D8.toInt()) }
        rule.setContent { InLook("OCEAN") { VideosBanner(vm, videos, showText = true, bleed = true, turns = true, onPlay = {}) } }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Some Great Film").fetchSemanticsNodes().isNotEmpty() }
        fun threeTurnsLaterItIsStillThere(open: String) {
            rule.mainClock.advanceTimeBy(com.deepak.videolibrary.ui.BANNER_TURN_MS * 3)
            rule.waitForIdle()
            assertEquals("$open: the same video", 1, rule.onAllNodesWithContentDescription("Play Some Great Film").fetchSemanticsNodes().size)
        }

        rule.onNodeWithContentDescription("More options for Some Great Film").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Adjust banner").fetchSemanticsNodes().isNotEmpty() }
        threeTurnsLaterItIsStillThere("menu")
        rule.onNodeWithText("Adjust banner").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("banner position")).fetchSemanticsNodes().isNotEmpty() }
        threeTurnsLaterItIsStillThere("editor")
        rule.onNodeWithTag("banner position").assertExists()

        rule.onNodeWithText("Cancel").performClick()
        rule.mainClock.advanceTimeBy(com.deepak.videolibrary.ui.BANNER_TURN_MS + com.deepak.videolibrary.ui.BANNER_SLIDE_MS + 1_500L)
        rule.waitForIdle()
        assertEquals("closed: on to the next", 1, rule.onAllNodesWithContentDescription("Play Another One").fetchSemanticsNodes().size)
    }

    @Test fun alternateAndMainPicturesRememberIndependentPositions() {
        val key = UUID.randomUUID().toString()
        val other = UUID.randomUUID().toString()
        val store = BannerFramingPrefs(app)
        store.save(key, key, BannerPlacement(y = 25))
        store.save(key, other, BannerPlacement(x = -60))
        val reloaded = BannerFramingPrefs(app)
        assertEquals(other, reloaded.alternativeFor(key))
        assertEquals(BannerPlacement(x = -60), reloaded.placement(other))
        assertEquals(BannerPlacement(y = 25), reloaded.placement(key))
        store.save(key, key, BannerPlacement())
        store.save(other, other, BannerPlacement())
        assertEquals(null, reloaded.alternativeFor(key))
        assertEquals(BannerPlacement(), reloaded.placement(key))
    }

    @Test fun useKnownServerDurationWhenThereIsNoPlaybackHistory() {
        val video = runBlocking { add("Films/Some.Great_Film.mp4", 3) }.copy(serverDurationMs = 6_720_000L)
        rule.setContent { InLook("OCEAN") { VideosBanner(vm, listOf(video), showText = true, bleed = true, onPlay = {}) } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("1h 52m").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aSavedLegacyOffsetWinsAndZeroCanBeSavedExplicitly() {
        val id = UUID.randomUUID().toString()
        val prefs = app.getSharedPreferences("videos_banner_framing", android.content.Context.MODE_PRIVATE)
        prefs.edit().putInt("y:$id", 45).apply()
        val store = BannerFramingPrefs(app)
        try {
            assertEquals(BannerPlacement(y = 45), store.placement(id))
            store.save(id, id, BannerPlacement(y = 0))
            assertEquals(BannerPlacement(y = 0), BannerFramingPrefs(app).placement(id))
        } finally {
            store.save(id, id, BannerPlacement())
        }
        assertEquals(false, prefs.contains("y:$id"))
    }
}
