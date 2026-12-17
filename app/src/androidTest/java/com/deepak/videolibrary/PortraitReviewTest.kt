package com.deepak.videolibrary

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.artwork.online.PerformerCandidate
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.ReviewPortraitsDialog
import com.deepak.videolibrary.ui.VideoLibraryTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/**
 * The portrait review on this device (owner, 2026-12-15): one of the folder's own videos comes first and plays, so you
 * can check the suggested person is the one in your videos before you confirm.
 */
class PortraitReviewTest {
    @get:Rule val rule = createComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val services = ServiceLocator(app, "portrait-review-${UUID.randomUUID()}", SettingsStore(app))
    private val vm = ViewModelProvider(object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
    })[LibraryViewModel::class.java]

    @Test fun aVideoFromTheFolderComesFirstAndPlays() {
        val video = runBlocking {
            val row = VideoEntity(
                relativePath = "Films/Alpha/One.mp4", name = "One.mp4", parentDir = "Films/Alpha", size = 100_000, modified = 1,
                groupKey = "Alpha", thumbStatus = "DONE", lastSeenSession = 1, addedAt = 1,
            )
            val saved = row.copy(id = services.db.dao().insertVideo(row))
            services.artwork.ensureLoaded()
            services.artwork.saveSuggestions(
                "original:Films/Alpha",
                listOf(PerformerCandidate("stashdb", "StashDB", "p1", "Sample Person", null, "https://example.invalid/a.jpg", "https://example.invalid/a.jpg")),
            )
            // A plain picture as the video's thumbnail, so the window shows what the real one does.
            com.deepak.videolibrary.thumbs.ThumbStore.thumbFile(services.artworkContext, saved.id).apply { parentFile?.mkdirs() }.outputStream().use { out ->
                Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF35507A.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            saved
        }
        var played: VideoEntity? = null
        rule.setContent {
            VideoLibraryTheme { ReviewPortraitsDialog(vm, onPreviewVideo = { played = it }, onDismiss = {}) }
        }
        val person = "Use Sample Person from StashDB"
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasText("Play video") and isEnabled()).fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithContentDescription(person).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("A video from this folder").assertIsDisplayed()

        // First: above the suggestions on a phone, to their left on a wide screen.
        val play = rule.onNodeWithText("Play video").fetchSemanticsNode().positionInRoot
        val suggestion = rule.onNodeWithContentDescription(person).fetchSemanticsNode().positionInRoot
        assert(play.y < suggestion.y || play.x < suggestion.x) { "the video ($play) comes before the suggestion ($suggestion)" }

        // A picture of the window for the owner's check, when asked for (adb pull from the app's files).
        if (InstrumentationRegistry.getArguments().getString("reviewShot") == "true") {
            val image = rule.onNode(isDialog()).captureToImage().asAndroidBitmap()
            File(app.getExternalFilesDir(null), "portrait-review-window.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        rule.onNodeWithText("Play video").performClick()
        rule.waitForIdle()
        assertEquals(video, played)
    }
}
