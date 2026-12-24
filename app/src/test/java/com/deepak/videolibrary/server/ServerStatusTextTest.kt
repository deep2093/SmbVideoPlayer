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

    /** A server older than the kit goes on working (D-149); the line under it says what is missing. */
    @Test
    fun anOlderServerIsConnected() = assertEquals(
        "Connected at home",
        serverStatusLine(ConnectionState.Server(Address.HOME, serverTooOld = true), removed = false),
    )

    /** The one before has smaller copies without a choice of sound, those before it have none: the line fits them all. */
    @Test
    fun anOlderServerIsWorthAnUpdate() {
        val older = ConnectionState.Server(Address.HOME, serverTooOld = true)
        assertEquals("At home · Update the server for this app's newest features", connectedDetail(older, scanLine = null))
        assertEquals("At home · No scan yet · Update the server for this app's newest features", connectedDetail(older, scanLine = "No scan yet"))
    }

    @Test
    fun aServerOfOurVersionSaysNothingMore() {
        assertEquals("At home · No scan yet", connectedDetail(home, scanLine = "No scan yet"))
        assertEquals("Away from home", connectedDetail(ConnectionState.Server(Address.OUTSIDE, serverTooOld = false), scanLine = null))
    }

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
    fun foldersThatCouldNotBeSharedAreSaid() {
        val synced = com.skywing.client.skywing.SyncResult.Synced(pages = 1, changed = 0, removed = 0, resynced = false)
        fun run(folders: com.skywing.client.skywing.SharedFolderSyncResult?, stopped: String? = null) = SyncRun(synced, null, synced, folders = folders, foldersStopped = stopped)
        fun failed(result: com.skywing.client.connect.ApiResult<Nothing>) = com.skywing.client.skywing.SharedFolderSyncResult.Failed(result)
        val line = "Your folders could not be shared with your other devices yet. The next sync tries again."
        assertEquals(null, foldersProblem(run(com.skywing.client.skywing.SharedFolderSyncResult.Synced(0, 0, emptyList(), false))))
        assertEquals("an older server has none", null, foldersProblem(run(failed(com.skywing.client.connect.ApiResult.Refused("server_too_old")))))
        assertEquals("the removed device has its own line", null, foldersProblem(run(failed(com.skywing.client.connect.ApiResult.DeviceRemoved))))
        assertEquals(line, foldersProblem(run(failed(com.skywing.client.connect.ApiResult.ServerError(500, null)))))
        assertEquals("$line Check the free space on this device.", foldersProblem(run(null, "IOException")))
        assertEquals(line, foldersProblem(run(null, "IllegalStateException")))
        val status = SyncStatus(5, SyncAction.SUCCESS, removed = false, folders = line)
        assertEquals("Last sync: 8 Dec 12:00, done, but not your folders", lastSyncLine(status) { "8 Dec 12:00" })
    }

    @Test
    fun lastSyncLines() {
        val at = { _: Long -> "8 Dec 12:00" }
        assertEquals("Last sync: not yet", lastSyncLine(SyncStatus(at = null, action = null, removed = false), at))
        assertEquals("Last sync: 8 Dec 12:00, done", lastSyncLine(SyncStatus(5, SyncAction.SUCCESS, removed = false), at))
        assertEquals("Last sync: 8 Dec 12:00, will try again", lastSyncLine(SyncStatus(5, SyncAction.RETRY, removed = false), at))
        assertEquals("Last sync: 8 Dec 12:00, this device was removed", lastSyncLine(SyncStatus(5, SyncAction.REMOVED, removed = true), at))
    }

    @Test
    fun aDriveDeviceIsToldItGoesBackToTheDrive() {
        val words = leaveWords(serverOnly = false)
        assertEquals(
            "This device leaves the server. Your library, hidden items and progress stay on this device, and it reads the drive directly again.",
            words.question,
        )
        assertEquals("Stopped using SkyWing Server. The library is back on the drive.", words.done)
    }

    /** A server-only device has no drive to go back to, and leaving clears its library (D-133). */
    @Test
    fun aServerOnlyDeviceIsToldItsLibraryIsCleared() {
        val words = leaveWords(serverOnly = true)
        assertEquals("This device leaves the server and its library is cleared. Pair again to get it back.", words.question)
        assertEquals("Stopped using SkyWing Server. Set this device up again on the Videos page.", words.done)
        assertFalse("there is no drive to go back to", (words.question + words.done).contains("drive"))
    }
}
