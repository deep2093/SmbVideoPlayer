package com.skywing.desktop

import com.skywing.desktop.ui.theme.LineShape
import com.skywing.desktop.ui.theme.SkyRadius
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.skywing.desktop.artwork.ArtworkRepository
import com.skywing.desktop.artwork.EndpointPolicy
import com.skywing.desktop.artwork.PerformerCandidate
import com.skywing.desktop.artwork.PortraitLookup
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Where a folder waiting in Review suggestions is (canvas board 4): [crumbs] ("Virtual folders › Folder name › Actor
 * name"), its [videos], the folders they are in ([readsFrom]: one path, or the first and how many more) and the
 * folder Show in File Explorer opens.
 */
internal data class ReviewPlace(
    val crumbs: List<String>,
    val videos: List<WindowsMediaEntry>,
    val readsFrom: String?,
    val folder: String?,
)

/**
 * Finds [key]'s folder in [data] and its videos in [all]: a Custom folder (own:, match:), a Virtual folder or one of its
 * subfolders (vset:), a name found in the video names (virtual:, shown under the first Virtual folder that has it), or
 * a drive folder (original:, with its path as it is written, not the key's lower case).
 */
internal fun reviewPlace(key: String, data: OrganizerData, all: List<WindowsMediaEntry>): ReviewPlace {
    val kind = key.substringBefore(':')
    val rest = key.substringAfter(':')
    val rules = data.prefs.virtualRules
    fun setVideos(set: VirtualSet) = FolderLogic.members(set.folders + set.directFolders, set.files + set.directFiles, all)
    // As on the Folders page: videos shown directly on the folder's own page are not in its subfolders.
    fun groups(set: VirtualSet): List<VirtualGroup> {
        val direct = FolderLogic.members(set.directFolders, set.directFiles, all).map { it.path.lowercase(Locale.ROOT) }.toSet()
        return FolderLogic.buildGroups(set, setVideos(set).filterNot { it.path.lowercase(Locale.ROOT) in direct }, rules, data.assignments)
    }
    val found: Pair<List<String>, List<WindowsMediaEntry>>? = when (kind) {
        "own" -> data.own.firstOrNull { it.id == rest }?.let { listOf("Custom folders", it.name) to FolderLogic.members(it.folders, it.files, all) }
        "match" -> data.match.firstOrNull { it.id == rest }?.let { listOf("Custom folders", it.name) to FolderLogic.matchVideos(it, all) }
        "vset" -> {
            val identity = rest.substringAfter(':', "")
            data.sets.firstOrNull { it.id == rest.substringBefore(':') }?.let { set ->
                if (identity.isEmpty()) listOf("Virtual folders", set.name) to setVideos(set)
                else groups(set).firstOrNull { it.identity == identity }?.let { listOf("Virtual folders", set.name, it.title) to it.videos }
            }
        }
        "virtual" -> {
            val hit = data.sets.sortedBy { it.name.lowercase(Locale.ROOT) }
                .firstNotNullOfOrNull { set -> groups(set).firstOrNull { it.identity == rest }?.let { set to it } }
            val crumbs = hit?.let { (set, group) -> listOf("Virtual folders", set.name, group.title) }
                ?: listOf("Names in your videos", FolderLogic.groupTitle(rest))
            crumbs to FolderLogic.groupByNames(all, rules, data.assignments)[rest].orEmpty()
        }
        "original" -> {
            val videos = all.filter { it.file.parent?.trimEnd('\\')?.lowercase(Locale.ROOT) == rest }
            listOf("Files and drives", videos.firstOrNull()?.file?.parent ?: rest) to videos
        }
        else -> null
    }
    val (crumbs, videos) = found ?: (listOf(rest) to emptyList())
    val folders = videos.mapNotNull { it.file.parent }.distinctBy { it.lowercase(Locale.ROOT) }
    val readsFrom = when (folders.size) {
        0 -> null
        1 -> folders[0]
        else -> "${folders[0]} and ${folders.size - 1} more ${if (folders.size == 2) "folder" else "folders"}"
    }
    return ReviewPlace(crumbs, videos, readsFrom, folders.firstOrNull())
}

/**
 * The window's place in its queue this time it is open: Skip keeps a folder for later (after the others, then in the
 * order skipped), Use this and None of these finish it and move the count on.
 */
@Stable
internal class ReviewSession {
    private var handled by mutableIntStateOf(0)
    private var later by mutableStateOf(emptyList<String>())

    fun current(queue: List<String>): String? = queue.firstOrNull { it !in later } ?: later.firstOrNull { it in queue }

    fun skip(key: String) {
        later = later - key + key
    }

    fun finished(key: String) {
        handled++
        later = later - key
    }

    /** "1 of 12 waiting": the folder shown and how many there are with those already done. */
    fun countText(queue: List<String>): String = "${handled + 1} of ${handled + queue.size} waiting"

    fun progress(queue: List<String>): Float = handled.toFloat() / (handled + queue.size).coerceAtLeast(1)
}

/** What a key does in Review matches. */
internal sealed interface ReviewKey {
    data class Use(val index: Int) : ReviewKey
    data object Skip : ReviewKey
    data object Close : ReviewKey
}

/**
 * A person card without its photo, at its tallest: 8 dp padding twice, two 8 dp gaps, the name and note on two lines
 * each with the source (92 dp), and Use this at touch height (44 dp).
 */
private val PERSON_CARD_REST = 168.dp

private val NUMBER_KEYS = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)
private val NUMPAD_KEYS = listOf(Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4, Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9)

/** 1-9 uses that person (when there is one), S skips, Esc closes; null for any other key. */
internal fun reviewKeyAction(key: Key, people: Int): ReviewKey? {
    val number = NUMBER_KEYS.indexOf(key).takeIf { it >= 0 } ?: NUMPAD_KEYS.indexOf(key).takeIf { it >= 0 }
    return when {
        number != null -> if (number < people) ReviewKey.Use(number) else null
        key == Key.S -> ReviewKey.Skip
        key == Key.Escape -> ReviewKey.Close
        else -> null
    }
}

/** Up to four of [videos], spread over the list, for the frames. */
private fun framesOf(videos: List<WindowsMediaEntry>): List<WindowsMediaEntry> =
    if (videos.size <= 4) videos else (0 until 4).map { videos[it * videos.size / 4] }

/**
 * Review suggestions (Settings › Artwork), the bigger window (owner, 2026-11-30, canvas board 4): up to 1488 × 880 dp
 * (92 % × 85 % of the window). One folder at a time: where it is and what it reads, frames from up to four of its
 * videos, and the people found for it, numbered, each with Use this. None of these forgets them (no more suggestions
 * by itself), Skip leaves the folder for later in this session, Search again… looks under another name. Nothing
 * changes until a person is chosen.
 */
@Composable
internal fun ReviewSuggestionsWindow(
    art: ArtworkRepository,
    portraits: PortraitLookup,
    organizer: Organizer,
    library: LibraryModel,
    onDismiss: () -> Unit,
) {
    val theme = LocalSkyTheme.current
    val scope = rememberCoroutineScope()
    val session = remember { ReviewSession() }
    val queue = remember(art.revision) { art.reviewQueue().map { it.key } }
    val key = session.current(queue)
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    val trusted = remember(art.settings.customEndpoint) { EndpointPolicy.hostOf(art.settings.customEndpoint) }
    val people = if (key == null) emptyList() else art.suggestions(key).take(NUMBER_KEYS.size)
    // Skip with one folder waiting would only show it again.
    val canSkip = queue.size > 1
    val place by produceState<ReviewPlace?>(null, key, organizer.data, library.all) {
        // The folder before's place goes at once, not when this one's is found.
        value = null
        value = key?.let { k -> withContext(Dispatchers.Default) { reviewPlace(k, organizer.data, library.all) } }
    }

    fun choose(candidate: PerformerCandidate) {
        val k = key ?: return
        if (busy) return
        busy = true
        scope.launch {
            try {
                when (val outcome = portraits.apply(k, candidate)) {
                    PortraitLookup.Outcome.Applied -> { message = null; session.finished(k) }
                    // Nothing was saved (no connection, the key): the folder stays, to try again.
                    is PortraitLookup.Outcome.Failed -> message = outcome.failure.message
                    // The photo couldn't be read or saved. A folder the lookup set aside has left the queue and counts
                    // as done; one still waiting (the save failed) stays, to try again.
                    else -> if (art.reviewQueue().any { it.key == k }) {
                        message = "That photo couldn't be saved. Try again, or pick another person."
                    } else {
                        message = "That photo couldn't be used, so the folder keeps its picture."
                        session.finished(k)
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    // The window takes the keyboard when it opens, and again when Search again closes, so 1-9, S and Esc work at once.
    val focus = remember { FocusRequester() }
    LaunchedEffect(searching) {
        if (searching) return@LaunchedEffect
        repeat(FOCUS_TRIES) {
            if (tookFocus(focus)) return@LaunchedEffect
            withFrameNanos {}
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth(0.92f).widthIn(max = 1488.dp).fillMaxHeight(0.85f).heightIn(max = 880.dp)
                .skyPanel(RoundedCornerShape(SkyRadius.panel), theme.menu)
                .focusRequester(focus).focusable()
                .onPreviewKeyEvent { event ->
                    val plain = !event.isAltPressed && !event.isCtrlPressed && !event.isShiftPressed && !event.isMetaPressed
                    if (event.type != KeyEventType.KeyDown || !plain || searching) return@onPreviewKeyEvent false
                    when (val action = reviewKeyAction(event.key, people.size)) {
                        is ReviewKey.Use -> { choose(people[action.index]); true }
                        ReviewKey.Skip -> { if (canSkip) key?.let(session::skip); key != null }
                        ReviewKey.Close -> { onDismiss(); true }
                        null -> false
                    }
                }
                .padding(horizontal = 30.dp, vertical = 26.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Review matches", color = theme.ink, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    if (key != null) {
                        Text(
                            session.countText(queue), color = theme.ink, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(SkyRadius.control)).background(theme.accent.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 2.dp),
                        )
                    }
                    Box(Modifier.weight(1f))
                    SkyIconButton(SkyIcon.Close, "Close", onDismiss)
                }
                if (key != null) {
                    LinearProgressIndicator(
                        progress = { session.progress(queue) }, color = theme.accent, trackColor = theme.colors.control,
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(LineShape),
                    )
                }
            }
            if (key == null) {
                EmptyNote("No suggestions left. New ones come with the next portrait lookup.", Modifier.weight(1f))
            } else {
                val shown = place
                Row(
                    Modifier.fillMaxWidth().skyPanel(RoundedCornerShape(SkyRadius.card)).padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SkyIconView(SkyIcon.Folder, theme.muted, size = 22.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            shown?.crumbs?.joinToString(" › ") ?: "Finding the folder…", color = theme.ink,
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (shown != null) {
                            Text(
                                listOfNotNull(shown.readsFrom?.let { "Reads from $it" }, if (shown.videos.size == 1) "1 video" else "${shown.videos.size} videos").joinToString(" · "),
                                color = theme.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    SkyButton(
                        "Show in File Explorer", { shown?.folder?.let { showInExplorer(File(it), select = false) } },
                        primary = false, enabled = shown?.folder != null,
                    )
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // The frames take up to 40 % of the width, so a narrow window keeps room for the people.
                val framesWidth = minOf(470.dp, maxWidth * 0.4f)
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
                    Column(Modifier.width(framesWidth).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("From this folder's videos", color = theme.ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        val frames = framesOf(shown?.videos.orEmpty())
                        if (frames.isEmpty()) {
                            Text(if (shown == null) "Loading…" else "No videos found for this folder.", color = theme.muted, style = MaterialTheme.typography.bodySmall)
                        } else {
                            frames.chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    pair.forEach { video ->
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Thumb(video.file, video.modified, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(SkyRadius.card)))
                                            Text(video.file.name, color = theme.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (pair.size == 1) Box(Modifier.weight(1f))
                                }
                            }
                            Text("A frame from up to four of the folder's videos, to help you see who it is.", color = theme.muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Who is this?", color = theme.ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("Nothing changes until you choose.", color = theme.muted, style = MaterialTheme.typography.bodySmall)
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                        // The first row of people fits whole, Use this included: the photo takes the height that is
                        // left, and the card is as wide as a 3:4 photo of that height (never narrower than 140 dp).
                        val photoHeight = (maxHeight - PERSON_CARD_REST).coerceAtLeast(96.dp)
                        val cardWidth = maxOf(photoHeight * 0.75f + 16.dp, 140.dp).coerceAtMost(maxWidth)
                        // As many cards to a row as fit. The cards in a row take the tallest one's height and keep Use
                        // this at the bottom, so the buttons stay in line when one person has a note or a long name
                        // (owner's picture review, 2026-11-30).
                        val perRow = ((maxWidth + 16.dp) / (cardWidth + 16.dp)).toInt().coerceAtLeast(1)
                        val rows = rememberLazyListState()
                        LazyColumn(Modifier.fingerScroll(rows), state = rows, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            itemsIndexed(people.chunked(perRow), key = { _, row -> row.joinToString("|") { it.providerId + ":" + it.performerId } }) { rowIndex, row ->
                            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.forEachIndexed { column, candidate ->
                                val index = rowIndex * perRow + column
                                Column(
                                    Modifier.width(cardWidth).fillMaxHeight().skyPanel(RoundedCornerShape(SkyRadius.card)).padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(Modifier.fillMaxWidth().height(photoHeight).clip(RoundedCornerShape(SkyRadius.inner(SkyRadius.card, 8.dp)))) {
                                        RemoteThumb(candidate.previewUrl, trusted, Modifier.fillMaxSize())
                                        Text(
                                            "${index + 1}", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(SkyRadius.control))
                                                .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                    Column(Modifier.weight(1f).padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(candidate.name, color = theme.ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        candidate.disambiguation?.takeIf { it.isNotBlank() }?.let {
                                            Text(it, color = theme.muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(candidate.providerName, color = theme.muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                    }
                                    SkyButton("Use this", { choose(candidate) }, Modifier.fillMaxWidth(), primary = false, enabled = !busy)
                                }
                            }
                            }
                            }
                        }
                        }
                    }
                }
                }
            }
            message?.let { Text(it, color = theme.accent, style = MaterialTheme.typography.bodySmall) }
            Box(Modifier.fillMaxWidth().height(1.dp).background(theme.muted.copy(alpha = 0.25f)))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (key != null) {
                    SkyButton("None of these", {
                        // The count moves on once it is saved, so the folder never counts twice.
                        busy = true
                        scope.launch {
                            try {
                                art.skipSuggestions(key)
                                session.finished(key)
                            } finally {
                                busy = false
                            }
                        }
                    }, primary = false, enabled = !busy)
                    SkyButton("Search again…", { searching = true }, primary = false, enabled = !busy)
                }
                Text(
                    // No-break spaces inside each key's words, so a narrow window wraps the line only between keys.
                    if (key != null) "1–9 use that person  ·  S skip  ·  Esc close" else "Esc close",
                    color = theme.muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                )
                if (key != null) SkyButton("Skip", { session.skip(key) }, primary = false, enabled = !busy && canSkip)
                SkyButton("Close", onDismiss, primary = false)
            }
        }
    }
    if (searching && key != null) {
        NameDialog(
            "Search again", place?.crumbs?.lastOrNull().orEmpty(), "Search",
            onDismiss = { searching = false },
            onConfirm = { name ->
                busy = true
                scope.launch {
                    try {
                        message = when (val outcome = portraits.searchAgain(key, name)) {
                            PortraitLookup.Outcome.Suggested -> null
                            is PortraitLookup.Outcome.Failed -> outcome.failure.message
                            PortraitLookup.Outcome.Skipped -> "Portrait lookup is off for this kind of folder, or you chose its picture."
                            else -> "Nothing found for $name."
                        }
                    } finally {
                        busy = false
                    }
                }
            },
            hint = "Look for this folder's person under another name. The name is sent to StashDB (or your own address).",
        )
    }
}
