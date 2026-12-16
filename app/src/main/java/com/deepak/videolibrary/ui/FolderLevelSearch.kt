package com.deepak.videolibrary.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Local, case-insensitive filtering of just the opened folder level. */
@Composable
internal fun FolderLevelSearch(query: String, onQueryChange: (String) -> Unit) {
    val field = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    val search: @Composable () -> Unit = { Icon(Icons.Default.Search, contentDescription = null) }
    val clear: @Composable () -> Unit = {
        if (query.isNotBlank()) IconButton(onClick = hapticClick { onQueryChange("") }) {
            Icon(Icons.Default.Close, contentDescription = "Clear search")
        }
    }
    if (LocalLibraryTheme.current.studio != null) {
        PillTextField(
            value = query,
            onValueChange = onQueryChange,
            label = "Search in this folder",
            modifier = field.studioEnter("folder-search"),
            leadingIcon = search,
            trailingIcon = if (query.isNotBlank()) clear else null,
        )
    } else {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = field,
            singleLine = true,
            placeholder = { androidx.compose.material3.Text("Search in this folder") },
            leadingIcon = search,
            trailingIcon = clear,
        )
    }
}
