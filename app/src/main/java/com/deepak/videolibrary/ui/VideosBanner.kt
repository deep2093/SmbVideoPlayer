package com.deepak.videolibrary.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontVariation
import com.deepak.videolibrary.R
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.data.VideoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/*
 * The Videos banner (owner, 2026-12-15): up to five videos from the folders ticked in Settings > Videos banner, shown
 * large at the top of Videos. Swipe it or tap a dot to turn; the white button plays what is showing. Its words are set
 * as cinema lettering from the matched title, or from the file's name when there is no match.
 */

/** Names the banner for tests and for the page it lies on. */
internal const val BANNER_TAG = "videos banner"

/** The page behind the picture's lower edge, the same near-black in every theme so white lettering always reads. */
private val BannerBase = Color(0xFF0A0A0E)

/** The play button's words and symbol, as in the mockup. */
private val PlayInk = Color(0xFF111216)

@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun VideosBanner(
    vm: LibraryViewModel,
    videos: List<VideoEntity>,
    showText: Boolean,
    modifier: Modifier = Modifier,
    /**
     * On the Videos page: from edge to edge and up behind the top bar, with no edge of its own: its picture fades
     * into the page below it (owner, 2026-12-16: "banner doesnt look seamless as mock up"). Else a rounded card.
     */
    bleed: Boolean = false,
    /** With [bleed]: how far the banner runs up above the page's top, behind the status bar. */
    rise: Dp = 0.dp,
    /** Settings > Videos banner > Bigger banner. */
    large: Boolean = false,
    /** Settings > Videos banner > Smart framing: each picture placed so its faces are seen. */
    smartFraming: Boolean = true,
    /** Whether it turns to the next video by itself; null: as this phone is set (see [bannerTurnsByItself]). */
    turns: Boolean? = null,
    /** Shuffle: asked for the next handful of videos when the banner has shown the last of these. */
    onRound: (suspend () -> Unit)? = null,
    /** Shuffle: the first of that next handful, once it is known. Its picture is looked at while these show. */
    next: VideoEntity? = null,
    onPlay: (VideoEntity) -> Unit,
) {
    if (videos.isEmpty()) return
    val roundNow by androidx.compose.runtime.rememberUpdatedState(onRound)
    // On the page in a light look the banner is light, as the mockup's Liquid Day has it (owner, 2026-12-16: "on white
    // themes at the bottom of banner there is white fade which doesnt blending"): the picture melts into the light
    // page at its head and foot, and the words are the page's dark ink. Elsewhere it is the dark it always was.
    val theme = LocalLibraryTheme.current
    val onLight = (bleed || theme.studio == StudioStyle.FIESTA) && theme.light
    val studio = theme.studio
    val motion = studio == null || LocalStudioMotion.current
    val base = if (onLight || (bleed && studio != null)) theme.background else BannerBase
    val pager = rememberPagerState { videos.size }
    val feedback = rememberHaptics()
    // Automatic turns, restored positions and returning from playback stay silent.
    if (studio != null) {
        val dragging by pager.interactionSource.collectIsDraggedAsState()
        var start by remember(videos) { mutableStateOf<Int?>(null) }
        androidx.compose.runtime.LaunchedEffect(dragging, pager.isScrollInProgress, pager.settledPage) {
            if (dragging && start == null) start = pager.settledPage
            if (!dragging && !pager.isScrollInProgress) {
                if (start != null && start != pager.settledPage) feedback.tick()
                start = null
            }
        }
    }
    val scope = rememberCoroutineScope()
    // The video whose round button has split into its actions (Cinema Glass), if any. Turning the banner, the back
    // key, or a tap anywhere else on the banner puts them back.
    var dropsOpenFor by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(pager.currentPage) { dropsOpenFor = null }
    androidx.activity.compose.BackHandler(enabled = dropsOpenFor != null) { dropsOpenFor = null }
    // It turns to the next video by itself every few seconds, and after the last one starts again at the first. It
    // waits while a finger is on it, while a video's actions are out, while the player covers it and while the app
    // is in the background; turning it by hand starts the wait again.
    val context = androidx.compose.ui.platform.LocalContext.current
    // Keep the selected video still while its menu or framing dialog is open, including the
    // hand-off from the Cinema Glass drops to All options.
    var menuFor by remember(vm) { mutableStateOf<String?>(null) }
    var editingFor by remember(vm) { mutableStateOf<String?>(null) }
    // Details, Rename and Delete are about the video that is showing, and would go away with it.
    var windowOpen by remember(vm) { mutableStateOf(false) }
    val turnsNow = motion && videos.size > 1 && dropsOpenFor == null &&
        menuFor == null && editingFor == null && !windowOpen && LocalLibraryInView.current
    // A finger resting on the banner, not only one that drags it.
    var held by remember { mutableStateOf(false) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    // The picture's fade through the turn from the last video back to the first.
    val wrapFade = remember { androidx.compose.animation.core.Animatable(1f) }
    // One such turn at a time: the banner's own and a swipe on past the last video never run together.
    val wrapping = remember { Mutex() }
    // Back to the first through a short fade, not a run back across every picture. With Shuffle the first is then
    // the first of the next handful. [ready] is waited for first, and says whether to go on. Does nothing while
    // another such turn is running.
    suspend fun wrapToFirst(ready: suspend () -> Boolean = { true }) {
        if (!wrapping.tryLock()) return
        try {
            if (!ready()) return
            if (motion) wrapFade.animateTo(0f, tween(220))
            try {
                roundNow?.invoke()
            } catch (stopped: kotlinx.coroutines.CancellationException) {
                throw stopped
            } catch (failed: Exception) {
                // The next handful could not be read: these videos go round again.
            }
            pager.scrollToPage(0)
            if (motion) wrapFade.animateTo(1f, tween(320))
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { wrapFade.snapTo(1f) }
            wrapping.unlock()
        }
    }
    androidx.compose.runtime.LaunchedEffect(turnsNow, videos.size, turns) {
        if (!turnsNow) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            // Asked each time the app comes to the front: animations may have been switched off, or a screen reader on.
            if (!(turns ?: bannerTurnsByItself(context))) return@repeatOnLifecycle
            while (true) {
                val from = pager.settledPage
                val disturbed = kotlinx.coroutines.withTimeoutOrNull(BANNER_TURN_MS) {
                    androidx.compose.runtime.snapshotFlow { held || pager.isScrollInProgress || pager.settledPage != from }.first { it }
                } != null
                if (disturbed) {
                    androidx.compose.runtime.snapshotFlow { held || pager.isScrollInProgress }.first { !it }
                    continue
                }
                try {
                    val next = pager.settledPage + 1
                    if (next < videos.size) {
                        pager.animateScrollToPage(next, animationSpec = tween(BANNER_SLIDE_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                    } else {
                        wrapToFirst()
                    }
                } catch (interrupted: kotlinx.coroutines.CancellationException) {
                    // A finger took the banner mid-turn: that ends the turn, not the turning.
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                }
            }
        }
    }
    // Swiping on past the last video goes round to the first as well. Without it a banner that does not turn by
    // itself (the switch in Settings, animations off) never got past Shuffle's first handful. (A screen reader
    // turns it by its own scroll action, which does not come this way: it has an action of its own, below.)
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    val pullOnPx = with(LocalDensity.current) { BANNER_PULL_ON.toPx() }
    val pastLast = remember(pager, rightToLeft, pullOnPx, motion) {
        object : NestedScrollConnection {
            // How far the finger has pulled on at the last video, in pixels.
            var pulled = 0f

            // Only watching: what the banner could not turn with is left for whoever is next, as before.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val atLast = pager.currentPage == pager.pageCount - 1 && !pager.canScrollForward
                pulled = if (atLast) bannerPullOn(pulled, consumed.x + available.x, available.x, rightToLeft) else 0f
                if (pulled >= pullOnPx && (pager.pageCount > 1 || roundNow != null)) {
                    pulled = 0f
                    // One turn round is enough: a finger still pulling starts no second one behind it.
                    if (!wrapping.isLocked) scope.launch {
                        try {
                            wrapToFirst {
                                // When the finger has let go, and only if it left the banner on its last video.
                                androidx.compose.runtime.snapshotFlow { held || pager.isScrollInProgress }.first { !it }
                                pager.currentPage == pager.pageCount - 1
                            }
                        } finally {
                            pulled = 0f
                        }
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                pulled = 0f
                return Velocity.Zero
            }
        }
    }
    BoxWithConstraints(
        modifier.fillMaxWidth().pointerInput(Unit) {
            // Only watching, before anything else sees the touch and without taking it.
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    held = event.changes.any { it.pressed }
                }
            }
        },
    ) {
        // A tall card on a phone, where the picture is the page; a wide one on a tablet, so the rows below stay in view.
        val wide = maxWidth >= 600.dp
        val height = bannerHeight(maxWidth, LocalConfiguration.current.screenHeightDp.dp, bleed, rise, large)
        // The picture runs from edge to edge on a tablet too (owner, 2026-12-16: "black border on left hand side
        // covering most of the banner"; it used to keep to the far four fifths and fade out towards the words).
        // Only where the title and details are shown does a soft shade lie under them, at their side.
        val wordsShade = wide && bleed && showText
        val posterInset = studioPosterInset(studio, maxWidth, height, rise, showText, LocalDensity.current.fontScale)
        val poster = posterInset > 0.dp
        val editable = bleed && !poster
        val current = videos[pager.currentPage.coerceIn(videos.indices)]
        val density = LocalDensity.current
        val guides = if (editable && smartFraming) BannerGuides(
            maxWidth.value, height.value, rise.value,
            WindowInsets.statusBarsIgnoringVisibility.getTop(density) / density.density,
            !LocalBarBelow.current, LocalTopLine.current != null, rightToLeft, videos.size > 1, density.fontScale, studio,
        ) else null
        if (guides != null) BannerFacesAhead(vm, if (next == null || videos.any { it.relativePath == next.relativePath }) videos else videos + next)
        androidx.compose.runtime.LaunchedEffect(current.relativePath, editable) {
            if (menuFor != current.relativePath) menuFor = null
            if (!editable || editingFor != current.relativePath) editingFor = null
        }
        Box(
            Modifier.fillMaxWidth().height(height)
                .then(if (bleed) Modifier else Modifier.clip(MaterialTheme.shapes.large).background(base))
                .testTag(BANNER_TAG),
        ) {
            // The picture and its shades. On the page they fade out together at the foot, into whatever the page is.
            Box(Modifier.fillMaxSize().then(if (bleed) Modifier.fadeOut(if (onLight) BannerFootOnLight else BannerFoot, BANNER_PICTURE_TAG).background(base) else Modifier)) {
                HorizontalPager(
                    pager,
                    Modifier.fillMaxSize().nestedScroll(pastLast).graphicsLayer { alpha = wrapFade.value }
                        // For a screen reader, which cannot pull on past the last video: the same way round, by name.
                        .then(
                            if (videos.size > 1 || onRound != null) Modifier.semantics {
                                customActions = listOf(
                                    CustomAccessibilityAction(if (onRound != null) "Show other videos" else "Back to the first video") {
                                        scope.launch { wrapToFirst() }
                                        true
                                    },
                                )
                            } else Modifier,
                        ),
                    contentPadding = PaddingValues(horizontal = posterInset),
                    pageSpacing = if (poster) 12.dp else 0.dp,
                    key = { videos[it].relativePath },
                ) { page ->
                    val video = videos[page]
                    val editing = editable && editingFor == video.relativePath
                    val artwork: @Composable () -> Unit = {
                        BannerArtwork(vm, video, poster, editable, editing, showText, guides) { editingFor = null }
                    }
                    if (studio == null) {
                        artwork()
                    } else {
                        StudioBannerArt(studio, poster, rise, showText, artwork) {
                            val distance = (page - pager.currentPage) - pager.currentPageOffsetFraction
                            if (rightToLeft) -distance else distance
                        }
                    }
                }
                // No glass on the picture itself: only a shade at the top and a deeper one under the words.
                Box(
                    Modifier.fillMaxSize().background(
                        if (poster) Brush.verticalGradient(
                            0f to Color.Transparent, 0.65f to Color.Transparent, 0.85f to base,
                        ) else if (onLight) Brush.verticalGradient(
                            // Light at the head for the dark words of the bars, and lighter and lighter down to the foot.
                            // Thin (owner, 2026-12-16: "white feather all over banner"): the picture keeps its own colours.
                            0f to base.copy(alpha = 0.5f), 0.11f to base.copy(alpha = 0f), 0.66f to base.copy(alpha = 0f),
                            0.82f to base.copy(alpha = 0.4f), 0.94f to base.copy(alpha = 0.9f), 1f to base,
                        ) else Brush.verticalGradient(
                            // Deeper at the top when the top bar's white words lie on it.
                            0f to Color(if (bleed) 0xA609060F else 0x5509060F), 0.25f to Color.Transparent, 0.45f to Color.Transparent,
                            0.62f to base.copy(alpha = 0.22f), 0.80f to base.copy(alpha = 0.62f), 1f to base.copy(alpha = 0.94f),
                        ),
                    ),
                )
                // Under the title and details on a tablet, at their side: soft, and gone by two fifths of the way across.
                if (wordsShade) {
                    val under = base.copy(alpha = if (studio != null) 0.84f else 0.55f)
                    Box(
                        Modifier.fillMaxSize().background(
                            if (rightToLeft) Brush.horizontalGradient(0.6f to Color.Transparent, 1f to under)
                            else Brush.horizontalGradient(0f to under, 0.4f to Color.Transparent),
                        ),
                    )
                }
            }
            if (studio == StudioStyle.SUGAR_POP || studio == StudioStyle.FIESTA) {
                Box(Modifier.align(Alignment.TopEnd).padding(top = rise + 66.dp, end = 18.dp)) {
                    if (studio == StudioStyle.SUGAR_POP) FlowerSticker() else {
                        Box(Modifier.background(theme.studioColor(2), CircleShape).padding(8.dp)) {
                            FeatureStar(pager.currentPage, studioInk(theme.studioColor(2)))
                        }
                    }
                }
            }
            if (dropsOpenFor != null) {
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { dropsOpenFor = null } })
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp),
                horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally,
            ) {
                // The words of one video give way to the next: a short fade with a small rise.
                AnimatedContent(
                    current,
                    transitionSpec = {
                        if (!motion) {
                            (androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None).using(null)
                        } else {
                            (fadeIn(tween(280)) + slideInVertically(tween(280)) { it / 12 }) togetherWith fadeOut(tween(180))
                        }
                    },
                    contentKey = { it.relativePath },
                    label = "banner words",
                ) { video ->
                    BannerCopy(
                        vm, video, showText, wide, onLight,
                        menuOpen = menuFor == video.relativePath,
                        onMenu = { menuFor = if (it) video.relativePath else null },
                        onWindow = { windowOpen = it },
                        onAdjust = if (editable) ({ editingFor = video.relativePath }) else null,
                        dropsOpen = dropsOpenFor == video.relativePath,
                        onDropsOpen = { open -> dropsOpenFor = if (open) video.relativePath else null },
                        onPlay = onPlay,
                    )
                }
                if (videos.size > 1) {
                    BannerDots(
                        // On the page the dots lie where the picture has faded away, so they take the page's ink.
                        ink = if (bleed) MaterialTheme.colorScheme.onBackground else Color.White,
                        count = videos.size,
                        page = { if (motion) pager.currentPage + pager.currentPageOffsetFraction else pager.currentPage.toFloat() },
                        chosen = pager.currentPage,
                        titleOf = { bannerTitleOf(videos[it].name) },
                        onPick = { index ->
                            if (studio != null && pager.currentPage != index) feedback.tick()
                            scope.launch {
                                if (motion) pager.animateScrollToPage(index) else pager.scrollToPage(index)
                            }
                        },
                    )
                } else {
                    Box(Modifier.height(18.dp))
                }
            }
        }
    }
}

/** How far a finger pulls on at the last video before the banner goes round to the first. */
private val BANNER_PULL_ON = 56.dp

/** Names the banner's picture (with its shades) for tests. */
internal const val BANNER_PICTURE_TAG = "videos banner picture"

/** In a light look: the same, begun a little higher, so the foot is all page where the buttons and dots are. */
private val BannerFootOnLight = Brush.verticalGradient(0f to Color.Black, 0.8f to Color.Black, 0.92f to Color.Black.copy(alpha = 0.45f), 1f to Color.Transparent)

/** The banner's foot on the page: whole down to four fifths, then fading away to nothing at its lower edge. */
private val BannerFoot = Brush.verticalGradient(0f to Color.Black, 0.78f to Color.Black, 0.9f to Color.Black.copy(alpha = 0.46f), 1f to Color.Transparent)

/** Lets what is drawn here show only as far as [mask] is solid: where the mask is clear, what lies behind shows. */
private fun Modifier.fadeOut(mask: Brush, tag: String? = null): Modifier =
    (if (tag != null) testTag(tag) else this)
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(mask, blendMode = BlendMode.DstIn)
        }

/**
 * How tall the banner is, [width] wide. As a card: tall on a phone, wide on a tablet. On the Videos page ([bleed]) it
 * also takes in the top bar and the [rise] behind the status bar, and on a tablet it follows the mockup: the smaller
 * of 42.5% of the width and 64% of the screen's height (owner, 2026-12-16: "make it bigger on tab its cutting"),
 * or most of a screen too low for that (a phone on its side). [large] ("Bigger banner") makes it about a fifth
 * taller, except on that low screen, where it already has most of the height.
 */
internal fun bannerHeight(width: Dp, screenHeight: Dp, bleed: Boolean, rise: Dp, large: Boolean = false): Dp {
    val wide = width >= 600.dp
    val by = if (large) BANNER_LARGE else 1f
    return when {
        !bleed -> (if (wide) (width * 0.42f).coerceIn(280.dp, 480.dp) else (width * 1.08f).coerceIn(300.dp, 520.dp)) * by
        !wide -> (width * 1.08f + 44.dp).coerceIn(300.dp, 520.dp) * by + rise
        screenHeight < 540.dp -> maxOf(280.dp, screenHeight * 0.86f)
        else -> minOf(width * 0.425f, screenHeight * 0.64f).coerceIn(440.dp, 820.dp) * by
    }
}

/** Title, details and the buttons for the video that is showing. */
@Composable
private fun BannerCopy(
    vm: LibraryViewModel,
    video: VideoEntity,
    showText: Boolean,
    wide: Boolean,
    /** On a light banner: dark words, a dark Play button. */
    onLight: Boolean,
    menuOpen: Boolean,
    onMenu: (Boolean) -> Unit,
    onWindow: (Boolean) -> Unit,
    onAdjust: (() -> Unit)?,
    dropsOpen: Boolean,
    onDropsOpen: (Boolean) -> Unit,
    onPlay: (VideoEntity) -> Unit,
) {
    val context = LocalContext.current
    val theme = LocalLibraryTheme.current
    val studio = theme.studio
    val motion = studio == null || LocalStudioMotion.current
    val liquid = theme.liquid && LocalGlassSettings.current.glassOn
    val haptics = rememberHaptics()
    // The file's name at once; the matched title as soon as it is read, and again whenever a match is saved, so a
    // video matched while the banner is showing gets its title without leaving the page.
    val matches by vm.metadataRevision.collectAsStateWithLifecycle()
    val info by produceState(BannerInfo(bannerTitleOf(video.name)), video.relativePath, matches) { value = vm.bannerInfo(video) }
    val progress by remember(video.relativePath) { vm.progressFlow(video.relativePath) }.collectAsStateWithLifecycle(initialValue = null)
    // Watch history, server metadata, then the thumbnail cache. Never open the drive for a duration.
    val length by produceState(0L, video.relativePath, progress?.durationMs, video.serverDurationMs) {
        value = progress?.durationMs?.takeIf { it > 0L }
            ?: video.serverDurationMs?.takeIf { it > 0L }
            ?: withContext(Dispatchers.IO) { com.deepak.videolibrary.thumbs.VideoDurations.get(context, video) } ?: 0L
    }
    val resume = (progress?.positionMs ?: 0L) > 15_000L
    val verb = if (resume) "Resume" else "Play"
    var detailsOpen by remember(video.relativePath) { mutableStateOf(false) }
    val details = "${video.name}\n${android.text.format.Formatter.formatFileSize(context, video.size)}\n${vm.originalVideoLocation(video.relativePath)}"
    val playFromStart = { vm.playFromStart(video.relativePath) { onPlay(video) } }
    // On a phone the actions come out over where Play is, so Play steps aside while they are out.
    val playHidden = dropsOpen && !wide
    val playShown by animateFloatAsState(if (playHidden) 0f else 1f, tween(if (motion) 180 else 0), label = "banner play")
    Column(
        Modifier.ticketStub(wide).fillMaxWidth(),
        horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showText) {
            val title = when (studio) {
                StudioStyle.REDLINE, StudioStyle.NIGHTWAVE -> info.title.uppercase()
                else -> info.title
            }
            BannerTitle(title, wide, Modifier.fillMaxWidth(if (wide && studio != StudioStyle.FIESTA) 0.6f else 1f), onLight)
            val details = bannerDetails(info.year, info.studio, length)
            if (details.isNotEmpty()) {
                Text(details.joinToString("  ·  "), color = (if (onLight) PlayInk else Color.White).copy(alpha = 0.86f), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
        if (showText && studio == StudioStyle.FIESTA) TicketPerforation()
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val playFill = when (studio) {
                StudioStyle.SUGAR_POP -> theme.studioColor(4)
                StudioStyle.FIESTA -> theme.studioColor(3)
                null -> if (onLight) PlayInk else Color.White
                else -> theme.studioColor(0)
            }
            val playWords = if (studio != null) studioInk(playFill) else if (onLight) Color.White else PlayInk
            val playShape = when (studio) {
                StudioStyle.REDLINE -> RoundedCornerShape(1.dp)
                StudioStyle.FIESTA -> RoundedCornerShape(14.dp)
                else -> CircleShape
            }
            val outline = if (studio == StudioStyle.REDLINE) Modifier.border(2.dp, theme.ink, playShape) else Modifier
            Row(
                Modifier.weight(1f, fill = false).height(52.dp).graphicsLayer { alpha = playShown }
                    .liquidPress(if (studio != null) motion else liquid)
                    .clip(playShape).background(playFill).then(outline)
                    .clickable(enabled = !playHidden, role = Role.Button) { haptics.tap(); onPlay(video) }
                    .semantics { contentDescription = "$verb ${info.title}" }
                    .padding(start = 22.dp, end = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = playWords, modifier = Modifier.size(24.dp))
                Text(verb, color = playWords, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Everything else you can do with the video, in its usual menu.
            Box {
                if (liquid) {
                    // Cinema Glass: the round button splits into its three most used actions, like drops of one
                    // liquid, and takes them back. The last of them opens the full menu.
                    LiquidDrops(
                        open = dropsOpen,
                        onOpenChange = onDropsOpen,
                        actions = listOf(
                            DropAction(Icons.Filled.Replay, stringResource(R.string.ui_play_from_start_c052f7a)) { playFromStart() },
                            DropAction(Icons.Outlined.Info, stringResource(R.string.ui_details_dc3decb)) { detailsOpen = true },
                            DropAction(Icons.Filled.MoreHoriz, "All options") { onMenu(true) },
                        ),
                        label = "More options for ${info.title}",
                        towardEnd = wide,
                        onLight = onLight,
                    )
                } else {
                    Box(
                        Modifier.size(52.dp).clip(playShape)
                            .background(if (studio != null) theme.ink else if (onLight) DropBodyOnLight else Color(0x5966646F))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), playShape)
                            .clickable(role = Role.Button) { haptics.tap(); onMenu(true) }
                            .semantics { contentDescription = "More options for ${info.title}" },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.MoreVert, contentDescription = null, tint = if (studio != null) theme.card else Color.White) }
                }
                FileActionsMenu(
                    menuOpen, { onMenu(false) }, vm, video.relativePath,
                    onPlayFromStart = playFromStart, details = details, onAdjustBanner = onAdjust, onWindow = onWindow,
                )
            }
        }
    }
    OpenWindow(detailsOpen, onWindow)
    if (detailsOpen) {
        AlertDialog(
            onDismissRequest = { detailsOpen = false },
            title = { Text(stringResource(R.string.ui_details_dc3decb)) },
            text = { Text(details) },
            confirmButton = { TextButton(onClick = { detailsOpen = false }) { Text(stringResource(R.string.ui_close_bbfa773)) } },
        )
    }
}

/**
 * At the largest size that keeps the title to two lines. Sized by measuring, once for a title and a width, so a long
 * file name gets smaller letters and not a cut end.
 */
@Composable
private fun BannerTitle(title: String, wide: Boolean, modifier: Modifier = Modifier, onLight: Boolean = false) {
    val measurer = rememberTextMeasurer()
    val studio = LocalLibraryTheme.current.studio
    val style = TextStyle(
        color = if (onLight) PlayInk else Color.White,
        fontFamily = if (studio == null) BannerLettering else MaterialTheme.typography.headlineLarge.fontFamily,
        fontWeight = when (studio) {
            null -> FontWeight.ExtraBold
            StudioStyle.REDLINE -> FontWeight.Normal
            else -> FontWeight.Bold
        },
        letterSpacing = if (studio == null) (-0.01).em else 0.em,
        lineHeight = 1.12.em, textAlign = if (wide) TextAlign.Start else TextAlign.Center,
        // A soft dark under white letters, a soft light under dark ones: either way they stand off the picture.
        shadow = Shadow(if (onLight) Color(0xB3FFFFFF) else Color(0x73000000), Offset(0f, 2f), blurRadius = 16f),
    )
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val density = LocalDensity.current
        val size = remember(title, width, wide, studio, density, style) {
            (bannerTitleSize(wide, studio) downTo BANNER_TITLE_SMALLEST + 1).firstOrNull { sp ->
                measurer.measure(title, style.copy(fontSize = sp.sp), constraints = Constraints(maxWidth = width), density = density).lineCount <= 2
            } ?: BANNER_TITLE_SMALLEST
        }
        BasicText(
            title, modifier = Modifier.fillMaxWidth().semantics { heading() }, style = style.copy(fontSize = size.sp),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The title's lettering, the owner's choice (2026-12-18): Inter, extra bold. The Studio themes bring their own. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal val BannerLettering = FontFamily(
    Font(
        R.font.sky_inter, weight = FontWeight.ExtraBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(800)),
    ),
)

/** The largest the banner's title is set, in sp. */
internal fun bannerTitleSize(wide: Boolean, studio: StudioStyle?): Int = when {
    studio == null -> if (wide) 36 else 28
    else -> if (wide) 44 else 34
}

/** The smallest the banner's title is set; a title too long even for this ends in an ellipsis. */
private const val BANNER_TITLE_SMALLEST = 17

/**
 * One dot for each video and a white marker on the one showing. "Banner dots that stretch": while the banner turns,
 * the marker reaches for the next dot before it lets go of the last ([dotPillSpan]); read while drawing.
 */
@Composable
private fun BannerDots(ink: Color, count: Int, page: () -> Float, chosen: Int, titleOf: (Int) -> String, onPick: (Int) -> Unit) {
    Row(
        Modifier.drawBehind {
            val cell = size.width / count
            val middle = size.height / 2f
            val dot = 3.dp.toPx()
            val reach = 9.dp.toPx()
            // Dots run from the right in right-to-left languages, as the banner itself turns.
            fun x(at: Float) = (at + 0.5f) * cell
            fun placed(x: Float) = if (layoutDirection == LayoutDirection.Rtl) size.width - x else x
            for (i in 0 until count) drawCircle(ink.copy(alpha = 0.45f), dot, Offset(placed(x(i.toFloat())), middle))
            val (back, front) = dotPillSpan(page().coerceIn(0f, (count - 1).toFloat()))
            val from = placed(x(back))
            val to = placed(x(front))
            drawRoundRect(
                ink,
                topLeft = Offset(minOf(from, to) - reach, middle - dot),
                size = Size(kotlin.math.abs(to - from) + reach * 2f, dot * 2f),
                cornerRadius = CornerRadius(dot),
            )
        },
    ) {
        repeat(count) { index ->
            Box(
                Modifier.size(width = 28.dp, height = 44.dp).clip(CircleShape)
                    .clickable(role = Role.Button) { onPick(index) }
                    .semantics {
                        contentDescription = "Show ${titleOf(index)}"
                        selected = index == chosen
                    },
            )
        }
    }
}
