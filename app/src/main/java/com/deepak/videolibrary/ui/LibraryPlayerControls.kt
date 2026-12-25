package com.deepak.videolibrary.ui

import android.text.format.DateUtils
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Player overlay (redesigned 14 Nov 2026). Soft dark gradients at the top and bottom instead of solid bars.
 *
 * - Top: back, the title, then what is used least (owner, 2026-12-21): lock, queue, and the menu ([PlayerMenu]: audio and
 *   subtitles, picture in picture, reset zoom). On a narrow screen the title has a line of its own under them.
 * - Middle: one row for moving through the video: back 10 s, play/pause, forward 10 s, with previous and next when the
 *   queue has more than one video.
 * - Bottom: elapsed time, a slim seek bar, total (tap it for time left); under it one row of small buttons (60 fps,
 *   speed, zoom, rotate): icons, or a short word for speed (design phase, owner 2026-12-14); at their right end Quality,
 *   while the film plays from the server.
 *
 * Shared presentation only: ExoPlayer and VLC retain their own playback and lifecycle logic.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryPlayerControls(
    title: String,
    position: Long,
    duration: Long,
    isPlaying: Boolean,
    canPlay: Boolean = true,
    canPrevious: Boolean = false,
    canNext: Boolean = false,
    queueLabel: String? = null,
    /** "Fit", "Crop"...: said by a screen reader; the button itself is a crop sign (owner, 2026-12-21). */
    aspectLabel: String? = null,
    onBack: () -> Unit,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
    onOptions: () -> Unit,
    onAspect: () -> Unit = {},
    onRotate: (() -> Unit)? = null,
    onQueue: (() -> Unit)? = null,
    smoothOn: Boolean = false,
    onSmooth: (() -> Unit)? = null,
    /** "1×", "1.5×"...: shown on the speed button, which only appears with [onSpeed]. */
    speedLabel: String? = null,
    onSpeed: (() -> Unit)? = null,
    /** Locks the screen against touches (the player shows its own unlock button). */
    onLock: (() -> Unit)? = null,
    onInteraction: () -> Unit = {},
    /** The Quality button, at the right end of the bottom row; told whether there is room for its arrow. */
    quality: (@Composable (wide: Boolean) -> Unit)? = null,
    /** While attached: the server's still at a moment, shown above the thumb while dragging (Phase 3B, D-108). */
    stillAt: (suspend (Long) -> android.graphics.Bitmap?)? = null,
    /** Told where the top bar, the middle buttons and the timeline lie, so that the player's note finds its place between them. */
    places: PlayerControlPlaces = PlayerControlPlaces.shared,
    /** What the controls keep clear of: the screen's bars, a camera hole, round corners. */
    insets: WindowInsets = WindowInsets.safeDrawing,
) {
    var scrubbing by remember(title) { mutableStateOf(false) }
    var fraction by remember(title) { mutableFloatStateOf(0f) }
    var still by remember(title) { mutableStateOf<android.graphics.Bitmap?>(null) }
    // While dragging, the still is asked at most every 100 ms, and only when the moment moved. The finger doesn't wait for one: the
    // newest that is there shows, and an older one never comes after it (D-176).
    LaunchedEffect(scrubbing, stillAt) {
        val source = stillAt ?: return@LaunchedEffect
        if (!scrubbing) {
            still = null
            return@LaunchedEffect
        }
        var asked = -1L
        var place = 0
        var shown = 0
        while (true) {
            val at = (fraction.toDouble() * duration).toLong()
            if (at != asked && duration > 0) {
                asked = at
                val number = ++place
                launch {
                    val picture = source(at) ?: return@launch
                    if (number > shown) {
                        shown = number
                        still = picture
                    }
                }
            }
            kotlinx.coroutines.delay(100)
        }
    }
    // Quick taps on -10 / +10 add up and the player jumps once, after the last tap (4 Nov 2026): every jump restarts
    // smoothing, and many in a row could stall playback for a few seconds.
    var pendingJump by remember(title) { mutableStateOf<Long?>(null) }
    val jumpScope = rememberCoroutineScope()
    var jumpJob by remember(title) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun jump(by: Long) {
        if (duration <= 0) return
        val target = ((pendingJump ?: position) + by).coerceIn(0L, duration)
        pendingJump = target
        jumpJob?.cancel()
        jumpJob = jumpScope.launch {
            kotlinx.coroutines.delay(JUMP_SETTLE_MS)
            pendingJump = null
            onSeek(target)
        }
    }
    val shownPosition = pendingJump ?: if (scrubbing) (fraction.toDouble() * duration).toLong() else position
    var showRemaining by remember { mutableStateOf(false) }
    val ink = Color.White
    val disabled = Color.White.copy(alpha = 0.35f)
    val accent = MaterialTheme.colorScheme.tertiary
    val studio = LocalLibraryTheme.current.studio
    val feedback = rememberStudioHaptics()
    val glass = playerGlassOn()
    val playInk = when {
        !canPlay -> disabled
        studio == null -> ink
        glass -> accent
        else -> studioInk(accent)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 560.dp
        val area = androidx.compose.ui.unit.IntSize(constraints.maxWidth, constraints.maxHeight)
        // Soft scrims instead of solid bars, so the picture stays visible behind the controls.
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(if (wide) 132.dp else 176.dp)
                .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))),
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(210.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000)))),
        )

        // Middle: everything for moving through the video, within reach of either thumb.
        Row(
            Modifier.align(Alignment.Center).onGloballyPositioned { places.middle(it, area) }.studioEnter(title),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (wide) 26.dp else 10.dp),
        ) {
            val queued = canPrevious || canNext
            // The painted face never changes the size of the touch target.
            if (queued) IconButton(enabled = canPrevious, onClick = { feedback?.tick(); onPrevious(); onInteraction() }, modifier = Modifier.size(48.dp).playerGlass(CircleShape, lit = canPrevious)) {
                Icon(Icons.Filled.SkipPrevious, "Previous video", tint = if (canPrevious) ink else disabled, modifier = Modifier.size(30.dp))
            }
            IconButton(enabled = duration > 0, onClick = { feedback?.tick(); jump(-10_000L); onInteraction() }, modifier = Modifier.size(56.dp).playerGlass(CircleShape, lit = duration > 0)) {
                Icon(Icons.Filled.Replay10, "Rewind 10 seconds", tint = if (duration > 0) ink else disabled, modifier = Modifier.size(36.dp))
            }
            IconButton(
                enabled = canPlay,
                onClick = { feedback?.toggle(!isPlaying); onTogglePlayback(); onInteraction() },
                // A solid high-contrast play disc when glass is disabled.
                modifier = Modifier.size(76.dp)
                    .then(when {
                        glass -> Modifier.playerGlass(CircleShape, lit = canPlay)
                        studio != null && canPlay -> Modifier.background(accent, CircleShape)
                        else -> Modifier.background(Color(0x73000000), CircleShape)
                    }),
            ) {
                Icon(
                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (isPlaying) "Pause" else "Play",
                    tint = playInk,
                    modifier = Modifier.size(46.dp).studioEnter(isPlaying),
                )
            }
            IconButton(enabled = duration > 0, onClick = { feedback?.tick(); jump(10_000L); onInteraction() }, modifier = Modifier.size(56.dp).playerGlass(CircleShape, lit = duration > 0)) {
                Icon(Icons.Filled.Forward10, "Forward 10 seconds", tint = if (duration > 0) ink else disabled, modifier = Modifier.size(36.dp))
            }
            if (queued) IconButton(enabled = canNext, onClick = { feedback?.tick(); onNext(); onInteraction() }, modifier = Modifier.size(48.dp).playerGlass(CircleShape, lit = canNext)) {
                Icon(Icons.Filled.SkipNext, "Next video", tint = if (canNext) ink else disabled, modifier = Modifier.size(30.dp))
            }
        }

        Column(
            Modifier.fillMaxSize().windowInsetsPadding(insets),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top: back, title, then lock, queue and options.
            Column(Modifier.onGloballyPositioned { places.top(it, area) }) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // Cinema Glass: round glass on each button's 40dp face (4dp inside its 48dp touch area), where the
                // button's own clip and ripple are, so taps land as before.
                IconButton(onClick = { feedback?.tap(); onBack() }, modifier = Modifier.playerGlass(CircleShape, inset = 4.dp)) { Icon(Icons.Filled.ArrowBack, "Back to library", tint = ink) }
                if (wide) PlayerTitle(title, queueLabel, Modifier.weight(1f).padding(horizontal = 4.dp)) else Spacer(Modifier.weight(1f))
                onLock?.let { callback ->
                    IconButton(onClick = { feedback?.tap(); callback() }, modifier = Modifier.playerGlass(CircleShape, inset = 4.dp)) { Icon(Icons.Filled.Lock, "Lock the screen against touches", tint = ink) }
                }
                onQueue?.let { callback ->
                    IconButton(onClick = { feedback?.tap(); callback(); onInteraction() }, modifier = Modifier.playerGlass(CircleShape, inset = 4.dp)) { Icon(Icons.Filled.QueuePlayNext, "Playback queue", tint = ink) }
                }
                IconButton(onClick = { feedback?.tap(); onOptions(); onInteraction() }, modifier = Modifier.playerGlass(CircleShape, inset = 4.dp)) { Icon(Icons.Filled.MoreVert, "Playback options", tint = ink) }
            }
            if (!wide) PlayerTitle(title, queueLabel, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }

            // Bottom: time, slim seek bar, time; then the small buttons.
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp)) {
                if (scrubbing) StillBubble(still, fraction)
                // The timeline's own row tells its place: the still above it comes and goes while a finger drags.
                Row(Modifier.fillMaxWidth().onGloballyPositioned { places.bottom(it, area) }, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        DateUtils.formatElapsedTime(shownPosition.coerceAtLeast(0) / 1000),
                        color = ink,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Slider(
                        value = if (scrubbing) fraction else if (duration <= 0) 0f else ((pendingJump ?: position).toDouble() / duration.coerceAtLeast(1)).coerceIn(0.0, 1.0).toFloat(),
                        onValueChange = { scrubbing = true; fraction = it; onInteraction() },
                        onValueChangeFinished = {
                            if (duration > 0) {
                                feedback?.tick()
                                onSeek((fraction.toDouble() * duration).toLong())
                            }
                            scrubbing = false
                            onInteraction()
                        },
                        enabled = duration > 0,
                        thumb = {
                            val target = if (scrubbing) 24.dp else 16.dp
                            val diameter = if (studio != null && LocalStudioMotion.current) {
                                animateDpAsState(target, spring(0.66f, 690f), label = "seek thumb").value
                            } else target
                            Box(Modifier.size(diameter).background(accent, CircleShape))
                        },
                        track = { state ->
                            // A slim line: played part in the accent colour, the rest translucent white.
                            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                                val y = size.height / 2
                                val played = size.width * state.value.coerceIn(0f, 1f)
                                drawLine(Color.White.copy(alpha = 0.3f), Offset(0f, y), Offset(size.width, y), strokeWidth = size.height, cap = StrokeCap.Round)
                                drawLine(accent, Offset(0f, y), Offset(played, y), strokeWidth = size.height, cap = StrokeCap.Round)
                            }
                        },
                        // A tall touch zone (56 dp) around the slim line, so it is easy to grab.
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp).heightIn(min = 56.dp)
                            .semantics { contentDescription = "Playback position" },
                    )
                    // Total length; tap to see the time left instead.
                    Text(
                        when {
                            duration <= 0 -> "--:--"
                            showRemaining -> "-" + DateUtils.formatElapsedTime((duration - shownPosition).coerceAtLeast(0) / 1000)
                            else -> DateUtils.formatElapsedTime(duration / 1000)
                        },
                        color = ink,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .clickable(onClickLabel = "Switch between total time and time left") { showRemaining = !showRemaining; feedback?.toggle(showRemaining); onInteraction() }
                            .padding(vertical = 6.dp),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        onSmooth?.let { callback ->
                            ControlButton(if (smoothOn) "60 fps smoothing is on" else "Turn on 60 fps smoothing", icon = Icons.Filled.Animation, text = "60", active = smoothOn) { callback(); onInteraction() }
                        }
                        if (onSpeed != null && speedLabel != null) {
                            ControlButton("Playback speed: $speedLabel", text = speedLabel) { onSpeed(); onInteraction() }
                        }
                        if (aspectLabel != null) {
                            ControlButton("Zoom and aspect ratio: $aspectLabel", icon = Icons.Filled.Crop) { onAspect(); onInteraction() }
                        }
                        if (onRotate != null) {
                            ControlButton("Rotate screen", icon = Icons.Filled.ScreenRotation) { onRotate(); onInteraction() }
                        }
                    }
                    quality?.let { button -> Box(Modifier.padding(start = 4.dp)) { button(wide) } }
                }
            }
        }
    }
}

/** The film's name, and "1 / 5" in a queue. */
@Composable
private fun PlayerTitle(title: String, queueLabel: String?, modifier: Modifier) {
    Column(modifier) {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White, style = MaterialTheme.typography.titleMedium)
        queueLabel?.let { Text(it, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelSmall) }
    }
}

/**
 * What the player's three-dot button opens (owner, 2026-12-21): only what belongs to this film, now. The settings that were
 * here are in Settings, Player. [onPip] is null where the device has no picture in picture.
 */
@Composable
internal fun PlayerMenu(onTracks: () -> Unit, onPip: (() -> Unit)?, onResetZoom: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.width(IntrinsicSize.Max)) {
        PlayerMenuRow("Audio and subtitles", onTracks)
        onPip?.let { PlayerMenuRow("Picture in picture", it) }
        PlayerMenuRow("Reset zoom", onResetZoom)
    }
}

@Composable
private fun PlayerMenuRow(words: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = hapticClick(onClick)).padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(words, color = Color.White, style = MaterialTheme.typography.bodyLarge) }
}

/**
 * A small button under the seek bar: an icon, a short word for a setting with a value (speed), or both (60 fps);
 * no pill, a white disc only when [active]. [after]: a small sign behind the word. 44 dp, so it stays easy to tap.
 */
@Composable
internal fun ControlButton(description: String, icon: ImageVector? = null, text: String? = null, active: Boolean = false, after: ImageVector? = null, onClick: () -> Unit) {
    val theme = LocalLibraryTheme.current
    val fill = theme.playbackAccent
    val tint = if (active) studioInk(fill) else Color.White
    Box(
        Modifier.heightIn(min = 44.dp).widthIn(min = 44.dp).clip(RoundedCornerShape(50))
            .then(if (active) Modifier.background(fill) else Modifier.playerGlass(RoundedCornerShape(50)))
            .clickable(role = Role.Button, onClick = hapticClick(onClick))
            .semantics { contentDescription = description }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.studioEnter(active), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (icon != null) Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(if (text != null) 18.dp else 22.dp))
            if (text != null) Text(text, color = tint, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            if (after != null) Icon(after, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
    }
}

/** How long after the last -10 / +10 tap the player jumps. */
private const val JUMP_SETTLE_MS = 450L
