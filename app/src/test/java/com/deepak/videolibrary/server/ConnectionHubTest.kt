package com.deepak.videolibrary.server

import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.coroutineContext

/** The connection hub around the kit's ConnectionWatch (D-083), with a fake watch and clock. */
class ConnectionHubTest {
    private val home = ConnectionState.Server(Address.HOME, serverTooOld = false)
    private val state = MutableStateFlow<ConnectionState?>(null)
    private var next: ConnectionState = ConnectionState.Fallback
    private var checks = 0
    private var reports = 0
    private var timedActive = false
    private var servers = 0
    private var now = 0L
    /** The check gets no answer (the network hangs) until cancelled. */
    private var hang = false

    private fun hubTest(block: suspend (ConnectionHub) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val hub = ConnectionHub(
            check = { checks++; if (hang) awaitCancellation(); state.value = next; next },
            report = { reports++ },
            runTimed = {
                timedActive = true
                try { awaitCancellation() } finally { timedActive = false }
            },
            watchState = state,
            scope = scope,
            now = { now },
            onServer = { servers++ },
            nextPull = { minutes.receive() },
        )
        settle()
        try { block(hub) } finally { scope.cancel() }
    }

    private suspend fun settle() = repeat(5) { yield() }

    /** Each value wakes the hub's pull loop once, as a minute passing would. */
    private val minutes = Channel<Unit>(Channel.UNLIMITED)

    private suspend fun minutePassed() {
        minutes.send(Unit)
        settle()
    }

    /** One check the hub ran now, leaving [result] as the state. */
    private suspend fun checkedAt(hub: ConnectionHub, result: ConnectionState, at: Long) {
        now = at
        next = result
        hub.onNetworkChanged()
        settle()
    }

    @Test fun foregroundStartsTimedChecks() = hubTest { hub ->
        hub.onForeground()
        settle()
        assertTrue(timedActive)
        assertEquals(1, checks)
    }

    @Test fun backgroundStopsThem() = hubTest { hub ->
        hub.onForeground()
        settle()
        hub.onBackground()
        settle()
        assertFalse(timedActive)
    }

    @Test fun beforePlayReusesAFreshServerState() = hubTest { hub ->
        checkedAt(hub, home, at = 0)
        assertEquals(1, checks)
        now = 10_000
        assertEquals(home, hub.beforePlay())
        settle()
        assertEquals(1, checks)
        now = 40_000
        assertEquals(home, hub.beforePlay())
        // Awaited: the check ran before the play's answer.
        assertEquals(2, checks)
    }

    @Test fun beforePlayNeverWaitsWhenNotOnTheServer() = hubTest { hub ->
        assertNull(hub.beforePlay())
        assertEquals(0, checks)
        settle()
        assertEquals(1, checks)
        for (away in listOf(ConnectionState.Fallback, ConnectionState.Offline)) {
            checkedAt(hub, away, at = 0)
            val before = checks
            now = 100_000
            next = home
            assertEquals(away, hub.beforePlay())
            assertEquals(before, checks)
            settle()
            assertEquals(before + 1, checks)
        }
    }

    /**
     * Phase 4C (D-132): a server-only library has no drive to start on, so a play just after the app opens, or after the
     * network changed, waits for the check instead of saying the server can't be reached.
     */
    @Test fun aServerOnlyPlayWaitsForTheFirstCheck() = hubTest { hub ->
        next = home
        assertEquals(home, hub.beforeServerOnlyPlay())
        assertEquals(1, checks)
    }

    @Test fun aServerOnlyPlayChecksAgainWhenNotOnTheServer() = hubTest { hub ->
        for (away in listOf(ConnectionState.Fallback, ConnectionState.Offline)) {
            checkedAt(hub, away, at = 0)
            val before = checks
            now = 1_000
            next = home
            assertEquals(home, hub.beforeServerOnlyPlay())
            assertEquals(before + 1, checks)
        }
    }

    @Test fun aServerOnlyPlayUsesAFreshServerAtOnce() = hubTest { hub ->
        checkedAt(hub, home, at = 0)
        now = 10_000
        assertEquals(home, hub.beforeServerOnlyPlay())
        assertEquals(1, checks)
        now = 40_000
        assertEquals(home, hub.beforeServerOnlyPlay())
        assertEquals(2, checks)
    }

    /**
     * Phase 5D: a film that comes in shows that the server is there. Tried at 6 Mbit/s: the line was full of the film, so the
     * sync's check got no answer in its 4 s and called the server gone, and the film that started again just then said so.
     */
    @Test fun aFilmThatComesInCountsMoreThanACheckThatWasTooSlow() = hubTest { hub ->
        val outside = ConnectionState.Server(Address.OUTSIDE, serverTooOld = true)
        checkedAt(hub, outside, at = 0)
        state.value = ConnectionState.Offline
        now = 100_000
        hub.filmComesIn(Address.OUTSIDE)
        now = 130_000
        // Another one on that line takes as long.
        hang = true
        val there = ConnectionState.Server(Address.OUTSIDE, serverTooOld = false)
        assertEquals(there, hub.beforeServerOnlyPlay())
        assertEquals(there, hub.beforePlay())
        settle()
        assertEquals("nobody waits for it", there, hub.checkedState())
    }

    @Test fun itKeepsWhatIsKnownOfTheServer() = hubTest { hub ->
        val old = ConnectionState.Server(Address.OUTSIDE, serverTooOld = true)
        checkedAt(hub, old, at = 0)
        now = 100_000
        hub.filmComesIn(Address.OUTSIDE)
        assertEquals(old, hub.beforePlay())
        assertEquals(1, checks)
    }

    /** Back at home while a film still comes in from outside: the next film plays at home. */
    @Test fun aCheckThatFoundTheServerCountsMoreThanTheFilm() = hubTest { hub ->
        checkedAt(hub, home, at = 0)
        hub.filmComesIn(Address.OUTSIDE)
        assertEquals(home, hub.beforePlay())
        assertEquals(home, hub.beforeServerOnlyPlay())
    }

    /** The one check on coming home missed the home address. The next film is asked for while this one still comes in from outside. */
    @Test fun aFilmThatComesInDoesNotKeepAnOldAddress() = hubTest { hub ->
        val outside = ConnectionState.Server(Address.OUTSIDE, serverTooOld = false)
        checkedAt(hub, outside, at = 0)
        next = home
        now = 40_000
        hub.filmComesIn(Address.OUTSIDE)
        assertEquals("it isn't waited for", outside, hub.beforePlay())
        settle()
        assertEquals("the film after that plays at home", home, hub.beforePlay())
        assertEquals("and that is known now", 2, checks)
    }

    @Test fun halfAMinuteAfterItTheServerIsAskedAgain() = hubTest { hub ->
        checkedAt(hub, home, at = 0)
        hub.filmComesIn(Address.HOME)
        now = 30_001
        next = ConnectionState.Offline
        assertEquals(ConnectionState.Offline, hub.beforeServerOnlyPlay())
        assertEquals(2, checks)
    }

    /** The film stopped coming in, or another network may have another way to the server: what it showed is over. */
    @Test fun afterAnErrorOrOnAnotherNetworkTheFilmProvesNothing() = hubTest { hub ->
        checkedAt(hub, home, at = 0)
        hub.filmComesIn(Address.HOME)
        next = ConnectionState.Offline
        assertEquals(ConnectionState.Offline, hub.checkedNow())
        assertEquals(ConnectionState.Offline, hub.checkedState())

        hub.filmComesIn(Address.HOME)
        val outside = ConnectionState.Server(Address.OUTSIDE, serverTooOld = false)
        checkedAt(hub, outside, at = 1_000)
        assertEquals(outside, hub.beforePlay())
    }

    @Test fun aServerOnlyPlayWaitsNoLongerThanItsLimit() = hubTest { hub ->
        checkedAt(hub, ConnectionState.Offline, at = 0)
        hang = true
        assertEquals(ConnectionState.Offline, hub.beforeServerOnlyPlay(waitMs = 50))
    }

    @Test fun anAppTooOldIsSaidAtOnce() = hubTest { hub ->
        checkedAt(hub, ConnectionState.AppTooOld("9.9"), at = 0)
        val before = checks
        assertEquals(ConnectionState.AppTooOld("9.9"), hub.beforeServerOnlyPlay())
        assertEquals(before, checks)
    }

    /** Opened away from home: without the first answer a list would go to a drive that can't answer. */
    @Test fun aListingWaitsForTheFirstCheck() = hubTest { hub ->
        next = ConnectionState.Offline
        assertEquals(ConnectionState.Offline, hub.beforeListing())
        assertEquals(1, checks)
    }

    /** Away a minute after "at home": checked again first. Off the server the drive is asked at once, as before. */
    @Test fun aListingChecksAnOldServerStateAndOtherwiseGoesAhead() = hubTest { hub ->
        checkedAt(hub, home, at = 0)
        now = 10_000
        assertEquals(home, hub.beforeListing())
        assertEquals(1, checks)
        now = 40_000
        val away = ConnectionState.Server(Address.OUTSIDE, serverTooOld = false)
        next = away
        assertEquals(away, hub.beforeListing())
        checkedAt(hub, ConnectionState.Fallback, at = 50_000)
        now = 150_000
        next = home
        assertEquals(ConnectionState.Fallback, hub.beforeListing())
    }

    @Test fun checkedStateChecksWhenOld() = hubTest { hub ->
        checkedAt(hub, ConnectionState.Fallback, at = 0)
        now = 10_000
        assertEquals(ConnectionState.Fallback, hub.checkedState())
        assertEquals(1, checks)
        now = 40_000
        next = home
        assertEquals(home, hub.checkedState())
        assertEquals(2, checks)
    }

    @Test fun checkedStateChecksWhenThereIsNoStateYet() = hubTest { hub ->
        next = ConnectionState.Offline
        assertEquals(ConnectionState.Offline, hub.checkedState())
        assertEquals(1, checks)
    }

    @Test fun aPlayerErrorChecksAtOnce() = hubTest { hub ->
        hub.reportUnreachable()
        assertEquals(1, reports)
    }

    @Test fun becomingServerEnqueuesTheSync() = hubTest { hub ->
        checkedAt(hub, ConnectionState.Fallback, at = 0)
        assertEquals(0, servers)
        checkedAt(hub, home, at = 1)
        assertEquals(1, servers)
        checkedAt(hub, ConnectionState.Server(Address.OUTSIDE, serverTooOld = false), at = 2)
        assertEquals(1, servers)
        checkedAt(hub, ConnectionState.Fallback, at = 3)
        checkedAt(hub, home, at = 4)
        assertEquals(2, servers)
    }

    /** A server older than the kit syncs what it has (D-149). */
    @Test fun anOlderServerSyncsToo() = hubTest { hub ->
        checkedAt(hub, ConnectionState.Fallback, at = 0)
        checkedAt(hub, ConnectionState.Server(Address.HOME, serverTooOld = true), at = 1)
        assertEquals(1, servers)
    }

    @Test fun whileInFrontTheServerIsAskedForChangesEveryMinute() = hubTest { hub ->
        checkedAt(hub, home, at = 0)
        hub.onForeground()
        settle()
        val afterReturn = servers
        minutePassed()
        assertEquals(afterReturn + 1, servers)
        minutePassed()
        assertEquals(afterReturn + 2, servers)
    }

    @Test fun noPullsWhenNotOnTheServer() = hubTest { hub ->
        checkedAt(hub, ConnectionState.Fallback, at = 0)
        hub.onForeground()
        settle()
        minutePassed()
        assertEquals(0, servers)
    }

    @Test fun pullsStopInTheBackground() = hubTest { hub ->
        checkedAt(hub, home, at = 0)
        hub.onForeground()
        settle()
        hub.onBackground()
        settle()
        val before = servers
        minutePassed()
        assertEquals(before, servers)
    }

    @Test fun comingBackToTheAppOnTheServerSyncs() = hubTest { hub ->
        checkedAt(hub, home, at = 0)
        assertEquals(1, servers)
        hub.onForeground()
        settle()
        assertEquals(2, servers)
    }

    @Test fun afterAPlayerErrorTheStateIsCheckedEvenWhenFresh() = hubTest { hub ->
        checkedAt(hub, home, at = 0)
        now = 1_000
        next = ConnectionState.Fallback
        assertEquals(ConnectionState.Fallback, hub.checkedNow())
        assertEquals(2, checks)
    }
}
