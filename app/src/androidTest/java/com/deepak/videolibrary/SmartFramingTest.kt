package com.deepak.videolibrary

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAbsoluteAlignment
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.AppRoot
import com.deepak.videolibrary.ui.BANNER_TAG
import com.deepak.videolibrary.ui.BannerFace
import com.deepak.videolibrary.ui.BannerFaces
import com.deepak.videolibrary.ui.BannerFocus
import com.deepak.videolibrary.ui.BannerFocusCache
import com.deepak.videolibrary.ui.BannerFound
import com.deepak.videolibrary.ui.BannerGuides
import com.deepak.videolibrary.ui.BannerPlacement
import com.deepak.videolibrary.ui.GlassSettings
import com.deepak.videolibrary.ui.LibraryTheme
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.LocalGlassSettings
import com.deepak.videolibrary.ui.LocalLibraryTheme
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.deepak.videolibrary.ui.VideosBanner
import com.deepak.videolibrary.ui.VideosScreen
import com.deepak.videolibrary.ui.bannerPictureId
import com.deepak.videolibrary.ui.rememberBannerFound
import com.deepak.videolibrary.ui.rememberBannerPlace
import com.deepak.videolibrary.ui.smartBannerPosition
import com.deepak.videolibrary.ui.themeFamilies
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID
import kotlin.math.abs

/**
 * Smart framing (owner, 2026-12-18): the banner's pictures lie so that faces are seen. "Precalculate the next banner's
 * final crop before transitioning. Prevent double repositioning and visible jumping. Allow at most one smooth
 * correction on first load."
 */
class SmartFramingTest {
    @get:Rule val rule = appComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val dir = File(app.cacheDir, "smart-framing-${System.nanoTime()}").apply { mkdirs() }

    @After fun clear() { dir.deleteRecursively() }

    // ---- Where the faces are ----

    /** Vermeer's Girl with a Pearl Earring (1665), high and to the left in a wide frame. */
    private fun painting(name: String = "painting.jpg") = File(dir, name).also { file ->
        instrumentation.context.assets.open("painted-face.jpg").use { input -> file.outputStream().use { input.copyTo(it) } }
    }

    @Test fun aFaceIsFoundInAPictureFile() {
        val found = checkNotNull(BannerFaces.look(app, painting()))
        assertEquals(IntSize(640, 360), IntSize(found.width, found.height))
        val face = found.faces.single()
        assertEquals(0.19f, face.left, 0.02f)
        assertEquals(0.23f, face.top, 0.02f)
        assertEquals(0.29f, face.right, 0.02f)
        assertEquals(0.49f, face.bottom, 0.02f)
    }

    /** Of a film strip only the first frame counts; the banner shows one frame at a time. */
    @Test fun ofAStripTheFirstFrameCounts() {
        val frame = BitmapFactory.decodeFile(painting().path)
        val strip = Bitmap.createBitmap(640, 360 * 3, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(strip).apply { drawColor(android.graphics.Color.GRAY); drawBitmap(frame, 0f, 0f, null) }
        val file = File(dir, "a.strip3.jpg").also { out -> out.outputStream().use { strip.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
        val found = checkNotNull(BannerFaces.look(app, file))
        assertEquals(360, found.height)
        assertEquals(0.23f, found.faces.single().top, 0.02f)
    }

    @Test fun aPictureWithoutFacesAndOneThatCannotBeRead() {
        val plain = File(dir, "plain.jpg")
        Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.GREEN) }
            .let { picture -> plain.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        assertEquals(BannerFocus(640, 360, emptyList()), BannerFaces.look(app, plain))
        assertNull(BannerFaces.look(app, File(dir, "broken.jpg").apply { writeText("no picture") }))
        assertNull(BannerFaces.look(app, File(dir, "missing.jpg")))
    }

    // ---- It never jumps ----

    private val high = BannerFocus(1920, 1080, listOf(BannerFace(0.12f, 0.2f, 0.30f, 0.55f)))
    private var guides by mutableStateOf(BannerGuides(411f, 586f, 88f, 32f, topTabs = false, floatingLine = true, rtl = false, dots = true, fontScale = 1f, studio = null))
    private var bounds by mutableStateOf(IntSize(1080, 1540))
    private val places = ArrayList<Alignment>()

    /** Every place the picture has been drawn at, each once, in order. */
    private fun show(found: BannerFound, placement: BannerPlacement = BannerPlacement(), motion: Boolean = true) = rule.setContent {
        val place = rememberBannerPlace(placement, found, bounds, guides, true, motion)
        if (places.lastOrNull() != place) places += place
    }

    private fun across(place: Alignment) = (place as? BiasAbsoluteAlignment)?.horizontalBias ?: 0f

    @Test fun aKnownPictureIsInItsPlaceFromTheFirstFrame() {
        show(BannerFound(high))
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals("$places", 1, places.size)
        assertTrue("moved to the face on the left: $places", across(places.single()) < -0.2f)
    }

    @Test fun onesFoundWhileItShowsItMovesThereOnceAndSoftly() {
        val found = BannerFound(null).apply { asked = true }
        show(found)
        rule.waitForIdle()
        assertEquals(listOf(Alignment.Center), places)
        rule.runOnIdle { found.focus = high }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        val steps = places.map(::across)
        assertTrue("in steps: $steps", steps.size > 5)
        assertTrue("always the same way: $steps", steps.zipWithNext().all { (before, after) -> after < before })
        val there = places.size
        rule.mainClock.advanceTimeBy(5_000)
        rule.waitForIdle()
        assertEquals("and it stays there", there, places.size)
    }

    /** Read back from an earlier day, a moment after the page opened: no slide, which would be seen at every start. */
    @Test fun readBackFromAnEarlierDayItDoesNotSlide() {
        val found = BannerFound(null)
        show(found)
        rule.waitForIdle()
        rule.runOnIdle { found.focus = high; found.asked = true }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals("$places", 2, places.size)
    }

    /** A notice above the page makes the banner taller for a while: the picture follows softly. Turned, it is there at once. */
    @Test fun aNoticeMovesItSoftlyAndTurningAtOnce() {
        val before = guides
        val notice = guides.copy(height = 662f, rise = 164f)
        fun standing(top: Float) = BannerFocus(1080, 1920, listOf(BannerFace(0.3f, top, 0.7f, top + 0.2f)))
        fun down(top: Float, height: Int, over: BannerGuides) = smartBannerPosition(1080, 1920, 1080, height, standing(top).faces, over.regions(true)).y
        // A face that the taller banner really shows best in another place.
        val top = (0..75).map { it / 100f }.first { abs(down(it, 1540, before) - down(it, 1740, notice)) >= 20 }
        show(BannerFound(standing(top)))
        rule.waitForIdle()
        assertEquals(1, places.size)
        rule.runOnIdle { bounds = IntSize(1080, 1740); guides = notice }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertTrue("in steps: $places", places.size > 5)
        val steps = places.size
        rule.runOnIdle { bounds = IntSize(2340, 900); guides = guides.copy(width = 891f, height = 343f, rise = 88f) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertTrue("$places", places.size <= steps + 1)
    }

    /** The app opened on another day: the picture waits for its known place, and is never drawn out of it first. */
    @Test fun aPictureSeenOnAnEarlierDayIsNeverShownOutOfItsPlace() {
        val id = UUID.randomUUID().toString().replace("-", "")
        runBlocking { BannerFocusCache(File(app.cacheDir, "banner-faces-v1")).get(id) { high } }
        val seen = ArrayList<Pair<Boolean, Boolean>>()
        var last: BannerFound? = null
        rule.setContent {
            val found = rememberBannerFound(id, painting())
            seen += found.asked to (found.focus != null)
            last = found
        }
        rule.waitUntil(5_000) { seen.last() == (true to true) }
        assertTrue("$seen", (true to false) !in seen)
        assertEquals(high, last!!.focus)
    }

    /** One never looked at is shown at once, in the middle, while its faces are looked for. */
    @Test fun aNewPictureIsShownWhileItsFacesAreLookedFor() {
        val seen = ArrayList<Pair<Boolean, Boolean>>()
        val file = painting()
        rule.setContent {
            val found = rememberBannerFound(UUID.randomUUID().toString().replace("-", "").let { new -> androidx.compose.runtime.remember { new } }, file)
            seen += found.asked to (found.focus != null)
        }
        rule.waitUntil(5_000) { seen.last() == (true to true) }
        assertTrue("$seen", (true to false) in seen)
    }

    @Test fun turnedOrWithAnimationsOffItHasItsNewPlaceAtOnce() {
        val found = BannerFound(null)
        show(found, motion = false)
        rule.runOnIdle { found.asked = true; found.focus = high }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals("$places", 2, places.size)
        rule.runOnIdle { bounds = IntSize(2400, 900) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals("$places", 3, places.size)
    }

    @Test fun aPlaceSetByHandStaysWhateverIsFound() {
        val found = BannerFound(null)
        show(found, BannerPlacement(x = 0))
        rule.runOnIdle { found.asked = true; found.focus = high }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals(listOf(Alignment.Center), places)
    }

    // ---- On the Videos page ----

    /**
     * A library of the test's own. Its videos are added before anything asks for [vm]: an opening library clears away
     * pictures of videos it does not know yet.
     */
    private inner class Library {
        private val services = ServiceLocator(app, "smart-framing-${UUID.randomUUID()}", SettingsStore(app))
        private val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val vm: LibraryViewModel by lazy {
            ViewModelProvider(owner, object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
            })[LibraryViewModel::class.java]
        }

        fun add(name: String, picture: File): VideoEntity = runBlocking {
            val row = VideoEntity(relativePath = "Films/$name", name = name, parentDir = "Films", size = 1, modified = 1, groupKey = "x", thumbStatus = "DONE", lastSeenSession = 1, addedAt = 1)
            row.copy(id = services.db.dao().insertVideo(row)).also { video ->
                picture.copyTo(com.deepak.videolibrary.thumbs.ThumbStore.thumbFile(services.artworkContext, video.id).apply { parentFile?.mkdirs() }, overwrite = true)
            }
        }

        fun pictureId(video: VideoEntity) = bannerPictureId(vm.currentLibraryId, vm.namespace.value, video.relativePath, checkNotNull(vm.videoArtwork(video)))

        fun close() = closeAfterUse(vm, owner.viewModelStore, services)
    }

    private fun theRound(smart: Boolean, check: (Library, List<VideoEntity>) -> Unit) {
        val library = Library()
        var shown by mutableStateOf(true)
        try {
            val videos = listOf("First.mp4", "Second.mp4", "Third.mp4").map { library.add(it, painting()) }
            rule.setContent {
                if (shown) VideoLibraryTheme { VideosBanner(library.vm, videos, showText = true, bleed = true, smartFraming = smart, turns = false, onPlay = {}) }
            }
            rule.waitUntil(10_000) { rule.onAllNodesWithText("First").fetchSemanticsNodes().isNotEmpty() }
            check(library, videos)
        } finally {
            rule.runOnIdle { shown = false }
            rule.waitForIdle()
            library.close()
        }
    }

    @Test fun theWholeRoundIsLookedAtWhileTheFirstIsShowing() = theRound(smart = true) { library, videos ->
        val cache = BannerFaces.cache(app)
        rule.waitUntil(10_000) { videos.all { cache.peek(library.pictureId(it)) != null } }
        rule.onNodeWithText("First").assertIsDisplayed()
        for (video in videos) assertEquals(1, cache.peek(library.pictureId(video))!!.faces.size)
    }

    @Test fun switchedOffNoPictureIsLookedAt() = theRound(smart = false) { library, videos ->
        Thread.sleep(1_000)
        rule.waitForIdle()
        for (video in videos) assertNull(BannerFaces.cache(app).peek(library.pictureId(video)))
    }

    /** The whole Videos page with twelve films and Shuffle on, not turning by itself. */
    private inner class Shuffled(val library: Library) {
        val films = (1..12).map { library.add("Film $it.mp4", painting()) }
        private val cache = BannerFaces.cache(app)
        private val banner get() = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions) and hasAnyAncestor(hasTestTag(BANNER_TAG)))
        private fun title(film: VideoEntity) = film.name.removeSuffix(".mp4")

        fun known() = films.filter { cache.peek(library.pictureId(it)) != null }
        fun inTheBanner() = films.filter { rule.onAllNodes(hasContentDescription("Show ${title(it)}", ignoreCase = true)).fetchSemanticsNodes().isNotEmpty() }

        /** On to the next five, as a pull past the last picture does. */
        fun goOn() {
            val these = inTheBanner()
            val round = banner.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "Show other videos" }
            rule.runOnIdle { round.action() }
            rule.waitUntil(5_000) { inTheBanner().none { it in these } && inTheBanner().size == 5 }
        }

        fun assertShows(film: VideoEntity) {
            rule.onNode(hasText(title(film)) and hasAnyAncestor(hasTestTag(BANNER_TAG))).assertIsDisplayed()
        }
    }

    private fun shuffled(check: Shuffled.() -> Unit) {
        val library = Library()
        var shown by mutableStateOf(true)
        try {
            withBannerChoices { prefs ->
                val page = Shuffled(library)
                prefs.edit().putBoolean("on", true).putString("order", "SHUFFLE").putBoolean("turns", false)
                    .putStringSet("folders:${library.vm.namespace.value}", setOf("Films")).commit()
                rule.setContent { if (shown) VideoLibraryTheme { VideosScreen(library.vm, rememberLazyGridState(), onPlay = { _, _ -> }) } }
                rule.waitUntil(20_000) { page.inTheBanner().size == 5 && page.known().containsAll(page.inTheBanner()) }
                page.check()
            }
        } finally {
            rule.runOnIdle { shown = false }
            rule.waitForIdle()
            library.close()
        }
    }

    /**
     * Owner, 2026-12-18: "it happening whenever new group start first" picture only. With Shuffle the next five come after
     * the last of these. The first of them is looked at while these are showing, so it too is in its place when it comes.
     */
    @Test fun theFirstOfTheNextFiveIsLookedAtBeforeItsTurn() = shuffled {
        rule.waitUntil(5_000) { known().size == 6 }
        val next = (known() - inTheBanner()).single()
        goOn()
        assertShows(next)
        // And so on: these five, the next five, and the first of the two that are left.
        rule.waitUntil(10_000) { known().size == 11 }
    }

    /** Hidden from a menu (the banner's own, say), a film leaves the banner as it leaves the list. */
    @Test fun aFilmHiddenLeavesTheBanner() = shuffled {
        val hidden = inTheBanner().first()
        rule.runOnIdle { library.vm.hidePath(hidden.relativePath, false) }
        rule.waitUntil(10_000) { hidden !in inTheBanner() && inTheBanner().size == 5 }
    }

    /** A film hidden while it waits for its turn is not shown any more, and the one in its place is looked at. */
    @Test fun whenTheListChangesTheNextFiveAreChosenAgain() = shuffled {
        rule.waitUntil(5_000) { known().size == 6 }
        val gone = (known() - inTheBanner()).single()
        rule.runOnIdle { library.vm.hidePath(gone.relativePath, false) }
        rule.waitUntil(10_000) { known().size == 7 }
        val next = (known() - inTheBanner() - gone).single()
        goOn()
        assertShows(next)
        assertTrue("gone for good", gone !in inTheBanner())
    }

    // ---- By eye ----

    /**
     * Opt-in (`-e framingShot <folder of pictures on the device>`): the whole app with those pictures in its banner, in
     * the screen's own size, kept as framing-<size>-<look>-<number>-<on or off>.png in the app's files.
     */
    @Test fun theRealPageByEye() {
        val folder = InstrumentationRegistry.getArguments().getString("framingShot")
        org.junit.Assume.assumeTrue(folder != null)
        val looks = (InstrumentationRegistry.getArguments().getString("framingLooks") ?: "CINEMA_GLASS").split(",")
        val large = InstrumentationRegistry.getArguments().getString("framingLarge") == "true"
        val size = app.resources.displayMetrics.let { "${it.widthPixels}x${it.heightPixels}" }
        val notes = app.getSharedPreferences("whats_new", android.content.Context.MODE_PRIVATE)
        val notesSeen = notes.getString("seen", null)
        notes.edit().putString("seen", com.deepak.videolibrary.ui.WhatsNew.RELEASE).commit()
        val library = Library()
        var look by mutableStateOf<LibraryTheme?>(null)
        var shown by mutableStateOf(true)
        try {
            withBannerChoices { prefs ->
                File(folder!!).listFiles()!!.filter { it.name.endsWith(".jpg") }.sorted().take(5).forEachIndexed { i, file -> library.add("Sample film ${i + 1}.mp4", file) }
                prefs.edit().putBoolean("on", true).putBoolean("large", large).putBoolean("turns", false)
                    .putStringSet("folders:${library.vm.namespace.value}", setOf("Films")).commit()
                look = themeFamilies.first { it.key == looks[0] }.night
                rule.setContent {
                    if (shown) VideoLibraryTheme {
                        CompositionLocalProvider(LocalLibraryTheme provides look!!, LocalGlassSettings provides GlassSettings()) { AppRoot(library.vm) }
                    }
                }
                rule.waitUntil(20_000) { rule.onAllNodesWithText("Play").fetchSemanticsNodes().isNotEmpty() }
                for (name in looks) for (smart in listOf(false, true)) {
                    rule.runOnIdle { look = themeFamilies.first { it.key == name }.night; prefs.edit().putBoolean("smartFraming", smart).commit() }
                    for (n in 1..5) {
                        val dot = hasContentDescription("Show Sample film $n", ignoreCase = true)
                        if (rule.onAllNodes(dot).fetchSemanticsNodes().isEmpty()) continue
                        rule.onNode(dot).performSemanticsAction(SemanticsActions.OnClick)
                        rule.waitForIdle()
                        Thread.sleep(700)
                        instrumentation.uiAutomation.takeScreenshot()?.let { picture ->
                            File(app.getExternalFilesDir(null), "framing-$size-$name-$n-${if (smart) "on" else "off"}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        }
                    }
                }
            }
        } finally {
            rule.runOnIdle { shown = false }
            rule.waitForIdle()
            if (notesSeen == null) notes.edit().remove("seen").commit() else notes.edit().putString("seen", notesSeen).commit()
            library.close()
        }
    }
}
