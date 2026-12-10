package com.deepak.videolibrary.server

import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerStatusTextTest {
    private val home = ConnectionState.Server(Address.HOME, serverTooOld = false)

    @Test
    fun atHome() = assertEquals("Connected at home", serverStatusLine(home, removed = false))

    @Test
    fun awayFromHome() = assertEquals(
        "Connected away from home",
        serverStatusLine(ConnectionState.Server(Address.OUTSIDE, serverTooOld = false), removed = false),
    )

    @Test
    fun serverTooOld() = assertEquals(
        "The server needs an update",
        serverStatusLine(ConnectionState.Server(Address.HOME, serverTooOld = true), removed = false),
    )

    @Test
    fun appTooOld() = assertEquals("Update SkyWing to use this server", serverStatusLine(ConnectionState.AppTooOld("9.9"), removed = false))

    @Test
    fun fallback() = assertEquals("Using the drive directly", serverStatusLine(ConnectionState.Fallback, removed = false))

    @Test
    fun offline() = assertEquals("Server offline", serverStatusLine(ConnectionState.Offline, removed = false))

    @Test
    fun notCheckedYet() = assertEquals("Checking…", serverStatusLine(null, removed = false))

    @Test
    fun removedWins() = assertEquals(
        "This device was removed from the server. Stop using SkyWing Server, then attach again.",
        serverStatusLine(home, removed = true),
    )

    @Test
    fun offlineNoteShowsOnlyOffline() {
        assertTrue(showOfflineNote(ConnectionState.Offline, dismissedFor = null))
        assertFalse(showOfflineNote(ConnectionState.Fallback, dismissedFor = null))
        assertFalse(showOfflineNote(home, dismissedFor = null))
        assertFalse(showOfflineNote(null, dismissedFor = null))
    }

    @Test
    fun offlineNoteHidesAfterClosingUntilTheStateChanges() {
        var dismissed: ConnectionState? = ConnectionState.Offline
        assertFalse(showOfflineNote(ConnectionState.Offline, dismissed))
        dismissed = keptDismissal(ConnectionState.Fallback, dismissed)
        assertFalse(showOfflineNote(ConnectionState.Fallback, dismissed))
        dismissed = keptDismissal(ConnectionState.Offline, dismissed)
        assertTrue(showOfflineNote(ConnectionState.Offline, dismissed))
    }

    @Test
    fun lastSyncLines() {
        val at = { _: Long -> "8 Dec 12:00" }
        assertEquals("Last sync: not yet", lastSyncLine(SyncStatus(at = null, action = null, removed = false), at))
        assertEquals("Last sync: 8 Dec 12:00, done", lastSyncLine(SyncStatus(5, SyncAction.SUCCESS, removed = false), at))
        assertEquals("Last sync: 8 Dec 12:00, will try again", lastSyncLine(SyncStatus(5, SyncAction.RETRY, removed = false), at))
        assertEquals("Last sync: 8 Dec 12:00, this device was removed", lastSyncLine(SyncStatus(5, SyncAction.REMOVED, removed = true), at))
    }
}
