package com.deepak.videolibrary

import android.app.Application
import android.content.ContentUris
import android.content.ContentValues
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.net.Uri
import android.provider.MediaStore
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.downloads.DownloadItem
import com.deepak.videolibrary.downloads.DownloadStore
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.ui.LibraryViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

/**
 * A film watched from the phone's own files on a plane goes on at home (Phase 4B, Task 8): a file SkyWing downloaded shares
 * the place of its film. A small real video (the test asset Sample-black-16px.mp4) in the phone's downloads; its record names
 * it by another address than the list does (`…/downloads/<n>`, `…/video/media/<n>`), but the number is the same.
 */
class DownloadedPlaceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val id = "downloaded-${UUID.randomUUID()}"
    private val film = "Films/One.mp4"
    /** 0.2 s of black, 16 by 16: Android 10 records a video's size only when it can read the file as a video (run 376). */
    private val video = instrumentation.context.assets.open("Sample-black-16px.mp4").use { it.readBytes() }
    private val fileSize = video.size.toLong()
    private val settings = SettingsStore(object : ContextWrapper(app) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = app.getSharedPreferences("$id-$name", mode)
    }).apply { save(SmbSettings(host = "127.0.0.1", share = "Sample")) }
    private val services = ServiceLocator(app, id, settings)
    private val store = ViewModelStore()
    private lateinit var vm: LibraryViewModel
    private lateinit var file: Uri
    private val number get() = ContentUris.parseId(file)
    private val listed get() = "content://media/external/video/media/$number"

    @Before fun aDownloadedFilm() {
        instrumentation.runOnMainSync { vm = LibraryViewModel(app, services).also { store.put("vm", it) } }
        file = app.contentResolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$id.mp4")
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        )!!
        app.contentResolver.openOutputStream(file)!!.use { it.write(video) }
        // Saved as the app saves a download (DownloadWorker): written while pending, then published.
        app.contentResolver.update(file, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        inThePhonesList()
        runBlocking {
            services.db.dao().insertVideo(
                VideoEntity(
                    relativePath = film, name = "One.mp4", parentDir = "Films", size = fileSize, modified = 1, groupKey = "g", lastSeenSession = 0,
                    addedAt = 1, serverId = "$id-1",
                ),
            )
        }
    }

    /** The phone fills in a new file's size a moment after it was written; the app's list of them shows it only then. */
    private fun inThePhonesList() = runBlocking {
        withTimeout(30_000) {
            while (app.contentResolver.query(Uri.parse(listed), arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)
                    ?.use { it.moveToFirst() && it.getLong(0) == fileSize } != true
            ) {
                delay(20)
            }
        }
    }

    @After fun forget() {
        runBlocking {
            val downloads = DownloadStore.dao(app)
            downloads.observeRecent().first().filter { id in it.name }.forEach { downloads.remove(it.id) }
        }
        app.contentResolver.delete(file, null, null)
        services.stopServer()
        services.serverAttachment.clear()
        closeAfterUse(vm, store, services)
        app.deleteSharedPreferences("$id-smb_settings")
    }

    private suspend fun record(uri: String = "content://media/external_primary/downloads/$number", size: Long = fileSize, library: String = id, status: String = DownloadItem.DONE) {
        DownloadStore.dao(app).insertAll(
            listOf(DownloadItem(libraryId = library, sourcePath = film, name = "$id.mp4", targetFolder = "", size = size, status = status, uri = uri)),
        )
    }

    private suspend fun row() = services.db.libraryState().progress(services.connectionKey, film)

    @Test fun theFilesPlaceIsTheFilms() = runBlocking {
        services.startServer()
        record()
        assertEquals(film, vm.placePath(listed))
        instrumentation.runOnMainSync {
            val keeper = vm.newPlaceKeeper()
            keeper.open(listed, 0)
            vm.keepPlace(keeper, listed, 60_000, 5_400_000, atOnce = false)
        }
        withTimeout(10_000) { while (row() == null) delay(20) }
        assertEquals(60_000L, row()!!.positionMs)
        assertTrue(row()!!.saveUnsent)
        assertEquals(60_000L, vm.resumeFor(listed)!!.positionMs)
        val phoneFile = VideoEntity(relativePath = listed, name = "$id.mp4", parentDir = "", size = fileSize, modified = 1, groupKey = "g", lastSeenSession = 0, addedAt = 1)
        assertEquals(60_000L, vm.placeBeforePlay(phoneFile)!!.positionMs)
        assertEquals("nothing is kept under the file's own address", listOf(film), services.db.libraryState().savedProgress(services.connectionKey).map { it.path })
    }

    @Test fun aLibraryFilmIsItself() = runBlocking {
        services.startServer()
        assertEquals(film, vm.placePath(film))
    }

    @Test fun anotherNumberThatEndsTheSameIsAnotherFile() = runBlocking {
        services.startServer()
        record(uri = "content://media/external_primary/downloads/1$number")
        assertNull(vm.placePath(listed))
    }

    /** Android may give a deleted file's number to another one. */
    @Test fun anotherSizeIsAnotherFile() = runBlocking {
        services.startServer()
        record(size = fileSize + 1)
        assertNull(vm.placePath(listed))
    }

    @Test fun anotherLibrarysDownloadIsNotThisFilm() = runBlocking {
        services.startServer()
        record(library = "another")
        assertNull(vm.placePath(listed))
    }

    @Test fun aDownloadThatDidNotFinishIsNotTheFilm() = runBlocking {
        services.startServer()
        record(status = DownloadItem.FAILED)
        assertNull(vm.placePath(listed))
    }

    @Test fun aFilmThatLeftTheLibraryKeepsNoPlace() = runBlocking {
        services.startServer()
        record()
        services.db.libraryState().deletePath(film)
        assertNull(vm.placePath(listed))
    }

    /** Rule 11: as today, a file on the phone keeps no place at all. */
    @Test fun notAttachedNothingIsKept() = runBlocking {
        record()
        assertNull(vm.placePath(listed))
        instrumentation.runOnMainSync {
            vm.keepPlace(vm.newPlaceKeeper(), listed, 60_000, 5_400_000, atOnce = true)
            vm.saveProgress(listed, 60_000, 5_400_000)
        }
        delay(500)
        assertEquals(emptyList<String>(), services.db.libraryState().savedProgress(services.connectionKey).map { it.path })
        assertNull(vm.resumeFor(listed))
    }
}
