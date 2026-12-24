package com.deepak.videolibrary.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.deepak.videolibrary.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Settings › Backup: save the library to a file, or bring one back. The file picker is the confirmation. */
@Composable
internal fun LibraryBackupActions(vm: LibraryViewModel) {
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::exportLibrary) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importLibrary) }
    SettingsGroup(footer = stringResource(R.string.ui_save_collections_assignments_hidden_items__48ef66a)) {
        RowDo("Export library") { export.launch("video-library-backup.json") }
        RowDo("Restore from a backup") { restore.launch(arrayOf("application/json", "text/plain")) }
    }
    val putAside = remember { vm.foldersCopiesMadeAt() }
    if (putAside.isEmpty()) return
    SettingsGroup {
        for (madeAt in putAside) {
            // Two only for who stopped using the server and attached again; then the time tells them apart.
            val day = SimpleDateFormat(if (putAside.size == 1) "d MMM yyyy" else "d MMM yyyy, HH:mm", Locale.ENGLISH).format(Date(madeAt))
            RowAsk(
                title = "Put back the folders from before sharing",
                question = "This device's folders as they were on $day come back${if (vm.foldersShared) ", on all your devices" else ""}. Folders you have now stay.",
                note = "As they were on $day",
                confirm = "Put back",
                danger = false,
                onConfirm = { vm.putFoldersBack(madeAt) },
            )
        }
    }
}
