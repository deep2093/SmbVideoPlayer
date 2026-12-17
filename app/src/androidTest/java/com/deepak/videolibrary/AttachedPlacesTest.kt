package com.deepak.videolibrary

import android.app.Application
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.PlaybackStateEntity
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.ui.LibraryViewModel
import com.skywing.client.skywing.ImportSummary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** What the app keeps of a film's place with and without a server (Phase 4B, rules 9 and 11). Nothing answers here. */
class AttachedPlacesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val id = "places-${UUID.randomUUID()}"
    private val film = "Films/One.mp4"
    private val settings = SettingsStore(object : ContextWrapper(app) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = app.getSharedPreferences("$id-$name", mode)
    }).apply { save(SmbSettings(host = "127.0.0.1", share = "Sample")) }
    private val services = ServiceLocator(app, id, settings)
    private val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    private val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
    })[LibraryViewModel::class.java]
    private val key get() = services.connectionKey

    @After fun forget() {
        services.stopServer()
        services.serverAttachment.clear()
        instrumentation.runOnMainSync { owner.viewModelStore.clear() }
        services.db.close()
        app.deleteSharedPreferences("$id-smb_settings")
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private suspend fun row(path: String = film) = services.db.libraryState().progress(key, path)
    private suspend fun had(row: PlaybackStateEntity) = services.db.libraryState().putProgress(row)

    private suspend fun rowWhen(what: (PlaybackStateEntity?) -> Boolean): PlaybackStateEntity? = withTimeout(10_000) {
        while (!what(row())) delay(20)
        row()
    }

    /** Long enough for a write that should not come. */
    private suspend fun settled() = delay(500)

    @Test fun attachedAnOpenedFilmStaysOutOfContinueWatchingUntilItMoves() = runBlocking {
        services.startServer()
        had(PlaybackStateEntity(key, film, 90_000, 5_400_000, hidden = true, updatedAt = 5))
        onMain { vm.hideContinue(film, false) }
        settled()
        assertTrue("opened and closed again", row()!!.hidden)
        onMain { vm.saveProgress(film, 95_000, 5_400_000) }
        val saved = rowWhen { it?.positionMs == 95_000L }!!
        assertFalse("watched on", saved.hidden)
        assertTrue(saved.saveUnsent)
    }

    @Test fun attachedSavesRemovalsAndStartingOverAreQueued() = runBlocking {
        services.startServer()
        onMain { vm.saveProgress(film, 90_000, 5_400_000) }
        assertTrue(rowWhen { it?.positionMs == 90_000L }!!.saveUnsent)
        onMain { vm.hideContinue(film) }
        assertTrue(rowWhen { it?.hidden == true }!!.removalUnsent)
        var played = false
        onMain { vm.playFromStart(film) { played = true } }
        val over = rowWhen { it?.positionMs == 0L }!!
        assertTrue(over.saveUnsent)
        assertEquals(5_400_000L, over.durationMs)
        withTimeout(10_000) { while (!played) delay(20) }
    }

    /** Closing the app's window ends the view model; the last save must not go with it. */
    @Test fun attachedTheLastSaveOutlivesTheScreen() = runBlocking {
        services.startServer()
        // The database is busy while the window closes, so the save has not been written yet.
        val busy = CompletableDeferred<Unit>()
        val closed = CompletableDeferred<Unit>()
        launch(Dispatchers.IO) { services.db.withTransaction { busy.complete(Unit); closed.await() } }
        busy.await()
        onMain {
            vm.saveProgress(film, 90_000, 5_400_000)
            owner.viewModelStore.clear()
        }
        settled()
        closed.complete(Unit)
        assertEquals(90_000L, rowWhen { it != null }!!.positionMs)
    }

    @Test fun theLastTenSecondsCountAsTheBeginning() = runBlocking {
        services.startServer()
        onMain { vm.saveProgress(film, 5_395_000, 5_400_000) }
        assertEquals(0L, rowWhen { it != null }!!.positionMs)
    }

    /** Rule 11: without a server everything is as before, and nothing waits for one. */
    @Test fun notAttachedNothingChanges() = runBlocking {
        had(PlaybackStateEntity(key, film, 90_000, 5_400_000, hidden = true, updatedAt = 5))
        onMain { vm.hideContinue(film, false) }
        assertEquals(PlaybackStateEntity(key, film, 90_000, 5_400_000, hidden = false, updatedAt = 5), rowWhen { it?.hidden == false })
        onMain { vm.saveProgress(film, 95_000, 5_400_000) }
        val saved = rowWhen { it?.positionMs == 95_000L }!!
        assertFalse(saved.saveUnsent)
        onMain { vm.hideContinue(film) }
        val removed = rowWhen { it?.hidden == true }!!
        assertEquals(0L, removed.removedAt)
        assertFalse(removed.removalUnsent)
        onMain { vm.clearResume(film) }
        assertFalse(rowWhen { it?.positionMs == 0L }!!.saveUnsent)
    }

    @Test fun theFirstSyncsNoticeShowsOnce() = runBlocking {
        services.serverAttachment.noteHistorySent(ImportSummary(214, 0, 0, emptyList()))
        withTimeout(10_000) { while (vm.notice == null) delay(20) }
        assertEquals("Your watch history is on the server: 214 films.", vm.notice)
        assertEquals(null, services.serverAttachment.historyNotice.value)
    }

    /** Sent by the sync job while the app was closed. */
    @Test fun aNoticeFromBeforeTheAppOpenedShows() = runBlocking {
        onMain { owner.viewModelStore.clear() }
        services.serverAttachment.noteHistorySent(ImportSummary(1, 0, 0, emptyList()))
        lateinit var opened: LibraryViewModel
        onMain {
            opened = LibraryViewModel(app, services)
            owner.viewModelStore.put("opened", opened)
        }
        withTimeout(10_000) { while (opened.notice == null) delay(20) }
        assertEquals("Your watch history is on the server: 1 film.", opened.notice)
    }

    // What a player says (Task 6).

    /** Rule 1, Review Focus 1: the other device's place came meanwhile; closing the paused film here changes nothing. */
    @Test fun attachedClosingAPausedFilmChangesNothing() = runBlocking {
        services.startServer()
        val before = PlaybackStateEntity(key, film, 2_700_000, 5_400_000, hidden = true, updatedAt = 5)
        had(before)
        onMain {
            val keeper = vm.newPlaceKeeper()
            keeper.open(film, 1_200_000)
            repeat(3) { vm.keepPlace(keeper, film, 1_200_000, 5_400_000, atOnce = true) }
            vm.leftPlayer()
        }
        settled()
        assertEquals(before, row())
    }

    @Test fun attachedAFilmThatMovedIsKeptAndWaits() = runBlocking {
        services.startServer()
        onMain {
            val keeper = vm.newPlaceKeeper()
            keeper.open(film, 1_200_000)
            vm.keepPlace(keeper, film, 1_200_400, 5_400_000, atOnce = false)
            vm.keepPlace(keeper, film, 1_205_400, 5_400_000, atOnce = false)
        }
        assertTrue(rowWhen { it?.positionMs == 1_205_400L }!!.saveUnsent)
    }

    /** Review Focus 4: the end of a film is its beginning, on every device. */
    @Test fun attachedAFilmWatchedToItsEndStartsOver() = runBlocking {
        services.startServer()
        onMain {
            val keeper = vm.newPlaceKeeper()
            keeper.open(film, 5_382_000)
            vm.keepPlace(keeper, film, 5_387_000, 5_400_000, atOnce = false)
            vm.keepPlace(keeper, film, 5_392_000, 5_400_000, atOnce = false)
            vm.keepPlace(keeper, film, 5_400_000, 5_400_000, atOnce = true)
        }
        val end = rowWhen { it?.positionMs == 0L && it.durationMs > 0 }!!
        assertTrue(end.saveUnsent)
    }

    /** Rule 11. */
    @Test fun notAttachedEveryReportIsKept() = runBlocking {
        onMain {
            val keeper = vm.newPlaceKeeper()
            vm.keepPlace(keeper, film, 1_200_000, 5_400_000, atOnce = true)
        }
        val saved = rowWhen { it?.positionMs == 1_200_000L }!!
        assertFalse(saved.saveUnsent)
        assertEquals(1_200_000L, vm.placeBeforePlay(video())!!.positionMs)
    }

    private fun video(path: String = film) = VideoEntity(
        relativePath = path, name = path.substringAfterLast('/'), parentDir = path.substringBeforeLast('/', ""), size = 700, modified = 1,
        groupKey = "g", lastSeenSession = 0, addedAt = 1, serverId = "i1",
    )
}
