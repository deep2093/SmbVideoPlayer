package com.deepak.videolibrary.server

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.artwork.ArtworkDatabase
import com.deepak.videolibrary.artwork.ArtworkMode
import com.deepak.videolibrary.artwork.ArtworkPreferences
import com.deepak.videolibrary.artwork.ArtworkRepository
import com.deepak.videolibrary.artwork.MoviePosterCache
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.metadata.SceneMetadataStore
import com.deepak.videolibrary.thumbs.CustomThumbs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** The device's artwork history, read from its own stores for the one-time import (Phase 3B, D-098). */
class LocalArtworkCollectorTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val id = "collector-test-${System.nanoTime()}"
    private lateinit var home: File
    private lateinit var files: ContextWrapper
    private lateinit var db: LibraryDatabase
    private lateinit var artDb: ArtworkDatabase
    private lateinit var repo: ArtworkRepository
    private lateinit var scenes: SceneMetadataStore
    private lateinit var posters: MoviePosterCache
    private lateinit var collector: LocalArtworkCollector

    @Before fun open() {
        home = File(target.cacheDir, id).apply { mkdirs() }
        files = object : ContextWrapper(target) {
            override fun getFilesDir(): File = home
        }
        db = Room.inMemoryDatabaseBuilder(target, LibraryDatabase::class.java).build()
        artDb = Room.inMemoryDatabaseBuilder(target, ArtworkDatabase::class.java).build()
        repo = ArtworkRepository(files, artDb, ArtworkPreferences(target, id))
        scenes = SceneMetadataStore(target, id)
        posters = MoviePosterCache(target, id)
        collector = LocalArtworkCollector(files, db, repo, scenes, posters, File(home, "import-stills"))
        CustomThumbs.dropIndexForTest()
    }

    @After fun close() {
        CustomThumbs.dropIndexForTest()
        db.close()
        artDb.close()
        scenes.close()
        target.deleteDatabase("scene-metadata-$id.db")
        target.getSharedPreferences("movie-posters-$id", Context.MODE_PRIVATE).edit().clear().commit()
        target.getSharedPreferences("artwork-settings-$id", Context.MODE_PRIVATE).edit().clear().commit()
        File(target.filesDir, "libraries-movie-posters/$id").deleteRecursively()
        home.deleteRecursively()
    }

    private fun bitmap() = Bitmap.createBitmap(64, 96, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }

    private suspend fun video(path: String): VideoEntity {
        val row = VideoEntity(
            relativePath = path, name = path.substringAfterLast('/'), parentDir = path.substringBeforeLast('/'), size = 10, modified = 1,
            groupKey = path, lastSeenSession = 1, addedAt = 1,
        )
        return row.copy(id = db.dao().insertVideo(row))
    }

    @Test fun nothingStoredGivesNoEntries() = runBlocking {
        video("Films/Set/a.mkv")
        assertTrue(collector.collect(emptyMap()).entries.isEmpty())
    }

    @Test fun collectsEveryKindWithItsFiles() = runBlocking {
        val film = video("Films/Set/a.mkv")
        db.serverDao().putFolder(ServerFolderEntity("fld_1", "Films/Set"))
        CustomThumbs.save(files, film.id, bitmap())
        repo.ensureLoaded()
        repo.saveImage("original:Films/Set", ArtworkMode.CUSTOM, bitmap(), manual = true)
        repo.setMode("own:3", ArtworkMode.NONE)
        scenes.save(film, "CONFIRMED", """{"provider":"stashbox_tpdb","method":"name","scene":{"id":"sc-1","title":"Sample scene"}}""")
        posters.save("original:Films/Set", bitmap(), "mv-1", "Sample movie")

        val local = collector.collect(mapOf("own:3" to "Mine"))
        val kinds = local.entries.map { it.kind }.toSet()
        assertEquals(setOf("frame", "cover", "mode", "sceneConfirmed", "moviePoster"), kinds)
        val frame = local.entries.single { it.kind == "frame" }
        assertEquals("Films/Set/a.mkv", frame.target.sharePath)
        assertEquals("Mine", local.entries.single { it.kind == "mode" }.target.name)
        for (picture in local.entries.flatMap { listOfNotNull(it.wide, it.tall, it.moving, it.frame) }) {
            assertNotNull("every picture can be read: $picture", local.picture(picture))
        }
    }

    // Final review I7: a generated Virtual subfolder shows its name's older "virtual:<name>" cover; it goes with that name.
    @Test fun anOlderVirtualCoverGoesWithItsName() = runBlocking {
        video("Films/Set/a.mkv")
        repo.ensureLoaded()
        repo.saveImage("virtual:Sample", ArtworkMode.CUSTOM, bitmap(), manual = true)
        val cover = collector.collect(mapOf("vset:s1:Sample" to "Sample")).entries.single { it.kind == "cover" }
        assertEquals("name", cover.target.ownerKind)
        assertEquals("Sample", cover.target.name)
    }
}

