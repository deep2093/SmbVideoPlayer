package com.deepak.videolibrary.ui

import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.metadata.SceneMetadataClient
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.deepak.videolibrary.metadata.MissingArtworkLookup
import com.deepak.videolibrary.metadata.SceneMetadataWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.produceState
import com.deepak.videolibrary.artwork.online.ArtworkHttp
import com.deepak.videolibrary.artwork.online.ImageUrlPolicy
import com.deepak.videolibrary.metadata.SceneMetadataRecord
import com.deepak.videolibrary.thumbs.ThumbStore
import org.json.JSONObject
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.DisposableEffect
import com.deepak.videolibrary.metadata.SceneDurationLookup
import com.deepak.videolibrary.metadata.sceneDurationLabel
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.metadata.PosterMode
import com.deepak.videolibrary.metadata.ScenePosterWorker
import com.deepak.videolibrary.thumbs.CustomThumbs
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

/**
 * The rows of Settings > Artwork and Settings > Online matching, one part of a page at a time ([part]): "artwork" (what
 * is shown, and the way to the review page), "movies" and "portraits" (the kinds of folder that get them), "review",
 * "online" (the switch, providers, keys, network), "advanced" (methods, recheck, clearing) and "matching" ("online"
 * then "advanced" in one call, for the Online matching page). The consent dialogs are shared by all parts.
 */
@Composable
internal fun SceneMetadataSettingsSection(vm: LibraryViewModel, onPreviewVideo: (VideoEntity) -> Unit = {}, part: String = "online") {
    AttachedSettingsPrompts()
    val context = LocalContext.current
    val service = remember(vm, context) { ServiceLocator.get(context) }
    val prefs = service.sceneMetadataPreferences
    val options by prefs.settings.collectAsStateWithLifecycle()
    val keyRevision by vm.providerKeyRevision.collectAsStateWithLifecycle()
    var consentOpen by remember { mutableStateOf(false) }
    var recheckStatus by remember { mutableStateOf<String?>(null) }
    var clearStatus by remember { mutableStateOf<String?>(null) }
    var keySheet by remember { mutableStateOf<String?>(null) }
    var addressSheet by remember { mutableStateOf(false) }
    val actionScope = rememberCoroutineScope()

    val artwork by vm.artworkSettings.collectAsStateWithLifecycle()
    var portraitConsent by remember { mutableStateOf(false) }
    var pendingPortraitSection by remember { mutableStateOf<String?>(null) }
    // Posters and portraits all need Match online; portraits also need their own permission.
    val online = options.enabled && options.allowedOnlineLookup
    val portraitsOn = artwork.enabled && artwork.adultConsent && artwork.portraitsOnFolders
    val showOnline = part == "online" || part == "matching"
    val showAdvanced = part == "advanced" || part == "matching"

    // Artwork page: one place for every automatic picture, and the way to what waits for review.
    if (part == "artwork") {
        SettingsGroup("Show", footer = if (online) null else "Posters and portraits need online matching.") {
            SwitchRow("Scene posters on videos", null, options.videoPosters, enabled = online) { on ->
                prefs.update { it.copy(videoPosters = on) }
                if (on) ScenePosterWorker.enqueue(context, service.libraryId)
            }
            // Movie posters and portraits go on folders: each opens a page to choose the kinds of folder (4 Nov 2026).
            RowGo("Movie posters", value = sectionSummary(options.movieSections), enabled = online) {
                vm.ui.settingsSection = "Artwork/Movies"
            }
            RowGo("Performer portraits", value = sectionSummary(if (portraitsOn) options.portraitSections else emptySet()), enabled = online) {
                vm.ui.settingsSection = "Artwork/Portraits"
            }
            if (!online) RowGo("Online matching", value = "Off") { vm.ui.settingsSection = "Matching" }
        }
        val waiting = rememberReviewWaiting(vm).total
        SettingsGroup {
            RowGo("Review matches", value = if (waiting > 0) "$waiting waiting" else "None") { vm.ui.settingsSection = "Artwork/Review" }
        }
    }

    if (part == "movies") {
        SettingsGroup(
            "Movie posters on folders",
            footer = "Show them on these kinds of folder. " +
                if (online) "Found by the folder's name, then its videos' names." else "Turn on Match online first.",
        ) {
            FOLDER_SECTIONS.forEach { (section, label, note) ->
                SwitchRow(label, note, section in options.movieSections, enabled = online) { on ->
                    prefs.update { it.copy(movieSections = if (on) it.movieSections + section else it.movieSections - section) }
                    if (on) com.deepak.videolibrary.artwork.MoviePosterWorker.enqueue(context, service.libraryId)
                }
            }
        }
    }

    if (part == "portraits") {
        SettingsGroup(
            "Performer portraits on folders",
            footer = "Show them on these kinds of folder. " +
                if (online) "Found by the folder's name, for folders named after a person." else "Turn on Match online first.",
        ) {
            FOLDER_SECTIONS.forEach { (section, label, note) ->
                SwitchRow(label, note, portraitsOn && section in options.portraitSections, enabled = online) { on ->
                    if (on) {
                        if (!artwork.adultConsent) {
                            // Asked once; the section is turned on when you allow it.
                            pendingPortraitSection = section
                            portraitConsent = true
                        } else {
                            prefs.update { it.copy(portraitSections = (if (portraitsOn) it.portraitSections else emptySet()) + section) }
                            vm.updateArtwork { it.copy(enabled = true, portraitsOnFolders = true, portraitsOnVideos = false) }
                        }
                    } else {
                        val left = options.portraitSections - section
                        prefs.update { it.copy(portraitSections = left) }
                        if (left.isEmpty()) vm.updateArtwork { it.copy(portraitsOnFolders = false) }
                    }
                }
            }
        }
    }

    // The review window itself is shown by MatchReviewPrompt at the top of the app, so its pop-up and this row open
    // the same one.
    if (part == "review") {
        val waiting = rememberReviewWaiting(vm)
        val unclear = waiting.scenes + waiting.movies
        SettingsGroup(footer = "Matches that weren't clear enough to apply.") {
            RowGo("Scene and poster matches", value = if (unclear > 0) "$unclear waiting" else "None") { vm.ui.reviewRequest++ }
        }
    }

    if (showOnline) {
        SettingsGroup(
            footer = "Sends cleaned video and folder names, and file fingerprints, to ThePornDB and StashDB. " +
                "Your drive address, sign-in and full file paths are never sent.",
        ) {
            SwitchRow("Match online", "Finds scenes, posters and portraits", online) { on ->
                if (on) consentOpen = true
                else {
                    prefs.update { it.copy(enabled = false, allowedOnlineLookup = false) }
                    SceneMetadataWorker.cancel(context, service.libraryId)
                }
            }
        }
        // While attached, the server asks the providers with its own keys (Phase 3B, D-110): they are set on the
        // SkyWing Server page, after the admin password.
        val attached = service.server != null
        SettingsGroup(
            "Providers",
            footer = if (attached) "While this library uses SkyWing Server, the server looks things up with its own keys. Set them in Settings > SkyWing Server."
                else "Keys are stored encrypted on this phone.",
        ) {
            RowPick(
                "Try first", listOf("ThePornDB", "StashDB"), if (options.primary == SceneMetadataSettings.TPDB) 0 else 1,
                note = "For performer portraits. Scenes and posters use ThePornDB only.",
            ) { index ->
                prefs.update { it.copy(primary = if (index == 0) SceneMetadataSettings.TPDB else SceneMetadataSettings.STASHDB) }
            }
            if (!attached) {
                ProviderKeyRow(vm, SceneMetadataSettings.STASHDB, keyRevision) { keySheet = SceneMetadataSettings.STASHDB }
                ProviderKeyRow(vm, SceneMetadataSettings.TPDB, keyRevision) { keySheet = SceneMetadataSettings.TPDB }
            }
            RowGo(
                "StashDB address",
                value = if (artwork.customEndpoints[com.deepak.videolibrary.artwork.ProviderIds.STASH_DB].isNullOrBlank()) "Default" else "Custom",
                note = "For performer portraits",
            ) { addressSheet = true }
        }
        ArtworkNetworkGroup(vm)
        keySheet?.let { provider -> ProviderKeySheet(vm, provider, keyRevision) { keySheet = null } }
        if (addressSheet) StashDbAddressSheet(vm) { addressSheet = false }
    }

    if (showAdvanced) {
        SettingsGroup("Matching methods") {
            SwitchRow("File name only", "Reads nothing from the drive. Less exact.", options.nameOnly) { on ->
                prefs.update { old -> old.copy(nameOnly = on) }
            }
            SwitchRow(
                "Video fingerprint",
                if (options.nameOnly) "Not used while File name only is on." else "Experimental, slower. Always reviewed.",
                options.phash,
            ) { on ->
                prefs.update { old -> old.copy(phash = on) }
            }
        }
        SettingsGroup(footer = recheckStatus) {
            RowDo(
                "Recheck unmatched videos", note = "Looks them up again, including the ones waiting for review.",
                enabled = options.allowedOnlineLookup,
            ) {
                val count = service.sceneMetadataStore.retryUnresolved()
                SceneMetadataWorker.enqueue(context, service.libraryId, manual = true)
                recheckStatus = "Cleared $count earlier results. Rechecking now."
            }
        }
        val clear: (String) -> Unit = { what ->
            actionScope.launch {
                val amount = when (what) {
                    "scene" -> {
                        SceneMetadataWorker.cancel(context, service.libraryId)
                        withContext(Dispatchers.IO) { service.sceneMetadataStore.clearMatches() }
                    }
                    "poster" -> {
                        androidx.work.WorkManager.getInstance(context).cancelUniqueWork(
                            ScenePosterWorker.workName(service.libraryId)
                        )
                        withContext(Dispatchers.IO) { service.scenePosters.clearDownloaded() }
                    }
                    else -> {
                        vm.clearFetchedPortraits()
                        -1
                    }
                }
                clearStatus = if (amount >= 0) "Removed $amount saved items." else "Removing the fetched portraits."
            }
        }
        SettingsGroup(
            footer = listOfNotNull("Only SkyWing's own data. Your videos and the covers you chose stay.", clearStatus).joinToString(" "),
        ) {
            RowAsk(
                "Clear scene matches",
                question = "Removes this library's saved scene matches, suggestions and rejections. They can be looked up again. Nothing on your drive is deleted.",
                confirm = "Clear",
            ) { clear("scene") }
            RowAsk(
                "Clear downloaded posters",
                question = "Removes this library's downloaded scene posters. Scene matches stay saved. Nothing on your drive is deleted.",
                confirm = "Clear",
            ) { clear("poster") }
            RowAsk(
                "Clear portraits",
                question = "Removes the performer portraits SkyWing fetched for this library. Covers you picked stay. Nothing on your drive is deleted.",
                confirm = "Clear",
            ) { clear("portrait") }
        }
    }

    if (portraitConsent) AlertDialog(
        onDismissRequest = { portraitConsent = false; pendingPortraitSection = null },
        title = { Text("Allow online performer portraits?") },
        text = { Text("Only cleaned folder and performer names will be sent to the enabled providers to find pictures. SMB server details and your passwords are not shared.") },
        confirmButton = { TextButton(onClick = {
            portraitConsent = false
            val section = pendingPortraitSection ?: com.deepak.videolibrary.metadata.SceneMetadataSettings.SECTION_VIRTUAL
            pendingPortraitSection = null
            prefs.update { it.copy(portraitSections = it.portraitSections + section) }
            vm.updateArtwork {
                it.copy(enabled = true, adultConsent = true, portraitsOnFolders = true, portraitsOnVideos = false)
            }
        }) { Text("Allow portraits") } },
        dismissButton = { TextButton(onClick = { portraitConsent = false }) { Text("Cancel") } },
    )

    if (consentOpen) AlertDialog(
        onDismissRequest = { consentOpen = false },
        title = { Text("Match scenes and posters online?") },
        text = { Text("This sends cleaned video and folder names, and file fingerprints, to StashDB and ThePornDB to find scenes and movie posters. A fingerprint can uniquely identify a file. Your SMB server address, credentials and full file paths are not sent.") },
        confirmButton = { TextButton(onClick = {
            consentOpen = false
            prefs.update { it.copy(enabled = true, allowedOnlineLookup = true) }
            MissingArtworkLookup.start(context, service, recheck = false, manual = true)
        }) { Text("Allow lookups") } },
        dismissButton = { TextButton(onClick = { consentOpen = false }) { Text("Cancel") } },
    )
}

/** The folder sections movie posters and portraits can go in: saved id, name, one-line note. */
private val FOLDER_SECTIONS = listOf(
    Triple(com.deepak.videolibrary.metadata.SceneMetadataSettings.SECTION_ORIGINAL, "Original folders", "Movie folders inside the folders you added"),
    Triple(com.deepak.videolibrary.metadata.SceneMetadataSettings.SECTION_VIRTUAL, "Virtual folders", "Folders made from file names"),
    Triple(com.deepak.videolibrary.metadata.SceneMetadataSettings.SECTION_CUSTOM, "Custom folders", "Your folders and their name groups"),
)

/** "Off", or the chosen sections ("Original, Virtual"). */
private fun sectionSummary(sections: Set<String>): String =
    FOLDER_SECTIONS.filter { it.first in sections }.joinToString(", ") { it.second.substringBefore(' ') }.ifEmpty { "Off" }

/** What waits for your choice: scene matches, folder portraits and movie posters. */
internal data class ReviewWaiting(val scenes: Int, val portraits: Int, val movies: Int) {
    val total: Int get() = scenes + portraits + movies
}

/**
 * The numbers the review pop-up counts (MatchReviewPrompt): this device's own, or while attached the server's, as the
 * artwork feed last sent them (Phase 3B, D-110). Only counts; nothing is applied or changed here.
 */
@Composable
internal fun rememberReviewWaiting(vm: LibraryViewModel): ReviewWaiting {
    val context = LocalContext.current
    val service = remember(context) { ServiceLocator.get(context) }
    val changes by service.sceneMetadataStore.revision.collectAsStateWithLifecycle()
    val portraits by vm.portraitReview.collectAsStateWithLifecycle()
    val movies by vm.movieReview.collectAsStateWithLifecycle()
    val countsFlow = remember(vm) { vm.serverReviewCountsFlow() }
    val server = countsFlow?.collectAsStateWithLifecycle()?.value ?: vm.serverReviewCounts()
    val attached = server != null
    val ownScenes by produceState(0, changes, attached) {
        if (!attached) value = withContext(Dispatchers.IO) { service.sceneMetadataStore.reviewCount() }
    }
    return ReviewWaiting(
        scenes = server?.scenes ?: ownScenes,
        portraits = server?.portraits ?: portraits.size,
        movies = server?.movies ?: movies.size,
    )
}

private fun providerLabel(provider: String): String = if (provider == SceneMetadataSettings.TPDB) "ThePornDB" else "StashDB"

/** A provider's key row: whether a key is saved (never the key itself), and the way to its sheet. */
@Composable
private fun ProviderKeyRow(vm: LibraryViewModel, provider: String, revision: Int, onOpen: () -> Unit) {
    val saved = remember(provider, revision) { vm.providerHasKey(provider) }
    RowGo(providerLabel(provider) + " key", value = if (saved) "Key saved" else "Not set", onClick = onOpen)
}

/** One provider's key: type and save a key, test the saved one, remove it. A saved key is never shown. */
@Composable
private fun ProviderKeySheet(vm: LibraryViewModel, provider: String, revision: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val service = remember(context) { ServiceLocator.get(context) }
    val label = providerLabel(provider)
    var key by remember(provider) { mutableStateOf("") }
    var result by remember(provider) { mutableStateOf<String?>(null) }
    var testing by remember(provider) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val saved = remember(provider, revision) { vm.providerHasKey(provider) }
    SettingsSheet("$label key", onDismiss, note = if (saved) "A key is saved. Type a new one to replace it." else null) {
        PasswordPillField(key, { key = it }, "API key", Modifier.fillMaxWidth())
        Button(
            onClick = {
                if (vm.saveProviderKey(provider, key)) {
                    key = ""
                    result = "Key saved."
                } else {
                    result = "Couldn't save the key. Check it has no spaces and try again."
                }
            },
            enabled = key.isNotBlank(), shape = CircleShape, modifier = Modifier.fillMaxWidth().height(48.dp),
        ) { Text("Save") }
        result?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        SettingsRows {
            RowDo("Test key", note = "Checks the saved key with $label", enabled = saved, busy = testing) {
                testing = true
                scope.launch {
                    result = try {
                        val ok = withContext(Dispatchers.IO) { SceneMetadataClient(service.providerKeys).test(provider) }
                        if (ok) "The key works." else "$label did not accept this key."
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: com.deepak.videolibrary.artwork.online.ProviderException) {
                        "$label: " + e.failure.message
                    } catch (_: Exception) {
                        "Couldn't connect. Check the key and your connection."
                    }
                    testing = false
                }
            }
            if (saved) {
                RowDo("Remove key", danger = true) {
                    vm.clearProviderKey(provider)
                    result = "Key removed."
                }
            }
        }
    }
}

/**
 * One candidate shown beside the local thumb. Nothing in this UI modifies the SMB file,
 * artwork preference, virtual-folder assignment or provider API.
 */
@Composable
private fun SceneMatchCandidate(
    service: ServiceLocator,
    record: SceneMetadataRecord,
    suggestion: JSONObject,
    onConfirm: () -> Unit,
    onReject: () -> Unit,
    vm: LibraryViewModel,
    onPreviewVideo: (VideoEntity) -> Unit,
) {
    val scene = suggestion.optJSONObject("scene") ?: return
    val method = suggestion.optString("method")
    val provider = when (suggestion.optString("provider")) {
        SceneMetadataSettings.STASHDB -> "StashDB"
        SceneMetadataSettings.TPDB -> "ThePornDB"
        else -> "Metadata provider"
    }
    val images = scene.optJSONArray("images")
    val url = (0 until (images?.length() ?: 0))
        .mapNotNull { images?.optJSONObject(it)?.optString("url") }
        .firstOrNull { ImageUrlPolicy.isAllowed(it) }
    val performers = scene.optJSONArray("performers")
    val names = (0 until (performers?.length() ?: 0))
        .mapNotNull { performers?.optJSONObject(it)?.optJSONObject("performer")?.optString("name") }
        .filter { it.isNotBlank() }.distinct()
    val studio = scene.optJSONObject("studio")?.optString("name").orEmpty()
    val date = scene.optString("release_date").ifBlank { scene.optString("date") }
    val durationSeconds = scene.optInt("duration", 0)
    val durationMs = durationSeconds.takeIf { it > 0 }?.toLong()?.times(1000L)
    val duration = if (durationMs != null) sceneDurationLabel(durationMs) else null
    val methodLabel = when (method) {
        "OSHASH" -> "File fingerprint: exact OSHash"
        "PHASH" -> "Video similarity: pHash (experimental)"
        else -> "Filename search: verify manually"
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Your video", style = MaterialTheme.typography.labelMedium)
                LocalSceneThumbnail(service, vm, record.path, onPreviewVideo)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("$provider cover", style = MaterialTheme.typography.labelMedium)
                ProviderSceneThumbnail(url, durationMs)
            }
        }
        // Keep the actual indexed SMB file name visible for EVERY candidate, not only at
        // the top of the scrolling review list. User-supplied renamed names are preserved.
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Your SMB filename", style = MaterialTheme.typography.labelMedium)
            SelectionContainer {
                Text(
                    record.path.substringAfterLast('/').ifBlank { record.path },
                    style = MaterialTheme.typography.bodyMedium,
                    softWrap = true,
                )
            }
            val folder = record.path.substringBeforeLast('/', "")
            if (folder.isNotBlank()) {
                Text(
                    "Folder: $folder",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    softWrap = true,
                )
            }
        }
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Suggested scene title ($provider)", style = MaterialTheme.typography.labelMedium)
            Text(
                scene.optString("title").ifBlank { scene.optString("code", "Untitled") },
                style = MaterialTheme.typography.bodyMedium,
                softWrap = true,
            )
        }
        Text(methodLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (studio.isNotBlank()) Text("Studio: $studio", style = MaterialTheme.typography.bodySmall)
        if (names.isNotEmpty()) Text("Performers: " + names.take(6).joinToString(", "), style = MaterialTheme.typography.bodySmall)
        if (date.isNotBlank()) Text("Release date: $date", style = MaterialTheme.typography.bodySmall)
        if (duration != null) Text("Provider duration: $duration", style = MaterialTheme.typography.bodySmall)
        if (url == null) Text(
            "This provider returned no usable cover. Verify the other details before confirming.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onConfirm, modifier = Modifier.weight(1f)) { Text("Confirm") }
            OutlinedButton(onClick = onReject, modifier = Modifier.weight(1f)) { Text("Reject match") }
        }
    }
}

/** Existing Skywing thumbnail opens the same full-screen SMB player as Videos (also in the attached review window). */
@Composable
internal fun LocalSceneThumbnail(
    service: ServiceLocator,
    vm: LibraryViewModel,
    path: String,
    onPreviewVideo: (VideoEntity) -> Unit,
) {
    val video by produceState<VideoEntity?>(null, service.libraryId, path) {
        value = withContext(Dispatchers.IO) { service.db.dao().findVideo(path) }
    }
    // Reading video duration is on-demand for visible review items; playback history
    // is reused when possible, and expensive SMB probes are cached and concurrency-limited.
    val progress by remember(vm, path) { vm.progressFlow(path) }.collectAsStateWithLifecycle(initialValue = null)
    val length by produceState<Long?>(progress?.durationMs?.takeIf { it > 0L }, video, progress?.durationMs) {
        value = progress?.durationMs?.takeIf { it > 0L }
            ?: video?.let { SceneDurationLookup.durationMs(service, it) }
    }
    val source = video?.let { ThumbStore.displayFile(service.artworkContext, it.id, it.thumbStatus) }
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = video != null, onClickLabel = "Play video to verify metadata") {
                video?.let(onPreviewVideo)
            },
    ) {
        FileImage(source, Modifier.fillMaxSize())
        // The picture plays the film: a play mark says so.
        if (video != null) androidx.compose.material3.Icon(
            androidx.compose.material.icons.Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = androidx.compose.ui.graphics.Color.White,
            modifier = Modifier.align(Alignment.Center).size(48.dp)
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape)
                .padding(8.dp),
        )
        SceneLengthBadge(length, Modifier.align(Alignment.BottomEnd))
    }
    TextButton(
        onClick = { video?.let(onPreviewVideo) },
        enabled = video != null,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Play video") }
    if (video == null) Text(
        "Video unavailable in library index",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SceneLengthBadge(milliseconds: Long?, modifier: Modifier = Modifier) {
    Text(
        text = if (milliseconds != null) sceneDurationLabel(milliseconds) else "Length unknown",
        color = androidx.compose.ui.graphics.Color.White,
        style = MaterialTheme.typography.labelSmall,
        modifier = modifier.padding(4.dp)
            .background(androidx.compose.ui.graphics.Color(0xC9000000), RoundedCornerShape(5.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp),
    )
}

/** Untrusted scene images are fetched with the app's existing HTTPS and image-size safeguards. */
@Composable
internal fun ProviderSceneThumbnail(url: String?, durationMs: Long?, vm: LibraryViewModel? = null) {
    val preview by produceState<ImageBitmap?>(null, url) {
        // While attached a result's picture is the server's candidate, fetched from the server (device check, 2026-12-14).
        value = try {
            com.deepak.videolibrary.server.sceneImage(
                url,
                server = { candidate -> vm?.downloadPortrait(candidate, 480)?.asImageBitmap() },
                internet = { address -> withContext(Dispatchers.IO) { ArtworkHttp.downloadImage(address, 480).asImageBitmap() } },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (preview == null) {
            Text("No image available", style = MaterialTheme.typography.labelSmall)
        } else {
            Image(bitmap = preview!!, contentDescription = "Matched scene cover",
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        SceneLengthBadge(durationMs, Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
internal fun SceneMetadataReviewDialog(
    service: ServiceLocator,
    vm: LibraryViewModel,
    onPreviewVideo: (VideoEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    // While attached, the list comes from SkyWing Server (Phase 3B, D-110).
    val server = remember { vm.reviewSource("scene") }
    if (server != null) {
        ServerReviewDialog(vm, server, "Review scene matches", "Choose the right scene for each file, or reject the suggestions.", onPreviewVideo, onDismiss)
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var manualPath by remember { mutableStateOf<String?>(null) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val path = manualPath
        if (uri != null && path != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val video = service.db.dao().findVideo(path) ?: error("File isn't in this library")
                        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                            val result = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                require(result.size() + count <= 8 * 1024 * 1024) { "Choose an image under 8 MB" }
                                result.write(buffer, 0, count)
                            }
                            result.toByteArray()
                        } ?: error("Unable to open image")
                        val bitmap = ArtworkHttp.decode(bytes, 720) ?: error("Invalid image")
                        try { CustomThumbs.save(service.artworkContext, video.id, bitmap) } finally { bitmap.recycle() }
                        service.sceneMetadataStore.dismiss(path)
                    }
                    refresh++
                    message = "Custom thumbnail saved. Your SMB file was not changed."
                } catch (e: Exception) { message = e.message ?: "Could not save image" }
            }
        }
    }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val records = remember(refresh) { service.sceneMetadataStore.review(100) }
    val reviewListState = rememberLazyListState(
        initialFirstVisibleItemIndex = vm.ui.metadataReviewIndex,
        initialFirstVisibleItemScrollOffset = vm.ui.metadataReviewOffset,
    )
    // The player temporarily removes Settings from composition. Retain the review
    // dialog, the same scroll position, and the same candidate on return.
    val saveReviewPosition = {
        vm.ui.metadataReviewIndex = reviewListState.firstVisibleItemIndex
        vm.ui.metadataReviewOffset = reviewListState.firstVisibleItemScrollOffset
    }
    DisposableEffect(reviewListState) {
        onDispose { saveReviewPosition() }
    }
    val playAndReturn: (VideoEntity) -> Unit = { video ->
        saveReviewPosition()
        onPreviewVideo(video)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Review scene matches") },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(
                state = reviewListState,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (message != null) item { Text(message!!, color = MaterialTheme.colorScheme.primary) }
                if (records.isEmpty()) item { Text("No uncertain matches are waiting.") }
                // Stable keys: the list keeps its place when a file is decided, instead of jumping.
                items(records.size, key = { records[it].path }) { i ->
                    val record = records[i]
                    var searchText by remember(record.path) { mutableStateOf(record.path.substringAfterLast('/').substringBeforeLast('.')) }
                    var searchNote by remember(record.path) { mutableStateOf<String?>(null) }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // The file's name with "Reject all" beside it, as in the server's review window (design phase).
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(record.path.substringAfterLast('/'), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            OutlinedButton(
                                onClick = {
                                    service.sceneMetadataStore.dismiss(record.path)
                                    refresh++
                                },
                                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            ) { Text("Reject all") }
                        }
                        val suggestions = remember(record.suggestions) {
                            runCatching { JSONArray(record.suggestions ?: "[]") }.getOrDefault(JSONArray())
                        }
                        if (suggestions.length() == 0) Text("No suggestions available.")
                        for (index in 0 until suggestions.length()) {
                            val suggestion = suggestions.optJSONObject(index) ?: continue
                            SceneMatchCandidate(
                                service, record, suggestion,
                                vm = vm,
                                onPreviewVideo = playAndReturn,
                                onConfirm = {
                                    service.sceneMetadataStore.approve(record.path, suggestion.toString())
                                    service.scenePosters.markApproved(record.path)
                                    ScenePosterWorker.enqueue(context, service.libraryId)
                                    refresh++
                                },
                                onReject = {
                                    service.sceneMetadataStore.reject(
                                        record.path,
                                        suggestion.optString("provider"),
                                        suggestion.optJSONObject("scene")?.optString("id").orEmpty(),
                                    )
                                    refresh++
                                },
                            )
                            HorizontalDivider()
                        }
                        OutlinedButton(onClick = {
                            manualPath = record.path
                            chooser.launch("image/*")
                        }, modifier = Modifier.fillMaxWidth()) { Text("Photo from phone") }
                        val runSearch: () -> Unit = {
                            focus.clearFocus()
                            keyboard?.hide()
                            val requested = searchText
                            searchNote = "Searching ThePornDB for \"" + requested.trim() + "\"…"
                            scope.launch {
                                try {
                                    val found = withContext(Dispatchers.IO) {
                                        SceneMetadataClient(service.providerKeys).searchTyped(SceneMetadataSettings.TPDB, requested)
                                    }
                                    if (found.isEmpty()) {
                                        message = "ThePornDB: no scenes found. Try fewer words or the scene's title."
                                        searchNote = message
                                    } else {
                                        val proposed = JSONArray()
                                        found.forEach { proposed.put(it.encoded()) }
                                        val offered = service.sceneMetadataStore.offerAlternatives(record.path, proposed.toString())
                                        refresh++
                                        message = if (offered == 0) "ThePornDB: only scenes you already rejected for this file. Try another title."
                                            else if (offered < found.size) "ThePornDB returned $offered suggestions (${found.size - offered} you rejected before are hidden)."
                                            else "ThePornDB returned " + found.size + " suggestions."
                                        searchNote = message
                                    }
                                } catch (e: com.deepak.videolibrary.artwork.online.ProviderException) {
                                    message = "ThePornDB: " + e.failure.message
                                    searchNote = message
                                } catch (e: CancellationException) { throw e
                                } catch (_: Exception) {
                                    message = "ThePornDB search failed. Check the ThePornDB key in Settings > Online matching."
                                    searchNote = message
                                }
                            }
                        }
                        OutlinedTextField(
                            value = searchText, onValueChange = { searchText = it },
                            label = { Text("Search another title") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { runSearch() }),
                        )
                        OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = searchText.isNotBlank(), onClick = runSearch) { Text("Search") }
                        searchNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = { refresh++ }) { Text("Refresh") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
