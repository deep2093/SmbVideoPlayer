package com.deepak.videolibrary.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.ui.Alignment
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The review list while attached (Phase 3B, D-110): the same window for scene matches, portraits and movie posters,
 * with the rows and answers from SkyWing Server and the texts of the dialogs it stands in for.
 */
@Composable
internal fun ServerReviewDialog(
    vm: LibraryViewModel,
    source: ReviewSource,
    title: String,
    intro: String,
    onPreviewVideo: (com.deepak.videolibrary.data.VideoEntity) -> Unit,
    onDismiss: () -> Unit,
    // A video to play for a row that is about a folder (a portrait, a movie poster), not about one film.
    folderVideo: suspend (ReviewRow) -> com.deepak.videolibrary.data.VideoEntity? = { vm.reviewFolderVideo(it) },
) {
    val scope = rememberCoroutineScope()
    val service = vm.serviceLocator
    // Playing a film hides this window for a moment; it comes back at the same place in the list.
    val place = vm.ui.serverReviewPlace[source.group]
    val listState = rememberLazyListState(place?.first ?: 0, place?.second ?: 0)
    DisposableEffect(listState, source.group) {
        onDispose { vm.ui.serverReviewPlace[source.group] = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
    }
    // Looked up once per row: a row that scrolls away and comes back does not read its folder again.
    val folderVideos = remember(source) { HashMap<String, com.deepak.videolibrary.data.VideoEntity?>() }
    val rows = remember(source) { mutableStateListOf<ReviewRow>() }
    var next by remember(source) { mutableStateOf<String?>(null) }
    var loaded by remember(source) { mutableStateOf(false) }
    var problem by remember(source) { mutableStateOf<String?>(null) }

    fun load(cursor: String?) {
        scope.launch {
            val page = source.page(cursor)
            if (cursor == null) rows.clear()
            rows.addAll(page.rows.filter { row -> rows.none { it.id == row.id } })
            next = page.next
            problem = page.problem
            loaded = true
        }
    }
    LaunchedEffect(source) { load(null) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.padding(16.dp).widthIn(max = 1200.dp).fillMaxWidth()
                .heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.9f).dp),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(intro, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                when {
                    !loaded -> Text("Loading…", style = MaterialTheme.typography.bodySmall)
                    rows.isEmpty() && problem == null -> Text("Nothing is waiting.", style = MaterialTheme.typography.bodyMedium)
                    else -> BoxWithConstraints(Modifier.weight(1f, fill = false)) {
                        // A wide window (a tablet) puts your file beside the suggestions; a narrow one (a phone) above them.
                        val wide = maxWidth >= 720.dp
                        LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(rows, key = { it.id }) { row ->
                                ServerReviewRow(vm, service, source, row, wide, onPreviewVideo, folderVideo, folderVideos, onDone = { rows.remove(row) })
                                HorizontalDivider()
                            }
                            if (next != null) item { TextButton(onClick = { load(next) }) { Text("Show more") } }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}

@Composable
private fun ServerReviewRow(
    vm: LibraryViewModel,
    service: com.deepak.videolibrary.ServiceLocator,
    source: ReviewSource,
    row: ReviewRow,
    wide: Boolean,
    onPreviewVideo: (com.deepak.videolibrary.data.VideoEntity) -> Unit,
    folderVideo: suspend (ReviewRow) -> com.deepak.videolibrary.data.VideoEntity?,
    folderVideos: MutableMap<String, com.deepak.videolibrary.data.VideoEntity?>,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var candidates by remember(row.id) { mutableStateOf(row.candidates) }
    var busy by remember(row.id) { mutableStateOf(false) }
    var error by remember(row.id) { mutableStateOf<String?>(null) }
    var searchText by remember(row.id) { mutableStateOf(row.label.substringBeforeLast('.')) }
    var searchNote by remember(row.id) { mutableStateOf<String?>(null) }
    val scenes = source.group == "scene"

    fun act(removeRow: Boolean, removed: ReviewCandidate? = null, block: suspend () -> String?) {
        busy = true
        error = null
        scope.launch {
            val problem = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "The server had a problem. Try again."
            }
            busy = false
            when {
                problem != null -> error = problem
                removeRow -> onDone()
                removed != null -> candidates = candidates - removed
            }
        }
    }

    // "Photo from phone" (scenes): the picture becomes the film's frame, and the suggestions go.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        act(removeRow = true) {
            // At most 8 MB, decoded at 720 px wide, as the scene review does when not attached (final review I6).
            val bitmap = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { com.deepak.videolibrary.server.readAtMost(it, 8L * 1024 * 1024) } }
                    .getOrNull()
                    ?.let { com.deepak.videolibrary.artwork.online.ArtworkHttp.decode(it, 720) }
            }
            if (bitmap == null) {
                "That picture can't be used. Choose an image under 8 MB."
            } else {
                try {
                    vm.chooseReviewFrame(row, bitmap) ?: source.rejectAll(row)
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The file's name, with "Reject all" as a clear button beside it (the owner missed it at the bottom, 2026-12-14).
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(row.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                row.video?.let { video ->
                    Text(video.relativePath, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            OutlinedButton(
                enabled = !busy,
                onClick = { act(removeRow = true) { source.rejectAll(row) } },
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Reject all") }
        }
        val suggestions: @Composable () -> Unit = {
            if (candidates.isEmpty()) {
                Text("No suggestions.", style = MaterialTheme.typography.bodySmall)
            } else {
                // Every card has the same text height, so the buttons line up at the bottom.
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    candidates.forEach { candidate ->
                        val cardWidth = if (scenes) 240.dp else 160.dp
                        Column(
                            Modifier.width(cardWidth).semantics { contentDescription = "${candidate.title} from ${candidate.provider}" },
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val shape = if (scenes) Modifier.size(width = 240.dp, height = 135.dp) else Modifier.size(width = 160.dp, height = 213.dp)
                            RemoteThumb(vm, candidate.pictureUrl, shape.clip(RoundedCornerShape(10.dp)), maxWidth = 480)
                            Text(candidate.title, style = MaterialTheme.typography.titleSmall, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                reviewDetails(candidate).joinToString("\n"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                minLines = 5,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis,
                            )
                            // "Use this" filled in the theme's colour, "Not this one" plain (design phase, owner 2026-12-14).
                            Button(
                                enabled = !busy,
                                onClick = { act(removeRow = true) { source.accept(row, candidate) } },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Use this") }
                            OutlinedButton(
                                enabled = !busy,
                                onClick = { act(removeRow = false, removed = candidate) { source.reject(row, candidate) } },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Not this one") }
                        }
                    }
                }
            }
        }
        // A row about one film shows that film. A row about a folder (a portrait, a movie poster) shows one of the
        // folder's own videos, so you can check who is in it before you confirm (owner, 2026-12-15).
        val found by androidx.compose.runtime.produceState(row.video ?: folderVideos[row.id], row.id) {
            if (value == null && row.id !in folderVideos) {
                value = folderVideo(row)
                folderVideos[row.id] = value
            }
        }
        val video = found
        val fileLabel = if (row.video != null) "Your file" else "A video from this folder"
        when {
            // Your own file beside the suggestions: its picture plays it, to compare with what is suggested.
            video != null && wide -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.width(280.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(fileLabel, style = MaterialTheme.typography.labelLarge)
                    LocalSceneThumbnail(service, vm, video.relativePath, onPreviewVideo)
                    if (row.video == null) Text(video.name, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(android.text.format.Formatter.formatShortFileSize(LocalContext.current, video.size), style = MaterialTheme.typography.labelSmall)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Suggestions", style = MaterialTheme.typography.labelLarge)
                    suggestions()
                }
            }
            video != null -> {
                Text(fileLabel, style = MaterialTheme.typography.labelLarge)
                // Smaller on a phone, so the suggestions and their buttons stay in view.
                Column(Modifier.widthIn(max = 220.dp)) { LocalSceneThumbnail(service, vm, video.relativePath, onPreviewVideo) }
                if (row.video == null) Text(video.name, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("Suggestions", style = MaterialTheme.typography.labelLarge)
                suggestions()
            }
            else -> suggestions()
        }
        if (scenes) {
            OutlinedButton(enabled = !busy && row.video?.serverId != null, onClick = { picker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                Text("Photo from phone")
            }
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                label = { Text("Search another title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(enabled = !busy && searchText.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
                busy = true
                scope.launch {
                    val found = source.searchAgain(row, searchText.trim())
                    searchNote = found.message
                    if (found.candidates.isNotEmpty()) candidates = found.candidates
                    busy = false
                }
            }) { Text("Search") }
            searchNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
        if (busy) Text("Saving…", style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

/** A suggestion's detail lines, as the scene review shows them: studio and date, performers, length, how it matched. */
private fun reviewDetails(candidate: ReviewCandidate): List<String> = listOfNotNull(
    listOfNotNull(candidate.studio, candidate.date ?: candidate.year, candidate.disambiguation).filter { it.isNotBlank() }
        .joinToString(" · ").ifBlank { null },
    candidate.performers.takeIf { it.isNotEmpty() }?.joinToString(", "),
    candidate.durationSeconds?.takeIf { it > 0 }?.let { com.deepak.videolibrary.metadata.sceneDurationLabel(it * 1000L) },
    when (candidate.method?.uppercase()) {
        null -> null
        "OSHASH" -> "File fingerprint: exact OSHash"
        "PHASH" -> "Video similarity: pHash (experimental)"
        else -> "Filename search: verify manually"
    },
    candidate.provider,
)
