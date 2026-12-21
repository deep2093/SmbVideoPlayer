package com.deepak.videolibrary.server

import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState
import org.junit.Assert.assertEquals
import org.junit.Test

class MidPlaySwitchTest {
    @Test
    fun serverLostSwitchesToSmbAtTheSamePlace() {
        assertEquals(AfterServerError.SwitchToSmb, afterServerError(ConnectionState.Fallback))
        assertEquals(AfterServerError.SwitchToSmb, afterServerError(ConnectionState.Offline))
        assertEquals(AfterServerError.SwitchToSmb, afterServerError(null))
    }

    @Test
    fun serverStillThereRetries() {
        assertEquals(AfterServerError.RetryServer, afterServerError(ConnectionState.Server(Address.OUTSIDE, serverTooOld = false)))
    }

    @Test
    fun anOlderServerIsAskedAgain() {
        assertEquals(AfterServerError.RetryServer, afterServerError(ConnectionState.Server(Address.HOME, serverTooOld = true)))
    }

    @Test
    fun removedDeviceSwitches() {
        assertEquals(AfterServerError.SwitchToSmb, afterServerError(ConnectionState.Server(Address.HOME, serverTooOld = false), removed = true))
    }

    /** Phase 4C (D-132): a server-only library never switches to a drive it doesn't have; it stops and says why. */
    @Test
    fun serverOnlyStopsInsteadOfSwitching() {
        val home = ConnectionState.Server(Address.HOME, serverTooOld = false)
        assertEquals(AfterServerError.Stop, afterServerError(ConnectionState.Offline, serverOnly = true))
        assertEquals(AfterServerError.Stop, afterServerError(null, serverOnly = true))
        assertEquals(AfterServerError.Stop, afterServerError(home, httpStatus = 404, serverOnly = true))
        assertEquals(AfterServerError.Stop, afterServerError(home, removed = true, serverOnly = true))
        assertEquals(AfterServerError.RetryServer, afterServerError(home, serverOnly = true))
    }

    @Test
    fun aReplyFromTheServerSwitches() {
        // An HTTP status is an answer, not "no answer": the film goes on over SMB (which says why, as today).
        assertEquals(AfterServerError.SwitchToSmb, afterServerError(ConnectionState.Server(Address.HOME, serverTooOld = false), httpStatus = 404))
    }
}
