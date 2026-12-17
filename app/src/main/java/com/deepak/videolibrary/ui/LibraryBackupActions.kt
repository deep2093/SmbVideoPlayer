package com.deepak.videolibrary.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.deepak.videolibrary.R

/** Settings › Backup: save the library to a file, or bring one back. The file picker is the confirmation. */
@Composable
internal fun LibraryBackupActions(vm: LibraryViewModel) {
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::exportLibrary) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importLibrary) }
    SettingsGroup(footer = stringResource(R.string.ui_save_collections_assignments_hidden_items__48ef66a)) {
        RowDo("Export library") { export.launch("video-library-backup.json") }
        RowDo("Restore from a backup") { restore.launch(arrayOf("application/json", "text/plain")) }
    }
}
