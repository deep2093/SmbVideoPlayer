package com.deepak.videolibrary.server

import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState
import org.junit.Assert.assertEquals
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
