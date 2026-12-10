package com.deepak.videolibrary.server

import com.skywing.client.connect.Address
import com.skywing.client.connect.ConnectionState

/**
 * File actions (move, copy, rename, delete) run over SMB, so they show only where SMB can reach the drive: always
 * when not attached; at home; away only through the WireGuard tunnel ([tunnelUp]); never when offline.
 */
fun fileActionsShown(attached: Boolean, state: ConnectionState?, tunnelUp: Boolean): Boolean = when {
    !attached -> true
    state is ConnectionState.Offline -> false
    state is ConnectionState.Server && state.address == Address.OUTSIDE -> tunnelUp
    else -> true
}
