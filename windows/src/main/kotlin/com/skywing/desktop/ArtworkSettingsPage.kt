package com.skywing.desktop

import com.skywing.desktop.ui.theme.SkyRadius
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.skywing.desktop.artwork.ArtworkMode
import com.skywing.desktop.artwork.ArtworkRepository
import com.skywing.desktop.artwork.ArtworkSettings
import com.skywing.desktop.artwork.ArtworkScope
import com.skywing.desktop.artwork.EndpointPolicy
import com.skywing.desktop.artwork.PortraitLookup
import com.skywing.desktop.artwork.PortraitSelection
import com.skywing.desktop.ui.adaptive.LocalAdaptive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The parts of Settings › Artwork under Review matches, as on Android (next build Part 3, boards 7 and 8). */
internal val ARTWORK_PARTS = listOf("Automatic artwork", "Online matching", "Thumbnails", "Advanced")

private val PART_LINES = mapOf(
    "Automatic artwork" to (SkyIcon.Image to "Covers for each kind of card, collages, and where portraits go"),
    "Online matching" to (SkyIcon.Cloud to "StashDB portraits, your key, and how matches are picked"),
    "Thumbnails" to (SkyIcon.Movie to "Make, retry and clear the pictures of your videos"),
    "Advanced" to (SkyIcon.Settings to "Clear looked-up portraits, reset artwork or thumbnails"),
)

private const val ARTWORK_OFF = "Artwork is off. Turn it on in Automatic artwork."
private const val ALLOW_FIRST = "Allow internet portraits in Online matching first."

/** The kinds of folder a portrait lookup fills. */
private val FOLDER_KINDS = listOf(ArtworkScope.SMB_FOLDER, ArtworkScope.VIRTUAL_FOLDER, ArtworkScope.CUSTOM_FOLDER)

/**
 * Settings › Artwork, as on Android: Review matches opens the review window, and four parts hold the rest. Automatic
 * artwork has the default covers, collage size and where portraits go; Online matching the internet portraits (only
 * after consent, with your own StashDB key); Thumbnails the video pictures; Advanced the search words and the resets.
 * [nav] says which part is open.
 */
@Composable
internal fun ArtworkPage(library: LibraryModel, organizer: Organizer, portraits: PortraitLookup, nav: SettingsNavigation) {
    val art = LocalCovers.current?.artwork ?: return
    val theme = LocalSkyTheme.current
    val scope = rememberCoroutineScope()
    var consentAsk by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    when (nav.part) {
        null -> ArtworkParts(art, portraits, nav) { reviewing = true }
        "Automatic artwork" -> AutomaticArtwork(art)
        "Online matching" -> OnlineMatching(art, library, organizer, portraits, { consentAsk = true }) { message = it }
        "Thumbnails" -> ThumbnailsCard(library) { message = it }
        else -> AdvancedArtwork(art) { confirm = it }
    }
    message?.let { Text(it, color = theme.accent, style = MaterialTheme.typography.bodyMedium) }

    if (consentAsk) {
        ConfirmDialog(
            "Allow internet portraits?",
            "SkyWing will send folder and video names to StashDB (or your own address) to find performer portraits. " +
                "StashDB lists adult performers, so results can be adult content. Your key and file paths are never sent.",
            "Allow",
            onDismiss = { consentAsk = false },
        ) { art.updateSettings { it.copy(adultConsent = true) } }
    }
    confirm?.let { what ->
        ConfirmDialog(
            when (what) {
                "all" -> "Reset all artwork?"
                "videos" -> "Reset all thumbnails?"
                else -> "Clear looked-up portraits?"
            },
            when (what) {
                "all" -> "Every cover, collage and portrait of your folders, chosen or found, is removed. Folders go back to their automatic covers. Pictures chosen for videos are kept."
                "videos" -> "Every picture, frame and moving cover you chose for a video is removed, and its automatic thumbnail shows again. Folder covers are kept."
                else -> "Portraits found by lookups are removed. Covers you chose by hand stay."
            },
            if (what == "fetched") "Clear" else "Reset",
            onDismiss = { confirm = null },
        ) {
            scope.launch {
                val count = when (what) {
                    "all" -> art.clearFolderArtwork()
                    "videos" -> art.clearVideoArtwork()
                    else -> art.clearFetchedPortraits()
                }
                message = if (count > 0) "$count removed." else "Nothing to remove."
            }
        }
    }
    if (reviewing) ReviewSuggestionsWindow(art, portraits, organizer, library) { reviewing = false }
}

/** A card of settings, with its heading when it has one. */
@Composable
private fun ArtCard(title: String?, content: @Composable () -> Unit) {
    val theme = LocalSkyTheme.current
    Column(Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        title?.let { Text(it, color = theme.ink, style = MaterialTheme.typography.titleMedium) }
        content()
    }
}

@Composable
private fun Note(text: String) = Text(text, color = LocalSkyTheme.current.muted, style = MaterialTheme.typography.bodySmall)

/**
 * The Artwork page itself (board 7): a line for each lookup or thumbnail run with its Stop, then Review matches (with
 * how many wait; it can't open when none do) and the four parts. After Back the part you came from has the focus.
 */
@Composable
private fun ArtworkParts(art: ArtworkRepository, portraits: PortraitLookup, nav: SettingsNavigation, onReview: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    val requesters = remember { ARTWORK_PARTS.associateWith { FocusRequester() } }
    val returnTo = nav.returnTo
    LaunchedEffect(returnTo) {
        val requester = requesters[returnTo] ?: return@LaunchedEffect
        nav.focusReturn(requester)
    }
    portraits.progress?.let { (done, all) -> StatusLine("Looking up portraits: $done of $all") { portraits.cancel() } }
    // Thumbnails are made by a background job that Compose can't watch: look again each second while it runs.
    var thumbnails by remember { mutableStateOf(ThumbnailStore.working) }
    LaunchedEffect(thumbnails) {
        while (thumbnails) {
            delay(1_000)
            thumbnails = ThumbnailStore.working
        }
    }
    if (thumbnails) StatusLine("Making thumbnails in the background") { ThumbnailStore.stop(); thumbnails = false }

    val on = art.settings.enabled
    val waiting = remember(art.revision) { art.reviewQueue().size }
    Column(Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(vertical = 4.dp)) {
        SettingAnchor("review-matches") {
            PartRow(
                SkyIcon.Visibility, "Review matches",
                when {
                    !on -> "Artwork is off"
                    waiting == 0 -> "Nothing to review"
                    else -> "Portraits waiting for your choice. Opens the review window."
                },
                badge = if (on && waiting > 0) "$waiting waiting" else null, end = SkyIcon.OpenInNew,
                enabled = on && waiting > 0, focus = null, onClick = onReview,
            )
        }
        ARTWORK_PARTS.forEach { part ->
            val (icon, line) = PART_LINES.getValue(part)
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(c.stroke))
            PartRow(icon, part, line, badge = null, end = SkyIcon.ChevronRight, enabled = true, focus = requesters.getValue(part)) {
                nav.openPart(part)
            }
        }
    }
}

/** One row of the Artwork page: an icon tile, the name, what it holds, a count when there is one, and where it leads. */
@Composable
private fun PartRow(icon: SkyIcon, title: String, line: String, badge: String?, end: SkyIcon, enabled: Boolean, focus: FocusRequester?, onClick: () -> Unit) {
    val c = LocalSkyTheme.current.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = maxOf(64.dp, LocalAdaptive.current.rowHeight))
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .skyClickable(onClick, enabled = enabled, role = Role.Button)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(SkyRadius.control)).background(c.accentSubtle), contentAlignment = Alignment.Center) {
            SkyIconView(icon, if (enabled) c.accent else c.textSecondary, size = 20.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = if (enabled) c.text else c.textSecondary, style = MaterialTheme.typography.bodyLarge)
            Text(line, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
        badge?.let {
            Text(
                it, color = c.onAccent, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clip(RoundedCornerShape(SkyRadius.control)).background(c.accent).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        SkyIconView(end, c.textSecondary, size = 18.dp)
    }
}

/** What is running, with its Stop. */
@Composable
private fun StatusLine(text: String, onStop: () -> Unit) {
    val theme = LocalSkyTheme.current
    Row(
        Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.card)).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text, color = theme.ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        SkyButton("Stop", onStop, primary = false, icon = SkyIcon.Stop)
    }
}

/**
 * Artwork › Automatic artwork: artwork on or off, the default cover of each kind of item, the collage size, and
 * whether folders and videos get portraits (which need internet portraits allowed first).
 */
@Composable
private fun AutomaticArtwork(art: ArtworkRepository) {
    val theme = LocalSkyTheme.current
    val s = art.settings
    ArtCard(null) {
        SettingAnchor("use-artwork") {
            SwitchRow("Use artwork", "Use covers you choose, moving covers, collages and portraits. Off shows plain video thumbnails.", s.enabled) { on ->
                art.updateSettings { it.copy(enabled = on) }
            }
        }
    }
    if (!s.enabled) return
    ArtCard("Default cover") {
        SettingAnchor("default-cover") {
            ArtworkScope.entries.forEach { kind ->
                SkyDropdown(kind.label, s.modeFor(kind).label, kind.defaultModes.map { it.label }) { index ->
                    art.updateSettings { it.withMode(kind, kind.defaultModes[index]) }
                }
            }
        }
        Note("A cover you choose for one item (Change cover in its menu) always wins over these defaults.")
    }
    ArtCard("Video collage tiles") {
        SettingAnchor("collage-tiles") {
            SkyChipBar((2..6).map { it.toString() }, s.collageTiles - 2, { i -> art.updateSettings { it.copy(collageTiles = i + 2) } })
        }
    }
    ArtCard("Portraits") {
        SettingAnchor("portraits-on-folders") {
            SwitchRow("Portraits on folders", "Folders get a performer portrait as their cover (their default becomes the internet portrait).", s.portraitsOnFolders, enabled = s.adultConsent) { on ->
                art.updateSettings { it.copy(portraitsOnFolders = on).withPortraitDefaults(folders = on, videos = false) }
            }
        }
        SettingAnchor("portraits-on-videos") {
            SwitchRow("Portraits on videos", "Videos use the portrait of their name (their default becomes the internet portrait).", s.portraitsOnVideos, enabled = s.adultConsent) { on ->
                art.updateSettings { it.copy(portraitsOnVideos = on).withPortraitDefaults(folders = false, videos = on) }
            }
        }
        if (!s.adultConsent) Text(ALLOW_FIRST, color = theme.accent, style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Artwork › Online matching: internet portraits (asked first), lookups after scans, your StashDB key and address, how
 * portraits are chosen for each kind of folder, and Look up portraits now with its progress and Stop.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnlineMatching(
    art: ArtworkRepository,
    library: LibraryModel,
    organizer: Organizer,
    portraits: PortraitLookup,
    onConsent: () -> Unit,
    onMessage: (String?) -> Unit,
) {
    val theme = LocalSkyTheme.current
    val s = art.settings
    if (!s.enabled) {
        Note(ARTWORK_OFF)
        return
    }
    ArtCard("Internet portraits") {
        Note("Performer portraits from StashDB, using your own API key. Only the names you search are sent. Nothing is sent until you allow it here.")
        SettingAnchor("allow-internet-portraits") {
            SwitchRow("Allow internet portraits", "Names may be sent to StashDB, which lists adult performers.", s.adultConsent) { on ->
                if (on) onConsent() else art.updateSettings { it.copy(adultConsent = false) }
            }
        }
        if (s.adultConsent) {
            SettingAnchor("look-up-after-scans") {
                SwitchRow("Look up after scans", "Find portraits in the background after the library changes.", s.autoFetchOnScan) { on ->
                    art.updateSettings { it.copy(autoFetchOnScan = on) }
                }
            }
        }
    }
    ArtCard("StashDB key") {
        var hasKey by remember { mutableStateOf(art.keys.has()) }
        var typed by remember { mutableStateOf("") }
        Note(if (hasKey) "A key is saved, encrypted for your Windows account." else "No key saved. Get one from your StashDB account page.")
        SettingAnchor("stashdb-key") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // No main button of its own: Enter only closes the touch keyboard (M5 spec 6.4).
                SkyField(typed, { typed = it }, "API key", Modifier.weight(1f), secret = true, enter = EnterAction.Done(true) {})
                SkyButton("Save", {
                    hasKey = art.keys.save(typed)
                    onMessage(if (hasKey) "Key saved." else "The key couldn't be saved.")
                    typed = ""
                }, enabled = typed.isNotBlank())
                SkyButton("Remove", { art.keys.clear(); hasKey = false; onMessage("Key removed.") }, enabled = hasKey, primary = false)
            }
        }
        var endpoint by remember { mutableStateOf(s.customEndpoint) }
        Note("Optional: your own StashDB-compatible address (https). Empty uses stashdb.org.")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkyField(endpoint, { endpoint = it }, "https://…/graphql", Modifier.weight(1f), enter = EnterAction.Done(true) {})
            SkyButton("Use", {
                val text = endpoint.trim()
                if (text.isEmpty() || EndpointPolicy.isAllowed(text)) {
                    art.updateSettings { it.copy(customEndpoint = text) }
                    onMessage(if (text.isEmpty()) "Using stashdb.org." else "Address saved.")
                } else {
                    onMessage("That address isn't allowed. Use an https address.")
                }
            }, primary = false)
        }
    }
    if (s.adultConsent) {
        ArtCard("How portraits are chosen") {
            SettingAnchor("how-portraits-are-chosen") {
                FOLDER_KINDS.forEach { kind ->
                    Text(kind.label, color = theme.ink, style = MaterialTheme.typography.bodyMedium)
                    SkyChipBar(PortraitSelection.entries.map { it.label }, s.selectionFor(kind).ordinal, { i ->
                        art.updateSettings { it.withSelection(kind, PortraitSelection.entries[i]) }
                    })
                    Note(s.selectionFor(kind).detail)
                }
            }
        }
    }
    ArtCard("Look up portraits") {
        val progress = portraits.progress
        if (progress != null) {
            Text("Looking up ${progress.first} of ${progress.second}…", color = theme.ink, style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(
                progress = { if (progress.second == 0) 0f else progress.first.toFloat() / progress.second },
                modifier = Modifier.fillMaxWidth(),
                color = theme.accent,
            )
        }
        portraits.note?.let { Note(it) }
        SettingAnchor("look-up-portraits") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (progress == null) {
                    SkyButton("Look up portraits now", {
                        onMessage(
                            when {
                                !(s.portraitsOnFolders || s.portraitsOnVideos) -> "Turn on Portraits on folders or Portraits on videos first (Automatic artwork)."
                                !art.keys.has() -> "Save your StashDB API key first (StashDB key, above)."
                                FOLDER_KINDS.none(s::portraitLookupWanted) ->
                                    "Nothing to look up: set a default cover to Internet performer portrait, and choose Automatic or Manual instead of Custom."
                                else -> {
                                    portraits.start(forced = true) { lookupTargets(library.all, organizer.data) }
                                    null
                                }
                            },
                        )
                    }, enabled = s.adultConsent, icon = SkyIcon.Search)
                } else {
                    SkyButton("Stop", { portraits.cancel() }, primary = false, icon = SkyIcon.Stop)
                }
            }
        }
    }
}

/**
 * Artwork › Advanced: the words a lookup searches with, Clear looked-up portraits, and Reset your choices (each asks
 * first through [onConfirm]: "fetched", "all" or "videos"). The resets work with artwork off too.
 */
@Composable
private fun AdvancedArtwork(art: ArtworkRepository, onConfirm: (String) -> Unit) {
    val theme = LocalSkyTheme.current
    val s = art.settings
    if (s.enabled) {
        ArtCard("Matching") {
            SettingAnchor("videos-first-name") {
                SwitchRow("Videos: first name only", "Search with the part of the file name before the first comma or hyphen.", s.videoUseFirstName, enabled = s.adultConsent) { on ->
                    art.updateSettings { it.copy(videoUseFirstName = on) }
                }
            }
            SettingAnchor("folders-whole-name") {
                SwitchRow("Folders: whole name", "Search with the whole folder name.", s.folderUseWholeName, enabled = s.adultConsent) { on ->
                    art.updateSettings { it.copy(folderUseWholeName = on) }
                }
            }
            if (!s.adultConsent) Text(ALLOW_FIRST, color = theme.accent, style = MaterialTheme.typography.bodySmall)
        }
        ArtCard("Looked-up portraits") {
            Note("Portraits that were found, and covers you chose, are never replaced by a later lookup. Clear them here, or change one in its Change cover.")
            SettingAnchor("clear-looked-up") {
                Row { SkyButton("Clear looked-up portraits", { onConfirm("fetched") }, primary = false) }
            }
        }
    } else {
        Note(ARTWORK_OFF)
    }
    ArtCard("Reset your choices") {
        Note("Covers, portraits and pictures you chose stay saved, even for folders and videos you take out, and come back when they return. Reset them here. Nothing on your drive changes.")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingAnchor("reset-artwork") {
                SkyButton("Reset artwork", { onConfirm("all") }, primary = false, icon = SkyIcon.Delete)
            }
            SettingAnchor("reset-thumbnails") {
                SkyButton("Reset thumbnails", { onConfirm("videos") }, primary = false, icon = SkyIcon.Delete)
            }
        }
    }
}

/**
 * Turning portraits on makes the internet portrait the default cover of that kind of item (when it still shows the
 * existing cover), so a lookup has something to fill. Other defaults the user picked are kept.
 */
private fun ArtworkSettings.withPortraitDefaults(folders: Boolean, videos: Boolean): ArtworkSettings {
    var next = this
    if (folders) {
        FOLDER_KINDS.forEach { kind ->
            if (next.modeFor(kind) == ArtworkMode.EXISTING) next = next.withMode(kind, ArtworkMode.PORTRAIT)
        }
    }
    if (videos && next.videoMode == ArtworkMode.EXISTING) next = next.withMode(ArtworkScope.VIDEO, ArtworkMode.PORTRAIT)
    return next
}

/** Artwork › Thumbnails, as on Android: how many are ready, waiting or failed, and Generate, Retry failed and Clear cache. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThumbnailsCard(library: LibraryModel, onMessage: (String) -> Unit) {
    val theme = LocalSkyTheme.current
    var showFailed by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    val videos = remember(library.all) { library.all.map { it.file to it.modified } }
    val stats by produceState<ThumbnailStore.Stats?>(null, videos, tick) {
        while (true) {
            value = withContext(Dispatchers.IO) { ThumbnailStore.stats(videos) }
            delay(3_000)
        }
    }
    Column(Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.panel)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val s = stats
        if (s == null) {
            Text("Counting…", color = theme.muted, style = MaterialTheme.typography.bodyMedium)
        } else {
            Text("${s.ready} ready  ·  ${s.waiting} waiting  ·  ${s.failed.size} failed", color = theme.ink, style = MaterialTheme.typography.bodyMedium)
            val all = (s.ready + s.waiting + s.failed.size).coerceAtLeast(1)
            if (ThumbnailStore.working && s.waiting > 0) {
                LinearProgressIndicator(progress = { s.ready.toFloat() / all }, modifier = Modifier.fillMaxWidth(), color = theme.accent)
            }
        }
        Text("Made in the background, cards on screen first. Each one is a frame about a tenth of the way into the video.", color = theme.muted, style = MaterialTheme.typography.bodySmall)
        SettingAnchor("thumbnails") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkyButton("Generate", { ThumbnailStore.prefetch(videos); onMessage("Making thumbnails in the background."); tick++ }, enabled = (s?.waiting ?: 0) > 0, icon = SkyIcon.Image)
                SkyButton("Retry failed", { ThumbnailStore.retryFailed(); ThumbnailStore.prefetch(videos); tick++ }, enabled = (s?.failed?.size ?: 0) > 0, primary = false)
                SkyButton("Clear cache", { onMessage("${ThumbnailStore.clearCache()} thumbnails deleted. They are made again when shown."); tick++ }, primary = false)
                if (ThumbnailStore.working) SkyButton("Stop", { ThumbnailStore.stop(); tick++ }, primary = false, icon = SkyIcon.Stop)
            }
        }
        if (s != null && s.failed.isNotEmpty()) {
            SkyButton(if (showFailed) "Hide failed thumbnails" else "View failed thumbnails", { showFailed = !showFailed }, primary = false)
            if (showFailed) s.failed.take(200).forEach { file ->
                val stamp = videos.firstOrNull { it.first.path.equals(file.path, true) }?.second ?: 0L
                Text(file.path + " — " + ThumbnailStore.failureReason(file, stamp).orEmpty(), color = theme.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
