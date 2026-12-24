package com.deepak.videolibrary.server

import androidx.media3.common.C
import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MidPlaySwitchTest {
    @Test
    fun serverLostSwitchesToSmbAtTheSamePlace() {
        assertEquals(AfterServerError.SwitchToSmb, afterServerError(ConnectionState.Fallback))
        assertEquals(AfterServerError.SwitchToSmb, afterServerError(null))
    }

    /** D-173: a VPN may reach the drive, so it is tried; but the server may be back first, and Retry asks it again. */
    @Test
    fun withNeitherOfThemTheDriveIsTried() {
        assertEquals(AfterServerError.TryTheDrive, afterServerError(ConnectionState.Offline))
        assertEquals(AfterServerError.TryTheDrive, afterServerError(ConnectionState.Offline, playedVia = Address.OUTSIDE, converted = true, retries = 1))
        assertEquals("a removed device stays with the drive", AfterServerError.SwitchToSmb, afterServerError(ConnectionState.Offline, removed = true))
    }

    @Test
    fun retryAsksTheServerWhileOneOfItsFilmsPlaysFromTheDrive() {
        assertTrue(retryAsksTheServer(PlaySource.Smb, "itm_1", serverOff = false))
        assertFalse("for the rest of this play", retryAsksTheServer(PlaySource.Smb, "itm_1", serverOff = true))
        assertFalse("not one of its films", retryAsksTheServer(PlaySource.Smb, null, serverOff = false))
        assertFalse(retryAsksTheServer(PlaySource.Server(Address.HOME), "itm_1", serverOff = false))
        assertFalse(retryAsksTheServer(PlaySource.Phone, null, serverOff = false))
        assertFalse(retryAsksTheServer(null, "itm_1", serverOff = false))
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

    private val atHome = ConnectionState.Server(Address.HOME, serverTooOld = false)
    private val outside = ConnectionState.Server(Address.OUTSIDE, serverTooOld = false)

    /** Phase 5B (D-153): the phone left home, or came back: the film goes on from the server's other address. */
    @Test
    fun theServerAtAnotherAddressIsAskedAgain() {
        for (converted in listOf(false, true)) for (serverOnly in listOf(false, true)) {
            assertEquals(AfterServerError.AskAgain, afterServerError(outside, serverOnly = serverOnly, playedVia = Address.HOME, converted = converted))
            assertEquals(AfterServerError.AskAgain, afterServerError(atHome, serverOnly = serverOnly, playedVia = Address.OUTSIDE, converted = converted, moves = 1))
        }
        assertEquals("a reply is no move", AfterServerError.SwitchToSmb, afterServerError(outside, httpStatus = 404, playedVia = Address.HOME))
    }

    /** Twice at most without a picture in between; then today's tries. */
    @Test
    fun movingBackAndForthEnds() {
        assertEquals(AfterServerError.RetryServer, afterServerError(outside, playedVia = Address.HOME, moves = 2))
        assertEquals(AfterServerError.RetryServer, afterServerError(outside, playedVia = Address.HOME, converted = true, moves = 2))
    }

    @Test
    fun aRefusedCopyGoesBackToTheOriginal() {
        for (status in listOf(503, 502, 404)) for (serverOnly in listOf(false, true)) {
            assertEquals(AfterServerError.BackToOriginal, afterServerError(outside, httpStatus = status, serverOnly = serverOnly, playedVia = Address.OUTSIDE, converted = true))
        }
    }

    @Test
    fun aRemovedDeviceIsNotSentToTheOriginal() {
        for (status in listOf(401, 403)) {
            assertEquals(AfterServerError.SwitchToSmb, afterServerError(outside, httpStatus = status, playedVia = Address.OUTSIDE, converted = true))
        }
        assertEquals(AfterServerError.SwitchToSmb, afterServerError(outside, removed = true, httpStatus = 404, playedVia = Address.OUTSIDE, converted = true))
        assertEquals(AfterServerError.Stop, afterServerError(outside, removed = true, serverOnly = true, playedVia = Address.HOME, converted = true))
    }

    @Test
    fun aDropIsTriedOnceMoreThenTheOriginal() {
        assertEquals(AfterServerError.RetryServer, afterServerError(outside, playedVia = Address.OUTSIDE, converted = true, retries = 0))
        assertEquals(AfterServerError.BackToOriginal, afterServerError(outside, playedVia = Address.OUTSIDE, converted = true, retries = 1))
        assertEquals("an original keeps today's tries", AfterServerError.RetryServer, afterServerError(outside, playedVia = Address.OUTSIDE, retries = 1))
    }

    @Test
    fun aServerThatIsGoneIsTodaysCase() {
        assertEquals(AfterServerError.SwitchToSmb, afterServerError(ConnectionState.Fallback, playedVia = Address.HOME, converted = true, retries = 1))
        for (gone in listOf(ConnectionState.Offline, ConnectionState.Fallback)) {
            assertEquals(AfterServerError.Stop, afterServerError(gone, serverOnly = true, playedVia = Address.HOME, converted = true, retries = 1))
        }
    }

    /** D-173: a server that stops says "not now" to those who wait for a piece. The copy is asked for once more, then the original. */
    @Test
    fun aCopyThatCantBeHadNowIsTriedOnceMore() {
        for (serverOnly in listOf(false, true)) {
            fun after(retries: Int) =
                afterServerError(null, httpStatus = 503, serverOnly = serverOnly, playedVia = Address.OUTSIDE, converted = true, retries = retries, forNow = true)
            assertEquals(AfterServerError.RetryServer, after(retries = 0))
            assertEquals(AfterServerError.BackToOriginal, after(retries = 1))
        }
        assertEquals("the film's own file: as before", AfterServerError.SwitchToSmb, afterServerError(null, httpStatus = 503, playedVia = Address.OUTSIDE, forNow = true))
        assertEquals("a removed device", AfterServerError.SwitchToSmb, afterServerError(null, removed = true, httpStatus = 503, converted = true, forNow = true))
    }

    /** Nothing to say when a copy lacks its last instant; a film that hasn't said its length yet is at its start, not its end. */
    @Test
    fun theVeryEndOfAFilm() {
        assertTrue(atItsEnd(positionMs = 299_900, durationMs = 300_000))
        assertFalse(atItsEnd(positionMs = 297_000, durationMs = 300_000))
        assertFalse(atItsEnd(positionMs = 0, durationMs = C.TIME_UNSET))
        assertFalse(atItsEnd(positionMs = 60_000, durationMs = C.TIME_UNSET))
    }

    /** Who handles which error of the player: its codes, in the order they are asked. */
    @Test
    fun theOrderOfTheErrors() {
        fun route(code: Int, smoothing: Boolean = false, fromServer: Boolean = true, converted: Boolean = true) = errorRoute(code, smoothing, fromServer, converted)
        assertEquals(ErrorRoute.SMOOTHING, route(7001, smoothing = true))
        assertEquals(ErrorRoute.SMOOTHING, route(7000, smoothing = true, fromServer = false, converted = false))
        assertEquals("not smoothing", ErrorRoute.BACK_TO_ORIGINAL, route(7001))
        assertEquals(ErrorRoute.SERVER, route(2004))
        assertEquals(ErrorRoute.SERVER, route(1003, converted = false))
        for (code in listOf(3001, 4003)) assertEquals(ErrorRoute.BACK_TO_ORIGINAL, route(code))
        assertEquals("an original's decoder", ErrorRoute.SAY_SO, route(4003, converted = false))
        for (code in listOf(4006, 5001)) assertEquals("not the stream's fault: $code", ErrorRoute.SAY_SO, route(code))
        assertEquals("from the drive", ErrorRoute.SAY_SO, route(2004, fromServer = false, converted = false))
    }

    @Test
    fun aReplyFromTheServerSwitches() {
        // An HTTP status is an answer, not "no answer": the film goes on over SMB (which says why, as today).
        assertEquals(AfterServerError.SwitchToSmb, afterServerError(ConnectionState.Server(Address.HOME, serverTooOld = false), httpStatus = 404))
    }
}
