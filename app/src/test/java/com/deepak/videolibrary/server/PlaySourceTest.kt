package com.deepak.videolibrary.server

import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaySourceTest {
    private val outside = ConnectionState.Server(Address.OUTSIDE, serverTooOld = false)

    @Test
    fun phoneFilesStayPhone() {
        assertEquals(PlaySource.Phone, choosePlaySource("content://media/external/video/1", "id-1", outside))
    }

    @Test
    fun serverStatePlaysFromTheServer() {
        assertEquals(PlaySource.Server(Address.OUTSIDE), choosePlaySource("Films/a.mkv", "id-1", outside))
    }

    @Test
    fun fallbackPlaysOverSmb() {
        assertEquals(PlaySource.Smb, choosePlaySource("Films/a.mkv", "id-1", ConnectionState.Fallback))
    }

    @Test
    fun offlinePlaysAsToday() {
        assertEquals(PlaySource.Smb, choosePlaySource("Films/a.mkv", "id-1", ConnectionState.Offline))
        assertEquals(PlaySource.Smb, choosePlaySource("Films/a.mkv", "id-1", ConnectionState.AppTooOld("9.9")))
    }

    @Test
    fun rowWithoutAServerIdPlaysOverSmb() {
        assertEquals(PlaySource.Smb, choosePlaySource("Films/a.mkv", null, outside))
    }

    /** A server older than the kit goes on working with what it has (owner, 2026-12-21; D-149). */
    @Test
    fun anOlderServerStillPlays() {
        val older = ConnectionState.Server(Address.HOME, serverTooOld = true)
        assertEquals(PlaySource.Server(Address.HOME), choosePlaySource("Films/a.mkv", "id-1", older))
        assertEquals(PlaySource.Server(Address.HOME), choosePlaySource("Films/a.mkv", "id-1", older, serverOnly = true))
    }

    @Test
    fun notAttachedPlaysAsToday() {
        assertEquals(PlaySource.Smb, choosePlaySource("Films/a.mkv", "id-1", null))
        assertEquals(PlaySource.Phone, choosePlaySource("content://media/external/video/1", null, null))
    }

    @Test
    fun removedDevicePlaysOverSmb() {
        assertEquals(PlaySource.Smb, choosePlaySource("Films/a.mkv", "id-1", outside, removed = true))
    }

    private val home = ConnectionState.Server(Address.HOME, serverTooOld = false)

    private fun asks(serverId: String?, state: ConnectionState?, serverOnly: Boolean = false, path: String = "Films/a.mkv") =
        asksTheDriveFirst(choosePlaySource(path, serverId, state, serverOnly = serverOnly), serverId, state)

    /** A film that only the drive has, where the drive may not be in reach (D-174). */
    @Test
    fun awayFromHomeTheDriveIsAskedFirst() {
        assertTrue(asks(null, outside))
        assertTrue("just started: nobody knows yet where the device is", asks(null, null))
        assertTrue("on another network by now", asks(null, ConnectionState.Offline))
        assertFalse("the server has it", asks("id-1", outside))
        assertFalse("at home it plays as ever", asks(null, home))
        assertFalse("the drive has just answered", asks(null, ConnectionState.Fallback))
        assertFalse("a phone file", asks(null, outside, path = "content://media/external/video/1"))
        assertFalse("there is no drive", asks(null, outside, serverOnly = true))
    }

    /** The drive isn't in reach. Only from outside, and with the server's list, is it known why the film doesn't play. */
    @Test
    fun onlyAtHomeIsSaidWhenItIsKnown() {
        assertTrue(playsOnlyAtHome(outside, removed = false, listed = true))
        assertFalse("at home the drive is away for another reason", playsOnlyAtHome(home, removed = false, listed = true))
        for (state in listOf(null, ConnectionState.Offline, ConnectionState.Fallback, ConnectionState.AppTooOld("9.9"))) {
            assertFalse("no server, no word about it: $state", playsOnlyAtHome(state, removed = false, listed = true))
        }
        assertFalse("its list hasn't come over yet", playsOnlyAtHome(outside, removed = false, listed = false))
        assertFalse("it has removed this device", playsOnlyAtHome(outside, removed = true, listed = true))
    }

    /** Phase 4C (D-132): a server-only library has no drive, so without a usable server there is nothing to play from. */
    @Test
    fun serverOnlyWithoutAUsableServerIsUnavailable() {
        assertEquals(PlaySource.Server(Address.OUTSIDE), choosePlaySource("Films/a.mkv", "id-1", outside, serverOnly = true))
        assertEquals(PlaySource.Unavailable, choosePlaySource("Films/a.mkv", "id-1", ConnectionState.Fallback, serverOnly = true))
        assertEquals(PlaySource.Unavailable, choosePlaySource("Films/a.mkv", "id-1", ConnectionState.Offline, serverOnly = true))
        assertEquals(PlaySource.Unavailable, choosePlaySource("Films/a.mkv", "id-1", null, serverOnly = true))
        assertEquals(PlaySource.Unavailable, choosePlaySource("Films/a.mkv", "id-1", outside, removed = true, serverOnly = true))
        assertEquals(PlaySource.Unavailable, choosePlaySource("Films/a.mkv", null, outside, serverOnly = true))
        assertEquals(PlaySource.Phone, choosePlaySource("content://media/external/video/1", null, null, serverOnly = true))
    }
}
