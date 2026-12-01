package com.skywing.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.skywing.desktop.artwork.ArtworkKeys
import com.skywing.desktop.artwork.ArtworkPreferences
import com.skywing.desktop.artwork.ArtworkRepository
import com.skywing.desktop.artwork.PerformerCandidate
import com.skywing.desktop.artwork.PortraitLookup
import java.io.File
import java.nio.file.Files
import java.util.prefs.Preferences
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Review matches (called Review suggestions before Part 3), the bigger window (owner, 2026-11-30, canvas board 4): where the folder is, how many videos it
 * has, its place in the queue, Skip for later in this session, and the keys 1-9, S and Esc.
 */
class ReviewWindowTest {
    private val library = File(System.getProperty("java.io.tmpdir"), "Library")
    private val actor = File(library, "Actor name")

    private fun video(folder: File, name: String) = WindowsMediaEntry(File(folder, name).path, "s", "PC", "Videos", 1, 1)

    private val inActor = listOf(video(actor, "Video 1.mkv"), video(actor, "Video 2.mkv"))
    private val elsewhere = video(File(library, "Other"), "Video 3.mkv")
    private val all = inActor + elsewhere

    @Test fun aCustomFolderSaysWhereItIsWhatItReadsAndHowManyVideos() {
        val data = OrganizerData(own = listOf(OwnFolder("o1", "Folder name", folders = listOf(actor.path))))

        val place = reviewPlace(ArtworkKeys.ownFolder("o1"), data, all)

        assertEquals(listOf("Custom folders", "Folder name"), place.crumbs)
        assertEquals(inActor, place.videos)
        assertEquals(actor.path, place.readsFrom)
        assertEquals(actor.path, place.folder)
    }

    @Test fun aDriveFolderShowsItsPathAsItIsWrittenNotTheKeysLowerCase() {
        val place = reviewPlace(ArtworkKeys.originalFolder(actor.path), OrganizerData(), all)

        assertEquals(listOf("Files and drives", actor.path), place.crumbs)
        assertEquals(inActor, place.videos)
        assertEquals(actor.path, place.folder)
    }

    @Test fun aNameSaysWhichVirtualFolderHasIt() {
        // Filed by hand, so the name doesn't depend on how file names are read.
        val assignments = inActor.associate { it.path.lowercase() to "Actor Name" }
        val data = OrganizerData(sets = listOf(VirtualSet("s1", "Folder name", folders = listOf(library.path))), assignments = assignments)

        val place = reviewPlace(ArtworkKeys.virtualFolder(WindowsVirtualNames.identity("Actor Name")), data, all)

        assertEquals(listOf("Virtual folders", "Folder name", "Actor Name"), place.crumbs)
        assertEquals(inActor.toSet(), place.videos.toSet())
    }

    @Test fun videosInSeveralFoldersSayHowManyMoreFolders() {
        val data = OrganizerData(own = listOf(OwnFolder("o1", "Folder name", folders = listOf(library.path))))

        val place = reviewPlace(ArtworkKeys.ownFolder("o1"), data, all)

        assertEquals("${actor.path} and 1 more folder", place.readsFrom)
    }

    @Test fun skipKeepsAFolderForLaterInThisSession() {
        val session = ReviewSession()
        val queue = listOf("a", "b", "c")
        assertEquals("a", session.current(queue))

        session.skip("a")
        assertEquals("b", session.current(queue))
        session.skip("b")
        session.skip("c")
        assertEquals("a", session.current(queue), "once every folder was skipped, the first skipped comes back")
        session.skip("a")
        assertEquals("b", session.current(queue))
    }

    @Test fun choosingMovesTheCountOnAndTheBarFills() {
        val session = ReviewSession()
        assertEquals("1 of 3 waiting", session.countText(listOf("a", "b", "c")))
        assertEquals(0f, session.progress(listOf("a", "b", "c")))

        session.finished("a")

        assertEquals("2 of 3 waiting", session.countText(listOf("b", "c")))
        assertEquals(1f / 3f, session.progress(listOf("b", "c")))
        assertEquals("b", session.current(listOf("b", "c")))
    }

    @Test fun skippingDoesNotMoveTheCount() {
        val session = ReviewSession()
        session.skip("a")
        assertEquals("1 of 3 waiting", session.countText(listOf("a", "b", "c")))
    }

    @get:Rule val compose = createComposeRule()

    private val root = Files.createTempDirectory("skywing-review")
    private val node = Preferences.userRoot().node("com/skywing/desktop/test-review-" + System.nanoTime())

    @AfterTest fun cleanUp() {
        node.removeNode()
        root.toFile().deleteRecursively()
    }

    // No preview photo, so the window fetches nothing; the tests never press Use this.
    private fun person(name: String) =
        PerformerCandidate("stashdb", "StashDB", name, name, null, "https://cdn.stashdb.org/$name.jpg", null)

    private val folderA = File(root.toFile(), "Folder A")
    private val folderB = File(root.toFile(), "Folder B")
    private var closed = 0

    /** The window's content with [waiting] drive folders waiting (A, with [peopleA], then B). */
    private fun seeded(
        waiting: Int,
        peopleA: List<PerformerCandidate> = listOf(person("Actor one"), person("Actor two")),
    ): Pair<ArtworkRepository, @Composable () -> Unit> {
        val art = ArtworkRepository(root, ArtworkPreferences(node))
        runBlocking {
            if (waiting >= 1) art.saveSuggestions(ArtworkKeys.originalFolder(folderA.path), peopleA)
            if (waiting >= 2) art.saveSuggestions(ArtworkKeys.originalFolder(folderB.path), listOf(person("Actor three")))
        }
        val library = LibraryModel(WindowsMediaIndex(root.resolve("media-index.bin"))).apply {
            all = listOf(video(folderA, "Video 1.mkv"), video(folderA, "Video 2.mkv"), video(folderB, "Video 3.mkv"))
        }
        val organizer = Organizer(FolderOrganizerStore(root.resolve("folders.bin")))
        return art to { ReviewSuggestionsWindow(art, PortraitLookup(art), organizer, library) { closed++ } }
    }

    /** The window with [waiting] drive folders waiting (A, then B). */
    private fun open(waiting: Int = 2): ArtworkRepository {
        val (art, content) = seeded(waiting)
        compose.setContent(content)
        compose.waitForIdle()
        return art
    }

    // The layout check (2026-11-30): in a 680 dp window the people had no room beside the frames, and at 1024 × 720
    // their Use this buttons were cut off at the bottom of the list.
    @OptIn(ExperimentalTestApi::class)
    @Test fun atEverySizeThePeopleShowWholeWithTheirButtons() {
        for ((w, h) in listOf(680 to 720, 1024 to 720, 1280 to 800, 1440 to 900)) {
            val (_, content) = seeded(1)
            runDesktopComposeUiTest(w, h) {
                setContent(content)
                waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Use this").fetchSemanticsNodes().isNotEmpty() }
                val list = onNode(hasScrollToIndexAction()).fetchSemanticsNode().boundsInWindow
                val buttons = onAllNodesWithText("Use this").fetchSemanticsNodes().map { it.boundsInWindow }
                assertEquals(2, buttons.size, "at $w × $h")
                buttons.forEach { b ->
                    assertTrue(b.bottom <= list.bottom + 0.5f, "at $w × $h the button is inside the list: $b, list $list")
                    assertTrue(b.width >= 100f, "at $w × $h the card is wide enough to read: ${b.width}")
                }
            }
        }
    }

    // The owner's picture review (2026-11-30): a person with a note ("Also in …") had a taller card, so its Use this
    // sat lower than its neighbours' in every theme.
    @OptIn(ExperimentalTestApi::class)
    @Test fun peopleInOneRowHaveTheirUseThisButtonsInLine() {
        val people = listOf(
            person("Actor one"),
            person("Actor two").copy(disambiguation = "Also in Folder name"),
            person("Actor three with a name long enough for two lines"),
            person("Actor four"),
        )
        for ((w, h) in listOf(1024 to 720, 1440 to 900)) {
            val (_, content) = seeded(1, people)
            runDesktopComposeUiTest(w, h) {
                setContent(content)
                waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Use this").fetchSemanticsNodes().isNotEmpty() }
                // A card the list hasn't placed yet (below the fold) reports an empty box.
                val buttons = onAllNodesWithText("Use this").fetchSemanticsNodes().map { it.boundsInWindow }.filter { it.width > 0f }
                val firstRow = buttons.filter { it.top < buttons.first().bottom }
                assertTrue(firstRow.size >= 2, "at $w × $h at least two people share the first row: $buttons")
                firstRow.forEach { b ->
                    assertEquals(firstRow.first().top, b.top, 0.5f, "at $w × $h every Use this in the row is in line: $firstRow")
                }
            }
        }
    }

    private fun waitFor(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun theWindowShowsWhereTheFolderIsAndWhoItMayBe() {
        open()
        waitFor("Files and drives › ${folderA.path}")

        compose.onNodeWithText("1 of 2 waiting").assertExists()
        compose.onNodeWithText("Reads from ${folderA.path} · 2 videos").assertExists()
        compose.onNodeWithText("Actor one").assertExists()
        compose.onNodeWithText("Actor two").assertExists()
        compose.onAllNodesWithText("Use this").assertCountEquals(2)
        compose.onNodeWithText("Nothing changes until you choose.").assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun sSkipsToTheNextFolderAndTheCountStays() {
        open()
        waitFor("Files and drives › ${folderA.path}")

        compose.onNodeWithText("Review matches").performKeyInput { pressKey(Key.S) }

        waitFor("Files and drives › ${folderB.path}")
        compose.onNodeWithText("Actor three").assertExists()
        compose.onNodeWithText("1 of 2 waiting").assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun escClosesTheWindow() {
        open()

        compose.onNodeWithText("Review matches").performKeyInput { pressKey(Key.Escape) }

        compose.waitForIdle()
        assertEquals(1, closed)
    }

    @Test fun noneOfTheseForgetsTheFolderAndMovesTheCountOn() {
        val art = open()
        waitFor("Files and drives › ${folderA.path}")

        compose.onNodeWithText("None of these").performClick()

        waitFor("2 of 2 waiting")
        waitFor("Files and drives › ${folderB.path}")
        assertTrue(art.suggestions(ArtworkKeys.originalFolder(folderA.path)).isEmpty())
    }

    @Test fun withOneFolderWaitingThereIsNothingToSkipTo() {
        open(waiting = 1)
        waitFor("Files and drives › ${folderA.path}")

        compose.onNode(hasText("Skip") and hasClickAction()).assertIsNotEnabled()
    }

    @Test fun withNothingLeftItSaysSo() {
        open(waiting = 0)

        compose.onNodeWithText("No suggestions left. New ones come with the next portrait lookup.").assertExists()
        compose.onAllNodesWithText("Use this").assertCountEquals(0)
    }

    @Test fun numberKeysUseThatPersonSSkipsAndEscCloses() {
        assertEquals(ReviewKey.Use(0), reviewKeyAction(Key.One, people = 4))
        assertEquals(ReviewKey.Use(3), reviewKeyAction(Key.NumPad4, people = 4))
        assertNull(reviewKeyAction(Key.Five, people = 4), "no fifth person")
        assertEquals(ReviewKey.Skip, reviewKeyAction(Key.S, people = 4))
        assertEquals(ReviewKey.Close, reviewKeyAction(Key.Escape, people = 4))
        assertNull(reviewKeyAction(Key.A, people = 4))
    }
}
