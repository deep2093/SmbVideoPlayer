package com.deepak.videolibrary

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.ReviewCandidate
import com.deepak.videolibrary.ui.ReviewRow
import com.deepak.videolibrary.ui.ReviewRows
import com.deepak.videolibrary.ui.ReviewSource
import com.deepak.videolibrary.ui.SearchAgainResult
import com.deepak.videolibrary.ui.ServerReviewDialog
import com.deepak.videolibrary.ui.VideoLibraryTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/** The attached review window (Phase 3B; the owner's device check, 2026-12-14): your file plays, the buttons line up. */
class ServerReviewDialogTest {
    @get:Rule val rule = createComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val services = ServiceLocator(app, "review-dialog-${UUID.randomUUID()}", SettingsStore(app))
    private val vm = ViewModelProvider(object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
    })[LibraryViewModel::class.java]

    private fun candidate(id: String, performers: List<String>) =
        ReviewCandidate(id, "Sample scene $id", "ThePornDB", studio = "Sample studio", performers = performers, date = "2026-01-01", method = "name")

    private fun source(row: ReviewRow, group: String = "scene") = object : ReviewSource {
        override val group = group
        override suspend fun page(cursor: String?) = ReviewRows(listOf(row), null)
        override suspend fun accept(row: ReviewRow, candidate: ReviewCandidate): String? = null
        override suspend fun reject(row: ReviewRow, candidate: ReviewCandidate): String? = null
        override suspend fun rejectAll(row: ReviewRow): String? = null
        override suspend fun searchAgain(row: ReviewRow, text: String) = SearchAgainResult("", emptyList())
    }

    /** A portrait or poster is about a folder: one of its videos comes first and plays (owner, 2026-12-15). */
    @Test fun aFolderRowPlaysAVideoFromThatFolder() {
        val video = runBlocking {
            val row = VideoEntity(
                relativePath = "Films/Alpha/One.mp4", name = "One.mp4", parentDir = "Films/Alpha", size = 100_000, modified = 1,
                groupKey = "Alpha", thumbStatus = "DONE", lastSeenSession = 1, addedAt = 1, serverId = "itm_2",
            )
            row.copy(id = services.db.dao().insertVideo(row))
        }
        val row = ReviewRow("rev_2", "portrait", "folder", "fld_1", "Alpha", null, listOf(candidate("a", emptyList())), updatedAt = 1)
        var played: VideoEntity? = null
        rule.setContent {
            VideoLibraryTheme {
                ServerReviewDialog(
                    vm, source(row, "portrait"), "Review suggestions", "Tap the right picture.",
                    onPreviewVideo = { played = it }, onDismiss = {}, folderVideo = { video },
                )
            }
        }
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Play video") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("A video from this folder").assertIsDisplayed()
        rule.onNodeWithText("Your file").assertDoesNotExist()
        val play = rule.onNodeWithText("Play video").fetchSemanticsNode().positionInRoot
        val use = rule.onNodeWithText("Use this").fetchSemanticsNode().positionInRoot
        assert(play.y < use.y || play.x < use.x) { "the video ($play) comes before the suggestion ($use)" }

        rule.onNodeWithText("Play video").performClick()
        rule.waitForIdle()
        assertEquals(video, played)
    }

    @Test fun yourFilePlaysAndTheButtonsLineUp() {
        val video = runBlocking {
            val row = VideoEntity(
                relativePath = "Films/Sample.mp4", name = "Sample.mp4", parentDir = "Films", size = 100_000, modified = 1,
                groupKey = "Sample", thumbStatus = "DONE", lastSeenSession = 1, addedAt = 1, serverId = "itm_1",
            )
            row.copy(id = services.db.dao().insertVideo(row))
        }
        val row = ReviewRow(
            "rev_1", "scene", "item", "itm_1", "Sample.mp4", video,
            listOf(
                candidate("a", emptyList()),
                candidate("b", listOf("Performer one", "Performer two", "Performer three", "Performer four", "Performer five")),
                candidate("c", listOf("Performer one")),
            ),
            updatedAt = 1,
        )
        var played: VideoEntity? = null
        rule.setContent {
            VideoLibraryTheme {
                ServerReviewDialog(vm, source(row), "Review scene matches", "Choose the right scene.", onPreviewVideo = { played = it }, onDismiss = {})
            }
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Use this").fetchSemanticsNodes().size == 3 }

        val tops = rule.onAllNodesWithText("Use this").fetchSemanticsNodes().map { it.positionInRoot.y }
        assertEquals("every Use this button is at the same height: $tops", 1, tops.distinct().size)
        val rejects = rule.onAllNodesWithText("Not this one").fetchSemanticsNodes().map { it.positionInRoot.y }
        assertEquals("every Not this one button is at the same height: $rejects", 1, rejects.distinct().size)
        // The owner missed "Reject all" (2026-12-14): a clear button at the top of the file, above the suggestions.
        rule.onNodeWithText("Reject all suggestions for this file").assertDoesNotExist()
        val rejectAll = rule.onNodeWithText("Reject all").fetchSemanticsNode().positionInRoot.y
        assert(rejectAll < tops.first()) { "Reject all ($rejectAll) sits above the suggestions (${tops.first()})" }

        // A picture of the window for the owner's check, when asked for (adb pull from the app's files).
        if (InstrumentationRegistry.getArguments().getString("reviewShot") == "true") {
            val image = rule.onNode(isDialog()).captureToImage().asAndroidBitmap()
            File(app.getExternalFilesDir(null), "review-window.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        rule.onNodeWithText("Play video").performClick()
        rule.waitForIdle()
        assertEquals(video, played)
    }
}
