package com.deepak.videolibrary.server

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.artwork.ArtworkDatabase
import com.deepak.videolibrary.artwork.ArtworkMode
import com.deepak.videolibrary.artwork.ArtworkPreferences
import com.deepak.videolibrary.artwork.ArtworkRepository
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.thumbs.CustomThumbs
import com.deepak.videolibrary.thumbs.ThumbStore
import com.skywing.api.ArtworkChanges
import com.skywing.api.ArtworkEntry
import com.skywing.api.ArtworkPicture
import com.skywing.api.ReviewCounts
import com.skywing.client.skywing.PendingChoice
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** An attached library shows the server's pictures through the app's own read functions (Phase 3B, D-106). */
class ServerArtworkTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val id = "server-artwork-test-${System.nanoTime()}"
    private lateinit var home: File
    private lateinit var files: ContextWrapper
    private lateinit var db: LibraryDatabase
    private lateinit var artDb: ArtworkDatabase
    private lateinit var dir: File
    private lateinit var sink: RoomArtworkSink
    private lateinit var pending: RoomPendingChoices
    private var importDone = true
    private var changed = 0
    private lateinit var art: ServerArtwork

    @Before fun open() {
        home = File(target.cacheDir, id).apply { mkdirs() }
        files = object : ContextWrapper(target) {
            override fun getFilesDir(): File = home
        }
        db = Room.inMemoryDatabaseBuilder(target, LibraryDatabase::class.java).build()
        artDb = Room.inMemoryDatabaseBuilder(target, ArtworkDatabase::class.java).build()
        dir = File(home, "server-art").apply { mkdirs() }
        sink = RoomArtworkSink(db, {}, {})
        pending = RoomPendingChoices(db, File(dir, "pending").apply { mkdirs() })
        art = ServerArtwork(db, dir, importDone = { importDone }, onChanged = { changed++ })
        CustomThumbs.dropIndexForTest()
        ServerArtwork.testActive = art
    }

    @After fun close() {
        ServerArtwork.testActive = null
        ServerArtwork.testDetached = false
        CustomThumbs.dropIndexForTest()
        db.close()
        artDb.close()
        target.getSharedPreferences("artwork-settings-$id", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        home.deleteRecursively()
    }

    private fun test(block: suspend () -> Unit) = runBlocking { block() }

    private fun bitmap() = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }

    private suspend fun video(serverId: String?, name: String = "a.mkv"): Long = db.dao().insertVideo(
        VideoEntity(
            relativePath = "Films/$name", name = name, parentDir = "Films", size = 1, modified = 1, groupKey = name,
            thumbStatus = "DONE", lastSeenSession = 1, addedAt = 1, serverId = serverId,
        ),
    )

    private suspend fun feed(vararg entries: ArtworkEntry) =
        sink.applyPage(ArtworkChanges(entries.toList(), "c", false, ReviewCounts()), false)

    /** A picture of the server's, as the picture fetcher leaves it: the file and its row. */
    private suspend fun downloaded(kind: String, ownerId: String, slot: String, version: Long, tall: Boolean = false): File {
        val name = "$kind-$ownerId-$slot-$version" + if (tall) "_t.jpg" else ".jpg"
        val file = File(dir, name).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        db.serverArtDao().putFile(ServerArtFileEntity(kind, ownerId, slot, tall, version, name))
        return file
    }

    private fun picture(version: Long, choiceAt: Long = 0, hasTall: Boolean = false) =
        ArtworkPicture(version, hasTall = hasTall, source = if (choiceAt > 0) "frame" else "auto", locked = choiceAt > 0, choiceUpdatedAt = choiceAt)

    private fun repository(): ArtworkRepository = ArtworkRepository(files, artDb, ArtworkPreferences(target, id))

    @Test fun emptyServerSlotHidesTheLocalChoiceAfterImport() = test {
        val videoId = video("itm_1")
        CustomThumbs.save(files, videoId, bitmap())
        feed(ArtworkEntry("item", "itm_1", thumb = picture(2), changeSeq = 2))
        val thumb = downloaded("item", "itm_1", "thumb", 2)
        art.reload()
        assertNull(CustomThumbs.fileFor(files, videoId))
        assertEquals(thumb, ThumbStore.displayFile(files, videoId, "DONE"))
    }

    @Test fun aWaitingChoiceShowsOverTheServersEntry() = test {
        importDone = false
        val videoId = video("itm_1")
        feed(ArtworkEntry("item", "itm_1", frame = picture(3, choiceAt = 5), changeSeq = 3))
        downloaded("item", "itm_1", "frame", 3)
        val mine = File(dir, "pending/mine.jpg").apply { writeBytes(byteArrayOf(9)) }
        pending.put(PendingChoice("item", "itm_1", PendingChoice.FRAME, 10, frame = mine.toPath()))
        art.reload()
        assertEquals(mine, CustomThumbs.fileFor(files, videoId))
        importDone = true
        art.reload()
        assertEquals(mine, CustomThumbs.fileFor(files, videoId))
    }

    @Test fun aSentChoiceTheServerRefusedGivesWay() = test {
        val videoId = video("itm_1")
        val mine = File(dir, "pending/mine.jpg").apply { writeBytes(byteArrayOf(9)) }
        val choice = PendingChoice("item", "itm_1", PendingChoice.FRAME, 10, frame = mine.toPath())
        pending.put(choice)
        pending.removeIfSame(choice)
        feed(ArtworkEntry("item", "itm_1", frame = picture(4, choiceAt = 20), changeSeq = 4))
        val theirs = downloaded("item", "itm_1", "frame", 4)
        art.reload()
        assertEquals(theirs, CustomThumbs.fileFor(files, videoId))
    }

    @Test fun targetsTheServerDoesNotKnowUseLocalStores() = test {
        val videoId = video(null)
        val own = CustomThumbs.save(files, videoId, bitmap())
        art.reload()
        assertEquals(SlotAnswer.UseLocal, art.frame(videoId))
        assertEquals(own, CustomThumbs.fileFor(files, videoId))
        assertEquals(own, ThumbStore.displayFile(files, videoId, "DONE"))
    }

    @Test fun localThumbShowsUntilTheServerCopyArrives() = test {
        val videoId = video("itm_1")
        val local = ThumbStore.thumbFile(files, videoId).apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(7)) }
        feed(ArtworkEntry("item", "itm_1", thumb = picture(2), changeSeq = 2))
        art.reload()
        assertEquals(local, ThumbStore.displayFile(files, videoId, "DONE"))
        val server = downloaded("item", "itm_1", "thumb", 2)
        art.reload()
        assertEquals(server, ThumbStore.displayFile(files, videoId, "DONE"))
        assertEquals(server, ThumbStore.coverSourceFile(files, videoId))
    }

    @Test fun aNameCoversEveryAppFolderOfThatName() = test {
        db.serverArtDao().putName(ServerNameEntity("virtual:Sample group", "nam_1", "virtual"))
        db.serverArtDao().putName(ServerNameEntity("vset:set1:Sample group", "nam_1", "virtual"))
        feed(ArtworkEntry("name", "nam_1", cover = picture(6, choiceAt = 3, hasTall = true), mode = "custom", coverUpdatedAt = 3, changeSeq = 6))
        val wide = downloaded("name", "nam_1", "cover", 6)
        val tall = downloaded("name", "nam_1", "cover", 6, tall = true)
        art.reload()
        val expected = SlotAnswer.Picture(wide, tall, false, null)
        assertEquals(expected, art.folderCover("virtual:Sample group"))
        assertEquals(expected, art.folderCover("vset:set1:Sample group"))
        val repo = repository()
        repo.ensureLoaded()
        val row = repo.row("virtual:Sample group")!!
        assertEquals(ArtworkMode.CUSTOM, row.mode)
        assertTrue(row.manual)
        assertEquals(wide, repo.imageFile(row.imageName))
        assertEquals(row, repo.effectiveRow("vset:set1:Sample group")?.copy(key = row.key))
    }

    @Test fun serverPictureNamesResolveThroughImageFile() = test {
        feed(ArtworkEntry("folder", "fld_1", cover = picture(2, choiceAt = 1), mode = "custom", coverUpdatedAt = 1, changeSeq = 2))
        db.serverDao().putFolder(ServerFolderEntity("fld_1", "Films/Set"))
        val wide = downloaded("folder", "fld_1", "cover", 2)
        art.reload()
        val repo = repository()
        repo.ensureLoaded()
        assertEquals(wide, repo.imageFile("srv:${wide.name}"))
        assertEquals(wide, repo.imageFile(repo.row("original:Films/Set")!!.imageName))
        assertNull(repo.imageFile("srv:../outside.jpg"))
    }

    /** The review plays a video from the folder a server row is about: the row's owner leads back to the app's folders. */
    @Test fun anOwnerLeadsBackToItsAppFolders() = test {
        db.serverDao().putFolder(ServerFolderEntity("fld_1", "Films/Set"))
        db.serverArtDao().putName(ServerNameEntity("virtual:Sample group", "nam_1", "virtual"))
        db.serverArtDao().putName(ServerNameEntity("vset:set1:Sample group", "nam_1", "virtual"))
        art.reload()
        assertEquals(listOf("original:Films/Set"), art.appKeysOf(ServerOwner("folder", "fld_1")))
        assertEquals(setOf("virtual:Sample group", "vset:set1:Sample group"), art.appKeysOf(ServerOwner("name", "nam_1")).toSet())
        assertEquals(emptyList<String>(), art.appKeysOf(ServerOwner("folder", "fld_9")))
    }

    @Test fun aModeWithoutPictureIsTheFolderCoverMode() = test {
        db.serverDao().putFolder(ServerFolderEntity("fld_1", "Films/Set"))
        feed(ArtworkEntry("folder", "fld_1", mode = "collage", coverUpdatedAt = 1, changeSeq = 2))
        art.reload()
        val repo = repository()
        repo.ensureLoaded()
        assertEquals(ArtworkMode.COLLAGE, repo.row("original:Films/Set")!!.mode)
    }

    @Test fun aChangedReloadRedrawsCards() = test {
        video("itm_1")
        art.reload()
        val before = art.revision.value
        val calls = changed
        art.reload()
        assertEquals("nothing changed: no redraw", before, art.revision.value)
        assertEquals(calls, changed)
        feed(ArtworkEntry("item", "itm_1", thumb = picture(2), changeSeq = 2))
        downloaded("item", "itm_1", "thumb", 2)
        art.reload()
        assertNotEquals(before, art.revision.value)
        assertEquals(calls + 1, changed)
    }

    @Test fun notAttachedNeverAsks() = test {
        ServerArtwork.testActive = null
        // A device whose own library is attached must not answer for this one (it did on the owner's phone).
        val device = com.deepak.videolibrary.ServiceLocator.get(target)
        val startedHere = device.server == null
        if (startedHere) device.startServer()
        try {
            ServerArtwork.testDetached = true
            notAttached()
        } finally {
            if (startedHere) device.stopServer()
        }
    }

    private suspend fun notAttached() {
        val videoId = video("itm_1")
        val own = CustomThumbs.save(files, videoId, bitmap())
        feed(ArtworkEntry("item", "itm_1", thumb = picture(2), changeSeq = 2))
        downloaded("item", "itm_1", "thumb", 2)
        art.reload()
        assertNull(ServerArtwork.active())
        assertEquals(own, ThumbStore.displayFile(files, videoId, "DONE"))
        assertNull(repository().imageFile("srv:item-itm_1-thumb-2.jpg"))
    }

    // Final review C2: a performer chosen by hand lands in the server's portrait slot, locked; it is the folder's hand cover.
    @Test fun aChosenPortraitShowsAsTheFoldersCover() = test {
        db.serverArtDao().putName(ServerNameEntity("own:3", "nam_2", "custom"))
        feed(ArtworkEntry("name", "nam_2", portrait = picture(4, choiceAt = 9), mode = "portrait", coverUpdatedAt = 9, changeSeq = 4))
        val chosen = downloaded("name", "nam_2", "portrait", 4)
        art.reload()
        val row = art.rowFor("own:3") { null }!!
        assertEquals(ArtworkMode.PORTRAIT, row.mode)
        assertTrue("a chosen portrait is a hand cover", row.manual)
        assertEquals(chosen, art.fileOf(row.imageName!!))
        feed(ArtworkEntry("name", "nam_2", portrait = picture(5), changeSeq = 5))
        downloaded("name", "nam_2", "portrait", 5)
        art.reload()
        assertEquals("an automatic portrait stays automatic", false, art.rowFor("own:3") { null }!!.manual)
    }
}

