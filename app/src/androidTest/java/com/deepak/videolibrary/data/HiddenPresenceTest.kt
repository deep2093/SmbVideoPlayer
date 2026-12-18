package com.deepak.videolibrary.data

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.server.ServerFolderEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Whether a hide's file or folder is still in the library, judged the way the library's own filter judges it (D-134). */
class HiddenPresenceTest {
    private val key = "nas/share"
    private lateinit var db: LibraryDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, LibraryDatabase::class.java).build()
    }

    @After fun close() = db.close()

    private suspend fun video(path: String) = db.dao().insertVideo(
        VideoEntity(
            relativePath = path, name = path.substringAfterLast('/'), parentDir = path.substringBeforeLast('/', ""), size = 1,
            modified = 1, groupKey = "g", lastSeenSession = 0, addedAt = 1, serverId = null,
        ),
    )

    private suspend fun hide(kind: String, target: String) = db.libraryState().hide(HiddenItem(key, kind, target, target))

    private suspend fun presence() = db.libraryState().hiddenPresence(key).first()

    @Test fun presenceFollowsTheLibrarysOwnFilter() = runBlocking {
        video("Films/here.mkv")
        video("Films/Kept/a.mkv")
        db.serverDao().putFolder(ServerFolderEntity(id = "f1", appPath = "Films/Empty"))
        hide("FILE", "Films/here.mkv")
        hide("FILE", "Films/gone.mkv")
        hide("DIRECTORY", "Films/Kept")
        hide("DIRECTORY", "Films/Empty")
        hide("DIRECTORY", "Films/Old")
        hide("GROUP", "g")
        assertEquals(
            mapOf(
                "FILE:Films/here.mkv" to true,
                "FILE:Films/gone.mkv" to false,
                "DIRECTORY:Films/Kept" to true,
                "DIRECTORY:Films/Empty" to true,
                "DIRECTORY:Films/Old" to false,
                "GROUP:g" to true,
            ),
            presence().associate { "${it.item.kind}:${it.item.target}" to it.present },
        )
    }

    @Test fun aFolderWhoseNameOnlyBeginsTheSameHoldsNothing() = runBlocking {
        video("Films/Kept2/a.mkv")
        hide("DIRECTORY", "Films/Kept")
        assertEquals(false, presence().single().present)
    }

    @Test fun onlyThisLibrarysHidesAreListed() = runBlocking {
        video("Films/here.mkv")
        db.libraryState().hide(HiddenItem("other/share", "FILE", "Films/here.mkv", "x"))
        assertEquals(emptyList<HiddenPresence>(), presence())
    }
}
