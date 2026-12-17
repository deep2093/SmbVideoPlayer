package com.deepak.videolibrary.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import com.deepak.videolibrary.scan.ScanMode

// Pulling down on a library page no longer looks posters up (owner, 2026-12-14): Fetch posters in a folder's menu and
// Settings > Connection > SkyWing Server > Recheck unconfirmed do that on request.

/** The Refresh button on every library page: scans the drive for new, changed and removed files. */
@Composable
internal fun RefreshLibraryAction(vm: LibraryViewModel) {
    IconAction(Icons.Filled.Refresh, "Refresh library", onClick = { vm.startScan(ScanMode.REFRESH) })
}
