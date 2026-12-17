package com.deepak.videolibrary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.deepak.videolibrary.ui.CollapsingHeader
import com.deepak.videolibrary.ui.DropAction
import com.deepak.videolibrary.ui.GlassSettings
import com.deepak.videolibrary.ui.LiquidDrops
import com.deepak.videolibrary.ui.LocalGlassSettings
import com.deepak.videolibrary.ui.LocalLibraryTheme
import com.deepak.videolibrary.ui.PageTopSlot
import com.deepak.videolibrary.ui.StayAtTopWhenARowArrives
import com.deepak.videolibrary.ui.VideoLibraryTheme
import com.deepak.videolibrary.ui.belowPageTop
import com.deepak.videolibrary.ui.rememberCollapsingHeader
import com.deepak.videolibrary.ui.themeFamilies
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/**
 * Owner, 2026-12-16, on the tablet: "when i scroll any section ... it should take full screen to scroll currently
 * there is a border at the top", "when i open video section its doesnt open from top where banner starts", and
 * "when click on 3 dot menu on banner its flash for half seconds".
 */
class FullScreenScrollTest {
    @get:Rule val rule = appComposeRule()

    private fun bounds(tag: String): Rect = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    /** A scroll back up of 84dp: the same finger travel on every screen (220 pixels fell short on a denser phone). */
    private val pullBack: Float get() = with(rule.density) { 84.dp.toPx() }

    /** A page as the sections build theirs: a top bar that slides away, over a list. [inset] is what the bars above take. */
    @Composable
    private fun Page(inset: Int, bar: Boolean = true) {
        PageTopSlot(inset, Modifier.fillMaxSize().testTag("page")) {
            val header = rememberCollapsingHeader()
            Column(Modifier.fillMaxSize().nestedScroll(header.connection)) {
                if (bar) CollapsingHeader(header, resetKey = Unit) { Box(Modifier.fillMaxWidth().height(56.dp).testTag("bar")) }
                // A page with no bar of its own asks to start below the bars.
                LazyColumn(Modifier.fillMaxSize().then(if (bar) Modifier else Modifier.belowPageTop()).testTag("list")) {
                    items(60) { Box(Modifier.fillMaxWidth().height(80.dp)) { Text("row $it") } }
                }
            }
        }
    }

    @Test fun thePagesBarKeepsTheRoomUnderTheBarsAndScrollingGivesTheListTheWholeScreen() {
        rule.setContent { Page(inset = 90) }
        val page = bounds("page")
        // At rest the bar's own content starts below what lies over the top of the window, and the list under it.
        assertEquals(page.top + 90f, bounds("bar").top, 1f)
        assertEquals(bounds("bar").bottom, bounds("list").top, 1f)
        // Scrolling down slides the bar and that room away together: the list reaches the very top.
        rule.onNodeWithTag("list").performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top) }
        rule.waitForIdle()
        assertEquals(page.top, bounds("list").top, 1f)
        // A scroll back up brings the bar back in over the list, which keeps the whole screen (owner: "when scrolling
        // up its still creating border where top bar is").
        rule.onNodeWithTag("list").performTouchInput { swipeDown(startY = centerY, endY = centerY + pullBack) }
        rule.waitForIdle()
        assertEquals(page.top + 90f, bounds("bar").top, 1f)
        assertEquals(page.top, bounds("list").top, 1f)
        // Back at the top of the list the bar has its own place again, and the list starts under it.
        repeat(4) { rule.onNodeWithTag("list").performTouchInput { swipeDown(startY = top + 10f, endY = bottom) } }
        rule.waitForIdle()
        assertEquals(page.top + 90f, bounds("bar").top, 1f)
        assertEquals(bounds("bar").bottom, bounds("list").top, 1f)
    }

    /** With the page's bar on the tabs' line, what is left in a header stays away until the top; a selection's bar does not. */
    @Test fun withATabLineNothingComesBackOverTheListBeforeItsTopButASelectionsBarStaysOnShow() {
        var selecting by mutableStateOf(false)
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                com.deepak.videolibrary.ui.LocalTopLine provides androidx.compose.runtime.remember { com.deepak.videolibrary.ui.TopLineSeat(com.deepak.videolibrary.ui.TopLine(), 2) },
            ) {
                PageTopSlot(90, Modifier.fillMaxSize().testTag("page")) {
                    val header = rememberCollapsingHeader()
                    Column(Modifier.fillMaxSize().nestedScroll(header.connection)) {
                        CollapsingHeader(header, resetKey = Unit) {
                            if (selecting) com.deepak.videolibrary.ui.PinHeader()
                            Box(Modifier.fillMaxWidth().height(56.dp).testTag("bar"))
                        }
                        LazyColumn(Modifier.fillMaxSize().testTag("list")) {
                            items(60) { Box(Modifier.fillMaxWidth().height(80.dp)) { Text("row $it") } }
                        }
                    }
                }
            }
        }
        val page = bounds("page")
        rule.onNodeWithTag("list").performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top) }
        rule.waitForIdle()
        assertEquals(page.top, bounds("list").top, 1f)
        // A scroll up in the middle of the list: the list keeps the whole screen and nothing lies over it.
        rule.onNodeWithTag("list").performTouchInput { swipeDown(startY = centerY, endY = centerY + pullBack) }
        rule.waitForIdle()
        assertEquals(page.top, bounds("list").top, 1f)
        assertTrue("what is in the header is still out of sight", bounds("bar").bottom <= page.top + 1f)
        // A selection begun there has its bar on show at once, below the bars' room.
        selecting = true
        rule.waitForIdle()
        assertEquals(page.top + 90f, bounds("bar").top, 1f)
        assertEquals(page.top, bounds("list").top, 1f)
        selecting = false
        rule.waitForIdle()
        // At the top of the list the header has its place again.
        repeat(4) { rule.onNodeWithTag("list").performTouchInput { swipeDown(startY = top + 10f, endY = bottom) } }
        rule.waitForIdle()
        assertEquals(page.top + 90f, bounds("bar").top, 1f)
        assertEquals(bounds("bar").bottom, bounds("list").top, 1f)
    }

    /** Owner, 2026-12-16: "search bar and three dot menu should be at top right corner". */
    @Test fun whereThereIsATabLineThePagesBarGoesOnItTitleAtTheStartAndButtonsAtTheEnd() {
        val line = com.deepak.videolibrary.ui.TopLine()
        var searching by mutableStateOf(false)
        var query by mutableStateOf("")
        rule.setContent {
            Column(Modifier.fillMaxSize()) {
                androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().height(56.dp)) {
                    Box(Modifier.weight(1f).testTag("start")) { line.bar(2)?.start?.invoke() }
                    Box(Modifier.size(120.dp, 56.dp))
                    Box(Modifier.weight(1f).testTag("end"), contentAlignment = Alignment.CenterEnd) { line.bar(2)?.end?.invoke() }
                }
                androidx.compose.runtime.CompositionLocalProvider(com.deepak.videolibrary.ui.LocalTopLine provides androidx.compose.runtime.remember { com.deepak.videolibrary.ui.TopLineSeat(line, 2) }) {
                    Box(Modifier.testTag("place")) {
                        com.deepak.videolibrary.ui.SearchableTopBar("Videos", searching, { searching = it }, query, { query = it }, "Search videos")
                    }
                }
            }
        }
        rule.waitForIdle()
        fun within(outer: Rect, inner: Rect) = inner.left >= outer.left - 1f && inner.right <= outer.right + 1f
        // Nothing of it is left where the page has it.
        assertEquals(0f, bounds("place").height, 0.5f)
        val title = rule.onNodeWithText("Videos").fetchSemanticsNode().boundsInRoot
        val search = rule.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot
        assertTrue("the title before the tabs", within(bounds("start"), title))
        assertTrue("the buttons after them", within(bounds("end"), search))
        assertTrue("at the far end", bounds("end").right - search.right < 48f)
        // Searching: the field takes the title's end of the line.
        rule.onNodeWithContentDescription("Search").performClick()
        rule.waitForIdle()
        val close = rule.onNodeWithContentDescription("Close search").fetchSemanticsNode().boundsInRoot
        assertTrue(within(bounds("start"), close))
        assertEquals(0f, bounds("place").height, 0.5f)
    }

    /** Owner, 2026-12-16: "remove skywing logo in videos section on top left corner". */
    @Test fun aPageWithNoTitleHasNothingBeforeTheTabsButItsSearchFieldWhileThatIsOpen() {
        val line = com.deepak.videolibrary.ui.TopLine()
        var searching by mutableStateOf(false)
        rule.setContent {
            Column(Modifier.fillMaxSize()) {
                // As the app's line does it: nothing is drawn at the start while the page has nothing for it.
                Box(Modifier.fillMaxWidth().height(56.dp)) { line.bar(2)?.let { if (it.hasStart) it.start() } }
                androidx.compose.runtime.CompositionLocalProvider(com.deepak.videolibrary.ui.LocalTopLine provides androidx.compose.runtime.remember { com.deepak.videolibrary.ui.TopLineSeat(line, 2) }) {
                    com.deepak.videolibrary.ui.SearchableTopBar("Videos", searching, { searching = it }, "", {}, "Search videos", titled = false)
                }
            }
        }
        rule.waitForIdle()
        assertEquals("nothing to draw there", false, line.bar(2)!!.hasStart)
        searching = true
        rule.waitForIdle()
        assertEquals("the field's place", true, line.bar(2)!!.hasStart)
        rule.onNodeWithContentDescription("Close search").assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertEquals("nothing again", false, line.bar(2)!!.hasStart)
    }

    /**
     * Folders as the app draws it: three pages in a pager, put together apart from the hub's line that has their buttons.
     * That line is where it stands or, [onTabLine], on the tabs' line, drawn after the page. A folder opened in the last
     * page has a title and buttons of its own. Each page's list comes in the very moment the line first shows the page.
     */
    private inner class Hub(private val onTabLine: Boolean, opened: Boolean = false) {
        private val line = com.deepak.videolibrary.ui.TopLine()
        private val searching = androidx.compose.runtime.mutableStateListOf(false, false, false)
        private var page by mutableStateOf(if (opened) 2 else 0)
        private var open by mutableStateOf(opened)

        @Composable private fun Bar(index: Int, title: String, button: String) =
            com.deepak.videolibrary.ui.SearchableTopBar(title, searching[index], { searching[index] = it }, "", {}, "Search") { Text(button) }

        fun show() = rule.setContent {
            val seat = androidx.compose.runtime.remember { if (onTabLine) com.deepak.videolibrary.ui.TopLineSeat(line, 2) else null }
            androidx.compose.runtime.CompositionLocalProvider(com.deepak.videolibrary.ui.LocalTopLine provides seat) {
                val bars = com.deepak.videolibrary.ui.rememberHubBars()
                val pager = androidx.compose.foundation.pager.rememberPagerState(page) { 3 }
                androidx.compose.runtime.LaunchedEffect(page) { pager.animateScrollToPage(page) }
                Column(Modifier.fillMaxSize()) {
                    if (!open) com.deepak.videolibrary.ui.HubBarLine(bars, pager.currentPage, "SkyWing")
                    androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.weight(1f)) { index ->
                        val inside = open && index == 2
                        var listed by androidx.compose.runtime.remember(inside) { mutableStateOf(false) }
                        androidx.compose.runtime.SideEffect { listed = true }
                        val films = if (listed && pager.currentPage == index) 12 else 0
                        // As in the app, the pages' bars are not the same code: one takes the other's place whole.
                        val bar: @Composable () -> Unit = when {
                            inside -> ({ Bar(index, "Folder with $films", "Play $films in the folder") })
                            index == 1 -> ({ Bar(index, "Virtual", "Play $films on 1") })
                            else -> ({ Bar(index, "Other", "Play $films on $index") })
                        }
                        androidx.compose.runtime.CompositionLocalProvider(com.deepak.videolibrary.ui.LocalHubBarSlot provides androidx.compose.runtime.remember { com.deepak.videolibrary.ui.HubBarSlot(bars, index) }) {
                            if (inside) bar() else com.deepak.videolibrary.ui.HubTopBar(bar)
                        }
                    }
                    if (onTabLine) Box(Modifier.fillMaxWidth().height(56.dp)) { line.bar(2)?.start?.invoke() }
                    if (onTabLine) Box(Modifier.fillMaxWidth().height(56.dp)) { line.bar(2)?.end?.invoke() }
                }
            }
        }

        /** The page is on the line as it is now, and its buttons work. */
        private fun assertFollowed(title: String, button: String) {
            rule.waitForIdle()
            rule.onNodeWithText(title).assertIsDisplayed()
            rule.onNodeWithText(button).assertIsDisplayed()
            rule.onNodeWithContentDescription("Search").performClick()
            rule.onNodeWithContentDescription("Close search").assertIsDisplayed().performClick()
            rule.onNodeWithText(button).assertIsDisplayed()
        }

        fun goTo(index: Int) {
            rule.runOnUiThread { open = false; page = index }
            assertFollowed("SkyWing", "Play 12 on $index")
        }

        fun openAFolder() {
            rule.runOnUiThread { open = true }
            assertFollowed("Folder with 12", "Play 12 in the folder")
        }
    }

    @Test fun theLineOfFoldersFollowsThePageItShows() = Hub(onTabLine = false).run { show(); goTo(0); goTo(1); goTo(2); goTo(0) }

    @Test fun onTheTabsLineItDoesTooAndSoDoesAFolderOpenedInIt() = Hub(onTabLine = true).run {
        show(); goTo(0); goTo(1); goTo(2)
        openAFolder(); goTo(2); openAFolder()
    }

    /** Back in Folders from another section, the folder that was open still is. */
    @Test fun aFolderStillOpenIsOnTheTabsLineToo() = Hub(onTabLine = true, opened = true).run { show(); openAFolder(); goTo(2) }

    /** A page that has a title keeps its place on the line, searching or not. */
    @Test fun aPageWithATitleAlwaysHasSomethingBeforeTheTabs() {
        val line = com.deepak.videolibrary.ui.TopLine()
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(com.deepak.videolibrary.ui.LocalTopLine provides androidx.compose.runtime.remember { com.deepak.videolibrary.ui.TopLineSeat(line, 2) }) {
                com.deepak.videolibrary.ui.SearchableTopBar("Folders", false, {}, "", {}, "Search folders")
            }
        }
        rule.waitForIdle()
        assertEquals(true, line.bar(2)!!.hasStart)
    }

    @Test fun withNoTitleAndNoTabLineTheButtonsAreStillAtTheFarEnd() {
        rule.setContent {
            Box(Modifier.fillMaxWidth().testTag("place")) {
                com.deepak.videolibrary.ui.SearchableTopBar("Videos", false, {}, "", {}, "Search videos", titled = false)
            }
        }
        rule.onNodeWithText("Videos").assertDoesNotExist()
        rule.onNodeWithContentDescription("SkyWing icon").assertDoesNotExist()
        val search = rule.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot
        assertTrue("at the far end (${search.right}, ${bounds("place").right})", bounds("place").right - search.right < 48f)
    }

    /** Owner, 2026-12-16: "on phone search icon and 3 dot on top right corner is too big make it bit smaller. on tab its look alright". */
    @Test fun onAPhoneTheLinesButtonsAreSmallerAndOnATabletAsTheyWere() {
        val line = com.deepak.videolibrary.ui.TopLine()
        var low by mutableStateOf(true)
        rule.setContent {
            Column(Modifier.fillMaxSize()) {
                androidx.compose.runtime.CompositionLocalProvider(com.deepak.videolibrary.ui.LocalTopLineLow provides low) {
                    Box(Modifier.testTag("end")) { line.bar(2)?.end?.invoke() }
                    Box(Modifier.testTag("start")) { line.bar(2)?.start?.invoke() }
                }
                androidx.compose.runtime.CompositionLocalProvider(com.deepak.videolibrary.ui.LocalTopLine provides androidx.compose.runtime.remember { com.deepak.videolibrary.ui.TopLineSeat(line, 2) }) {
                    com.deepak.videolibrary.ui.SearchableTopBar("Videos", false, {}, "", {}, "Search videos")
                }
            }
        }
        rule.waitForIdle()
        val dp = rule.density.density
        // A button's own bounds are its 40dp round either way: what changes is the room each one takes on the line.
        val phone = bounds("end")
        assertEquals("a phone's line", 40f, phone.height / dp, 0.6f)
        assertEquals(40f, bounds("start").height / dp, 0.6f)
        low = false
        rule.waitForIdle()
        val tablet = bounds("end")
        assertEquals("a tablet's line", 48f, tablet.height / dp, 0.6f)
        assertEquals(48f, bounds("start").height / dp, 0.6f)
        assertTrue("each button takes 8dp less on a phone (${phone.width / dp}, ${tablet.width / dp})", (tablet.width - phone.width) / dp >= 7.4f)
    }

    @Test fun whereThereIsNoTabLineThePagesBarStaysInItsPlace() {
        rule.setContent {
            Box(Modifier.testTag("place")) { com.deepak.videolibrary.ui.SearchableTopBar("Videos", false, {}, "", {}, "Search videos") }
        }
        assertTrue(bounds("place").height > 100f)
        rule.onNodeWithText("Videos").assertIsDisplayed()
        rule.onNodeWithContentDescription("Search").assertIsDisplayed()
    }

    @Test fun aPageWithNoBarOfItsOwnStartsBelowTheBars() {
        rule.setContent { Page(inset = 90, bar = false) }
        assertEquals(bounds("page").top + 90f, bounds("list").top, 1f)
    }

    @Test fun whereThereIsNoRoomToKeepNothingChanges() {
        rule.setContent { Page(inset = 0) }
        assertEquals(bounds("page").top, bounds("bar").top, 1f)
        assertEquals(bounds("bar").bottom, bounds("list").top, 1f)
    }

    /**
     * Settings on a tablet: two panes side by side, each composed while the page is laid out (as a pane that first
     * measures its room is). Each keeps the room for itself, once: on the tablet the first build kept it twice.
     */
    @Test fun panesSideBySideEachKeepTheRoomOnce() {
        rule.setContent {
            PageTopSlot(90, Modifier.fillMaxSize().testTag("page")) {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                    // The panes take the room the page measured, as Settings' two panes do.
                    androidx.compose.foundation.layout.Row(Modifier.size(maxWidth, maxHeight)) {
                        for (pane in listOf("left", "right")) {
                            PageTopSlot(com.deepak.videolibrary.ui.LocalPageTop.current?.inset ?: 0, Modifier.weight(1f).fillMaxSize()) {
                                Column {
                                    CollapsingHeader(rememberCollapsingHeader(), resetKey = Unit) { Box(Modifier.fillMaxWidth().height(40.dp).testTag(pane)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        val page = bounds("page")
        assertEquals(page.top + 90f, bounds("left").top, 1f)
        assertEquals(page.top + 90f, bounds("right").top, 1f)
    }

    @Test fun aHeaderInsideThePageKeepsTheRoomOnlyWhileThePagesOwnIsAway() {
        var own by mutableStateOf(true)
        rule.setContent {
            PageTopSlot(90, Modifier.fillMaxSize().testTag("page")) {
                Column(Modifier.fillMaxSize()) {
                    if (own) CollapsingHeader(rememberCollapsingHeader(), resetKey = Unit) { Box(Modifier.fillMaxWidth().height(40.dp).testTag("own")) }
                    CollapsingHeader(rememberCollapsingHeader(), resetKey = Unit, inside = true) { Box(Modifier.fillMaxWidth().height(40.dp).testTag("inside")) }
                }
            }
        }
        val page = bounds("page")
        fun both() {
            assertEquals(page.top + 90f, bounds("own").top, 1f)
            assertEquals(bounds("own").bottom, bounds("inside").top, 1f)
        }
        both()
        rule.runOnIdle { own = false }
        rule.waitForIdle()
        assertEquals(page.top + 90f, bounds("inside").top, 1f)
        // And back: the page's own leads again, though it came second this time.
        rule.runOnIdle { own = true }
        rule.waitForIdle()
        both()
    }

    /** Videos as it loads: Continue watching and the videos first, the banner a moment later, above them. */
    @Composable
    private fun Videos(state: LazyGridState, banner: Boolean, stay: Boolean) {
        if (stay) StayAtTopWhenARowArrives(state, banner, "banner")
        LazyVerticalGrid(GridCells.Fixed(2), state = state, modifier = Modifier.fillMaxSize()) {
            if (banner) item(span = { GridItemSpan(maxLineSpan) }, key = "banner") { Box(Modifier.fillMaxWidth().height(300.dp).testTag("banner")) }
            item(span = { GridItemSpan(maxLineSpan) }, key = "continue") { Box(Modifier.fillMaxWidth().height(200.dp).testTag("continue")) }
            items(80, key = { "video $it" }) { Box(Modifier.fillMaxWidth().height(120.dp)) }
        }
    }

    @Test fun leftAloneAListOpensAtContinueWatchingWithTheBannerOutOfSight() {
        // Why Videos did not open at its banner: a list keeps showing the row it was showing.
        val state = LazyGridState()
        var banner by mutableStateOf(false)
        rule.setContent { Videos(state, banner, stay = false) }
        rule.runOnIdle { banner = true }
        rule.waitForIdle()
        rule.runOnIdle { assertEquals(1, state.firstVisibleItemIndex) }
    }

    @Test fun videosOpensAtItsBannerThoughTheBannerArrivesAfterTheList() {
        val state = LazyGridState()
        var banner by mutableStateOf(false)
        rule.setContent { Videos(state, banner, stay = true) }
        rule.runOnIdle { banner = true }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(0, state.firstVisibleItemIndex)
            assertEquals(0, state.firstVisibleItemScrollOffset)
        }
        rule.onNodeWithTag("banner").assertIsDisplayed()
        assertEquals(bounds("banner").bottom, bounds("continue").top, 1f)
    }

    @Test fun aListThatWasScrolledIsLeftWhereItIsWhenTheBannerArrives() {
        val state = LazyGridState(firstVisibleItemIndex = 9)
        var banner by mutableStateOf(false)
        rule.setContent { Videos(state, banner, stay = true) }
        val before = rule.runOnIdle { state.layoutInfo.visibleItemsInfo.first().key }
        rule.runOnIdle { banner = true }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(before, state.layoutInfo.visibleItemsInfo.first().key)
            assertEquals(10, state.firstVisibleItemIndex)
        }
    }

    @Test fun videosLeftPartOfTheWayDownItsBannerKeepsThatPlaceUnlessTheListIsMovedFirst() {
        val state = LazyGridState()
        var banner by mutableStateOf(true)
        var open by mutableStateOf(true)
        rule.setContent { Box(Modifier.fillMaxSize().testTag("videos")) { if (open) Videos(state, banner, stay = true) } }
        for (moved in listOf(false, true)) {
            rule.runOnIdle { runBlocking { state.scrollToItem(0, 150) } }
            rule.runOnIdle { open = false; banner = false }
            rule.waitForIdle()
            // Opened again, the banner not there yet.
            rule.runOnIdle { open = true }
            rule.waitForIdle()
            if (moved) rule.onNodeWithTag("videos").performTouchInput { swipeUp(durationMillis = 300) }
            rule.waitForIdle()
            val before = rule.runOnIdle { state.layoutInfo.visibleItemsInfo.first().key }
            rule.runOnIdle { banner = true }
            rule.waitForIdle()
            rule.runOnIdle {
                if (moved) assertEquals(before, state.layoutInfo.visibleItemsInfo.first().key)
                else assertEquals(0 to 150, state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset)
            }
        }
    }

    /**
     * The light of the rims in a strip across the top of the drops, above their symbols: what is brighter there than
     * the glass's own grey (about 36 of 255 on the black stage; nothing else is in the strip). The floor is kept just
     * above that grey, so a faint rim counts for nearly as much as it shows.
     */
    private fun rimLight(): Float {
        val image = rule.onNodeWithTag("stage").captureToImage().asAndroidBitmap()
        val density = image.width / 360f
        var light = 0f
        for (y in (33 * density).toInt() until (46 * density).toInt()) for (x in 0 until image.width) {
            val pixel = image.getPixel(x, y)
            val luminance = 0.2126f * android.graphics.Color.red(pixel) + 0.7152f * android.graphics.Color.green(pixel) + 0.0722f * android.graphics.Color.blue(pixel)
            if (luminance > 39f) light += luminance - 39f
        }
        return light
    }

    @Test fun theSplittingButtonsRimsFadeWithTheMovementAndNeverComeOrGoInOneFrame() {
        var open by mutableStateOf(false)
        val actions = List(3) { DropAction(Icons.Filled.Info, "Action $it") {} }
        rule.setContent {
            VideoLibraryTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalLibraryTheme provides themeFamilies.first { it.key == "CINEMA_GLASS" }.night,
                    LocalGlassSettings provides GlassSettings(),
                ) {
                    Box(Modifier.size(360.dp, 120.dp).background(Color.Black).testTag("stage"), contentAlignment = Alignment.CenterStart) {
                        Box(Modifier.padding(start = 30.dp)) { LiquidDrops(open, { open = it }, actions, label = "More", towardEnd = true) }
                    }
                }
            }
        }
        rule.waitForIdle()
        val closed = rimLight()
        assertTrue("the closed button has its rim", closed > 0f)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { open = true }
        // Out, the bounce, and to rest: every frame of it.
        val frames = List(110) {
            rule.mainClock.advanceTimeByFrame()
            rimLight()
        }
        val settled = frames.last()
        assertTrue("open, every drop has its rim: $closed then $settled", settled > closed * 2.5f)
        val steps = (listOf(closed) + frames).zipWithNext { before, after -> abs(after - before) }
        val worst = steps.max()
        val shown = (listOf(closed) + frames).take(40).joinToString(" ") { (it / settled * 100).toInt().toString() }
        assertTrue("the rims came or went in one frame (${steps.indexOf(worst)}): $worst of $settled; frame by frame, % of settled: $shown", worst < settled * 0.6f)
        // Once the drops have arrived nothing flickers while the bounce dies away.
        val tail = frames.takeLast(40)
        assertTrue("flicker at rest: ${tail.min()} to ${tail.max()} of $settled", tail.max() - tail.min() < settled * 0.25f)
    }
}
