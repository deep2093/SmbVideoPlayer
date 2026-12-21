package com.deepak.videolibrary.server

import android.os.SystemClock
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.data.PlaybackStateEntity
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.scan.GroupingRule
import com.skywing.api.ProgressChanges
import com.skywing.api.ProgressEntry
import com.skywing.client.connect.Address
import com.skywing.client.connect.ApiResult
import com.skywing.client.connect.ConnectionState
import com.skywing.client.skywing.ImportSummary
import com.skywing.client.skywing.PathMapping
import com.skywing.client.skywing.ProgressSyncResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Watch progress of an attached library: what is sent when, and the look before a film starts (Phase 4B). */
class ServerProgressTest {
    private val key = "nas/share"
    private val film = "USB/Films/one.mkv"
    private val home = ConnectionState.Server(Address.HOME, serverTooOld = false)
    private val scope = ServerScope(PathMapping("USB", ""), listOf("USB"), GroupingRule.COMMA_OR_HYPHEN)
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: LibraryDatabase
    private lateinit var progress: ServerProgress

    private var now = 1_000L
    private var state: ConnectionState? = home
    private var beforePlay: suspend () -> ConnectionState? = { state }
    private var check: suspend () -> ConnectionState = { home }
    private var closing = false
    private val synced = ProgressSyncResult.Synced(sent = 0, changed = 0, imported = null)
    private var sync: suspend () -> ProgressSyncResult = { synced }
    private var pull: suspend () -> ProgressSyncResult = { synced }
    @Volatile private var syncs = 0
    @Volatile private var fallbacks = 0
    private val pulls = mutableListOf<Pair<String, Address>>()
    private val lookTimes = mutableListOf<Long>()
    private val history = mutableListOf<ImportSummary>()

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, LibraryDatabase::class.java).build()
        progress = ServerProgress(
            ProgressWriter(db, key) { now },
            RoomProgress(db, { scope }, key),
            background,
            calls = {
                object : ProgressCalls {
                    override suspend fun sync(): ProgressSyncResult { syncs++; return this@ServerProgressTest.sync() }
                    override suspend fun pull(itemId: String, via: Address): ProgressSyncResult { pulls += itemId to via; return this@ServerProgressTest.pull() }
                }
            },
            server = { state },
            beforePlay = { beforePlay() },
            firstCheck = { check() },
            closing = { closing },
            fallback = { fallbacks++ },
            clock = { now },
            uptime = SystemClock::elapsedRealtime,
            lookTook = { lookTimes += it },
            onHistorySent = { history += it },
        )
        runBlocking {
            db.dao().insertVideo(
                VideoEntity(
                    relativePath = film, name = "one.mkv", parentDir = "USB/Films", size = 700, modified = 1, groupKey = "g",
                    lastSeenSession = 0, addedAt = 1, serverId = "i1",
                ),
            )
        }
    }

    @After fun close() {
        background.cancel()
        db.close()
    }

    private suspend fun firstSyncDone() {
        progress.rows.cursor()
        progress.rows.applyPage(ProgressChanges(emptyList(), "e:1", hasMore = false))
    }

    private suspend fun row() = db.libraryState().progress(key, film)
    private suspend fun until(what: () -> Boolean) = withTimeout(5_000) { while (!what()) delay(10) }

    // Sending.

    @Test fun aRemovalAndStartingOverAreSentAtOnce() = runBlocking {
        firstSyncDone()
        sync = { for (write in progress.rows.all()) progress.rows.removeIfSame(write); synced }
        progress.remove(film)
        until { syncs == 1 }
        assertTrue(row()!!.hidden)
        progress.startOver(film)
        until { syncs == 2 }
        delay(200)
        assertEquals("one send each", 2, syncs)
        assertEquals(0, fallbacks)
    }

    /** The first sync belongs to the sync job, after the library: the server must know the films first. */
    @Test fun beforeTheFirstSyncTheJobIsAsked() = runBlocking {
        progress.remove(film)
        until { fallbacks == 1 }
        assertEquals(0, syncs)
    }

    /** Rule 13: a write the server could not take is still there after a sync that went well. */
    @Test fun whatTheServerCouldNotTakeIsLeftToTheJob() = runBlocking {
        firstSyncDone()
        now = 2_000
        progress.writer.save(film, 90_000, 5_400_000)
        now = 3_000
        progress.sender.atOnce()
        until { fallbacks == 1 }
        assertEquals(1, syncs)
    }

    @Test fun aSaveMadeDuringTheSendIsNoReasonForTheJob() = runBlocking {
        firstSyncDone()
        sync = { now = 4_000; progress.writer.save(film, 90_000, 5_400_000); synced }
        now = 3_000
        progress.sender.atOnce()
        until { syncs == 1 }
        delay(200)
        assertEquals(0, fallbacks)
    }

    @Test fun whileLeavingTheServerNothingMoreIsSent() = runBlocking {
        firstSyncDone()
        closing = true
        progress.sender.atOnce()
        delay(200)
        assertEquals(0, syncs)
        assertEquals(0, fallbacks)
    }

    /** "Stop using" right after a restore, before the job's first sync: the places that wait still go, once. */
    @Test fun leavingSendsWhatWaitsAlsoBeforeTheFirstSync() = runBlocking {
        progress.writer.save(film, 90_000, 5_400_000)
        progress.flush()
        assertEquals(1, syncs)
    }

    @Test fun leavingBeforeTheFirstSyncWithNothingWaitingSendsNothing() = runBlocking {
        progress.flush()
        assertEquals(0, syncs)
    }

    /** A table that refuses a page is a failed sync, not the end of the whole job. */
    @Test fun aSyncThatThrowsIsAFailedOne() = runBlocking {
        sync = { throw IllegalStateException("Films/one.mkv") }
        assertTrue(progress.sync() is ProgressSyncResult.Failed)
    }

    @Test fun theFirstSyncSaysWhatItSent() = runBlocking {
        val sent = ImportSummary(applied = 214, skippedOlder = 0, unmatched = 0, unmatchedSample = emptyList())
        sync = { ProgressSyncResult.Synced(sent = 0, changed = 214, imported = sent) }
        progress.sync()
        sync = { synced }
        progress.sync()
        assertEquals(listOf(sent), history)
    }

    // The look before a film starts.

    private fun tookMs(block: suspend () -> Unit): Long {
        val began = SystemClock.elapsedRealtime()
        runBlocking { block() }
        return SystemClock.elapsedRealtime() - began
    }

    /** Review Focus 3. */
    @Test fun aServerThatNeverAnswersHoldsTheFilmUpAMomentOnly() {
        pull = { awaitCancellation() }
        val took = tookMs { progress.look("i1") }
        assertTrue("took $took ms", took in 1_400..2_000)
        assertEquals(1, lookTimes.size)
    }

    /** A connection that stalls in the middle of a reply: a blocking read does not end when it is cancelled. */
    @Test fun aReplyThatStallsHoldsTheFilmUpAMomentOnly() {
        pull = { withContext(Dispatchers.IO) { Thread.sleep(4_000) }; synced }
        val took = tookMs { progress.look("i1") }
        assertTrue("took $took ms", took in 1_400..2_000)
    }

    /**
     * Away from home every sync asks the home address first, for 1.5 s a call, and the kit lets one call through at a time.
     * The app opens, syncs, and the film is tapped: the other device's place must still be there when it starts.
     */
    @Test fun aSyncUnderWayMakesWayForTheLook() = runBlocking {
        firstSyncDone()
        db.libraryState().putProgress(PlaybackStateEntity(key, film, 90_000, 5_400_000, updatedAt = 5))
        val kit = Mutex()
        var wait = 10_000L
        sync = { kit.withLock { delay(wait); synced } }
        pull = {
            kit.withLock {
                progress.rows.applyPage(
                    ProgressChanges(listOf(ProgressEntry("i1", "Films/one.mkv", 1_200_000, 5_400_000, 9, removed = false, changeSeq = 2)), "e:2", hasMore = false),
                )
                synced
            }
        }
        var result: ProgressSyncResult? = null
        val job = background.launch { result = progress.sync() }
        until { syncs == 1 }
        wait = 0
        val took = tookMs { progress.look("i1") }
        assertTrue("took $took ms", took < 1_000)
        assertEquals(1_200_000L, row()!!.positionMs)
        withTimeout(5_000) { job.join() }
        assertEquals("the sync started again after the look", 2, syncs)
        assertEquals(synced, result)
    }

    @Test fun noSyncStartsWhileAFilmIsAboutToStart() = runBlocking {
        firstSyncDone()
        pull = { delay(600); synced }
        val look = background.launch { progress.look("i1") }
        until { pulls.size == 1 }
        progress.sender.atOnce()
        delay(300)
        assertEquals(0, syncs)
        look.join()
        until { syncs == 1 }
        assertEquals(0, fallbacks)
    }

    /** The player is closed while it still asks. */
    @Test fun aLookThatIsGivenUpLetsTheSyncGoOn() = runBlocking {
        firstSyncDone()
        pull = { awaitCancellation() }
        val look = background.launch { progress.look("i1") }
        until { pulls.size == 1 }
        look.cancel()
        assertEquals(synced, withTimeout(1_000) { progress.sync() })
    }

    /** Opened again hours later and away from home: the last state still says "home". */
    @Test fun anOldStateIsCheckedBeforeTheLook() = runBlocking {
        beforePlay = { ConnectionState.Server(Address.OUTSIDE, serverTooOld = false) }
        progress.look("i1")
        assertEquals(listOf("i1" to Address.OUTSIDE), pulls)
    }

    @Test fun theLookGoesToTheAddressInUse() = runBlocking {
        state = ConnectionState.Server(Address.OUTSIDE, serverTooOld = false)
        progress.look("i1")
        assertEquals(listOf("i1" to Address.OUTSIDE), pulls)
    }

    /** Pick up the tablet, open the app, tap the film: the first check is still out. */
    @Test fun rightAfterTheAppOpenedTheLookWaitsForTheFirstCheck() = runBlocking {
        state = null
        check = { delay(1_000); home }
        progress.look("i1")
        assertEquals(listOf("i1" to Address.HOME), pulls)
    }

    @Test fun aFirstCheckThatNeverEndsHoldsTheFilmUpThreeSecondsAtMost() {
        state = null
        check = { awaitCancellation() }
        val took = tookMs { progress.look("i1") }
        assertTrue("took $took ms", took in 2_900..3_500)
        assertEquals(0, pulls.size)
    }

    @Test fun withoutAUsableServerThereIsNoLook() = runBlocking {
        for (other in listOf(ConnectionState.Fallback, ConnectionState.Offline)) {
            state = other
            progress.look("i1")
            state = null
            check = { other }
            progress.look("i1")
        }
        assertEquals(0, pulls.size)
    }

    /** A server older than the kit still has the places (D-149). */
    @Test fun anOlderServerIsLookedAtToo() = runBlocking {
        state = ConnectionState.Server(Address.HOME, serverTooOld = true)
        progress.look("i1")
        assertEquals(listOf("i1" to Address.HOME), pulls)
    }

    @Test fun aLookThatFailsLeavesTheLocalPlace() = runBlocking {
        db.libraryState().putProgress(PlaybackStateEntity(key, film, 90_000, 5_400_000, updatedAt = 5))
        pull = { throw IllegalStateException() }
        progress.look("i1")
        pull = { ProgressSyncResult.Failed(ApiResult.Unreachable) }
        progress.look("i1")
        assertEquals(90_000L, row()!!.positionMs)
    }

    @Test fun aNewerPlaceIsThereWhenTheFilmStarts() = runBlocking {
        firstSyncDone()
        db.libraryState().putProgress(PlaybackStateEntity(key, film, 90_000, 5_400_000, updatedAt = 5))
        pull = {
            progress.rows.applyPage(
                ProgressChanges(listOf(ProgressEntry("i1", "Films/one.mkv", 1_200_000, 5_400_000, 9, removed = false, changeSeq = 2)), "e:2", hasMore = false),
            )
            synced
        }
        progress.look("i1")
        assertEquals(1_200_000L, row()!!.positionMs)
    }
}
