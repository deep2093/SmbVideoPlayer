package com.deepak.videolibrary

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.artwork.ArtworkKeys
import com.deepak.videolibrary.artwork.ArtworkMode
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.thumbs.CustomThumbs
import com.deepak.videolibrary.ui.LibraryViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

/** The owner's device check (2026-12-14): a frame chosen for a video with a hand-chosen cover picture shows at once. */
class ChosenFrameTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val services = ServiceLocator(app, "chosen-frame-${UUID.randomUUID()}", SettingsStore(app))
    private val vm = ViewModelProvider(object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
    })[LibraryViewModel::class.java]

    private fun bitmap(color: Int) = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    @Test fun aChosenFrameReplacesAHandCover() = runBlocking {
        val row = VideoEntity(
            relativePath = "Films/Sample.mp4", name = "Sample.mp4", parentDir = "Films", size = 1, modified = 1,
            groupKey = "Sample", thumbStatus = "DONE", lastSeenSession = 1, addedAt = 1,
        )
        val video = row.copy(id = services.db.dao().insertVideo(row))
        val key = ArtworkKeys.video(video.id)
        services.artwork.ensureLoaded()
        services.artwork.saveImage(key, ArtworkMode.CUSTOM, bitmap(Color.RED), manual = true)
        vm.saveCustomThumbnail(video, bitmap(Color.BLUE))
        assertNull("the hand cover goes when a frame is chosen", services.artwork.row(key))
        assertEquals(CustomThumbs.fileFor(services.artworkContext, video.id), services.artwork.videoFile(video))
    }
}
