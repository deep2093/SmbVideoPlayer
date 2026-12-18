package com.deepak.videolibrary.server

import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileActionsRuleTest {
    @Test
    fun notAttachedShowsThem() {
        assertTrue(fileActionsShown(attached = false, state = null, tunnelUp = false))
        assertTrue(fileActionsShown(attached = false, state = ConnectionState.Offline, tunnelUp = false))
    }

    @Test
    fun noStateYetShowsThem() {
        assertTrue(fileActionsShown(attached = true, state = null, tunnelUp = false))
    }

    @Test
    fun fallbackShowsThem() {
        assertTrue(fileActionsShown(attached = true, state = ConnectionState.Fallback, tunnelUp = false))
    }

    @Test
    fun appTooOldShowsThem() {
        assertTrue(fileActionsShown(attached = true, state = ConnectionState.AppTooOld("9.9"), tunnelUp = false))
    }

    @Test
    fun serverAtHomeShowsThem() {
        assertTrue(fileActionsShown(attached = true, state = ConnectionState.Server(Address.HOME, serverTooOld = false), tunnelUp = false))
    }

    @Test
    fun serverOutsideShowsThemOnlyWithTheTunnel() {
        val outside = ConnectionState.Server(Address.OUTSIDE, serverTooOld = false)
        assertFalse(fileActionsShown(attached = true, state = outside, tunnelUp = false))
        assertTrue(fileActionsShown(attached = true, state = outside, tunnelUp = true))
    }

    /** Phase 4C (D-132): a server-only library has no drive, so no file actions in any state. */
    @Test
    fun serverOnlyHidesThem() {
        val home = ConnectionState.Server(Address.HOME, serverTooOld = false)
        assertFalse(fileActionsShown(attached = true, state = home, tunnelUp = true, serverOnly = true))
        assertFalse(fileActionsShown(attached = true, state = null, tunnelUp = false, serverOnly = true))
        assertFalse(fileActionsShown(attached = true, state = ConnectionState.Fallback, tunnelUp = false, serverOnly = true))
        assertTrue("a drive library is unchanged", fileActionsShown(attached = true, state = home, tunnelUp = false, serverOnly = false))
    }

    @Test
    fun offlineHidesThem() {
        assertFalse(fileActionsShown(attached = true, state = ConnectionState.Offline, tunnelUp = true))
    }
}
