package com.deepak.videolibrary.ui

import androidx.compose.ui.res.stringResource
import com.deepak.videolibrary.player.SubtitlesStopNothing
import com.deepak.videolibrary.player.frameRateLine
import com.deepak.videolibrary.player.pausesFor
import com.deepak.videolibrary.player.startQueue
import com.deepak.videolibrary.player.useSources
import com.deepak.videolibrary.ui.SkyWingQueueDialog
import com.deepak.videolibrary.player.PlaceReports
import com.deepak.videolibrary.player.PlayerHandover
import com.deepak.videolibrary.player.ReserveControl
import com.deepak.videolibrary.R

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Rational
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import com.deepak.videolibrary.player.SmoothVideoView
import com.deepak.videolibrary.player.NativeSvpEffect
import com.deepak.videolibrary.player.NativeSvpScale
import com.deepak.videolibrary.player.NativeSvpStream
import com.deepak.videolibrary.player.NativeSvpController
import com.deepak.videolibrary.player.NativeSvpRenderersFactory
import com.deepak.videolibrary.player.NativeSvpSpeedCheck
import com.deepak.videolibrary.player.NativeSvpTuning
import com.deepak.videolibrary.player.GpuPlaybackReport
import com.deepak.videolibrary.player.SmoothLog
import com.deepak.videolibrary.player.SmoothSecond
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.player.SmbPlaybackDataSource
import com.deepak.videolibrary.player.GONE_FROM_THE_DRIVE
import com.deepak.videolibrary.player.driveSourceFactory
import com.deepak.videolibrary.player.filmFileFactory
import com.deepak.videolibrary.player.pickedAfterAnError
import com.deepak.videolibrary.player.playbackView
import com.deepak.videolibrary.player.saysOnlyAtHome
import com.deepak.videolibrary.player.unlessOnlyAtHome
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.smb.SmbProfile
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.MediaSource
import com.deepak.videolibrary.player.AutoEyes
import com.deepak.videolibrary.player.AutoPlay
import com.deepak.videolibrary.player.COPY_INSTEAD_TEXT
import com.deepak.videolibrary.player.ChosenSource
import com.deepak.videolibrary.player.FilmEnd
import com.deepak.videolibrary.player.NoPicture
import com.deepak.videolibrary.player.noPictureText
import com.deepak.videolibrary.player.convertedSource
import com.deepak.videolibrary.player.readDeviceVideo
import com.deepak.videolibrary.player.forSession
import com.deepak.videolibrary.player.openAgain
import com.deepak.videolibrary.server.AWAY_NOTE_TEXT
import com.deepak.videolibrary.server.AfterServerError
import com.deepak.videolibrary.server.ErrorRoute
import com.deepak.videolibrary.server.PlaySource
import com.deepak.videolibrary.server.PlannedStream
import com.deepak.videolibrary.server.QualityPick
import com.deepak.videolibrary.server.StreamPlan
import com.deepak.videolibrary.server.afterServerError
import com.deepak.videolibrary.server.PLAYS_ONLY_AT_HOME
import com.deepak.videolibrary.server.asksTheDriveFirst
import com.deepak.videolibrary.server.atItsEnd
import com.deepak.videolibrary.server.choosePlaySource
import com.deepak.videolibrary.server.errorRoute
import com.deepak.videolibrary.server.mayPauseAway
import com.deepak.videolibrary.server.missedItsPick
import com.deepak.videolibrary.server.planStream
import com.deepak.videolibrary.server.qualityChips
import com.deepak.videolibrary.server.qualityLabel
import com.deepak.videolibrary.server.SoundPicks
import com.deepak.videolibrary.server.placeOf
import com.deepak.videolibrary.server.qualityNote
import com.deepak.videolibrary.server.soundRows
import com.deepak.videolibrary.server.playsOriginalAtOnce
import com.deepak.videolibrary.server.retryAsksTheServer
import com.deepak.videolibrary.server.safeErrorText
import com.deepak.videolibrary.server.serverReply
import com.deepak.videolibrary.server.waitingLine
import com.skywing.client.connect.Address
import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.ChoiceReason
import com.skywing.client.skywing.DeviceVideo
import com.skywing.client.skywing.PlaybackOptions
import kotlin.math.abs
import kotlin.math.roundToInt

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    video: VideoEntity,
    settings: SmbSettings,
    vm: LibraryViewModel,
    playlist: List<VideoEntity> = listOf(video),
    /** The last film of the list is over. */
    onQueueEnded: () -> Unit = {},
    /** Next, on the last film of the list. */
    onNextBatch: () -> Unit = {},
    onClose: () -> Unit,
) {
    val studioTouch = rememberStudioHaptics()
    val context = LocalContext.current
    // While this screen streams, the WireGuard tunnel (if any) must not be taken down automatically.
    DisposableEffect(Unit) {
        val vpnHold = com.deepak.videolibrary.vpn.WireGuardManager.get(context).beginPlayback()
        onDispose { vpnHold.release() }
    }
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val gestureScope = rememberCoroutineScope()
    var singleTap by remember { mutableStateOf<Job?>(null) }
    val accessibility = LocalAccessibilityManager.current
    val controlsTimeout =
        accessibility?.calculateRecommendedTimeoutMillis(
            4_000L,
            containsIcons = true,
            containsText = true,
            containsControls = true,
        ) ?: 4_000L
    val prefs = remember { context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE) }
    // Starting playback explicitly makes a previously dismissed item eligible again (attached: its first save does).
    LaunchedEffect(video.relativePath) {
        vm.hideContinue(video.relativePath, false)
    }
    // Playback gestures stay enabled without a global Playback settings page.
    val volumeGestureEnabled = true
    val brightnessGestureEnabled = true
    var smoothPref by remember {
        mutableStateOf(prefs.getBoolean("experimental_smooth_60fps", false))
    }
    // HDR10, HDR10+, HLG and Dolby Vision videos play straight to the screen: smoothing switches itself off for
    // them (the saved choice stays, so the next normal video is smoothed again).
    var hdrVideo by remember { mutableStateOf(false) }
    // The player's own short note over the picture, and what is known of each film by its own track list: kept in
    // one holder, because this function has no room for more values of its own.
    val sixty = remember { SixtyOnScreen() }
    // Videos above 60 fps (90, 120, ...) already move smoothly and cannot go through the 60 fps smoothing engine, so
    // smoothing steps aside for them too and the screen is asked for its fastest refresh rate.
    var highFpsVideo by remember { mutableStateOf(false) }
    // A video the smoothing engine failed on plays normally; your smoothing setting itself stays on.
    var smoothFailedPath by remember { mutableStateOf<String?>(null) }
    var smoothRetry by remember { mutableStateOf("" to 0) }
    var playingPath by remember { mutableStateOf(video.relativePath) }
    // Films of about 60 pictures a second fit the screen already, and some rates the engine can't take:
    // smoothing steps aside for those films too (the saved choice stays). By the film's path: "fast" or "rate".
    var smoothAside by remember { mutableStateOf(mapOf<String, String>()) }
    // By the picture that plays, or by the film when it is known as HDR and a smaller copy of it plays.
    val wouldSmooth = com.deepak.videolibrary.player.NoSixty.smooths(smoothPref, sixty.kind(playingPath, hdrVideo), highFpsVideo, smoothFailedPath == playingPath)
    val smooth60 = wouldSmooth && playingPath !in smoothAside
    // A film that is smooth already keeps the screen mode it had while it went through the smoothing: 60 a second.
    // The screen is asked for 60 only once the film has told its kind: an HDR film is never asked for.
    val asksSixty = sixty.asksScreen(wouldSmooth && (playingPath !in smoothAside || smoothAside[playingPath] == "fast"), playingPath)
    val nativeAvailable = remember { NativeSvpStream.available }
    val nativeController = remember { NativeSvpController() }
    // Heat and memory, read now and then for the line a second that smoothing writes.
    val deviceNotes = remember { com.deepak.videolibrary.player.DeviceNotes() }
    // For the log: a line when the level in use changes, when smoothing steps aside for a film, and when it starts again after an error.
    val levelNote = remember { com.deepak.videolibrary.player.LevelNote() }
    // For the log: when a film with smoothing sticks after a jump, where the threads concerned stand is written down once.
    val stuckWatch = remember { com.deepak.videolibrary.player.StuckWatch() }
    val stuckGuard = remember { com.deepak.videolibrary.player.StuckGuard() }
    val asideSaid = remember { arrayOfNulls<Pair<String, String>>(1) }
    fun sayNow(line: String) {
        android.util.Log.i(SmoothLog.TAG, line)
        gestureScope.launch(Dispatchers.IO) {
            GpuPlaybackReport.log(context, java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " " + line)
        }
    }
    // CPU smoothing (Adreno phones) runs at 1080p only after this device passed the 1080p speed check for this app
    // version, and drops back to 720p for the session (and later ones) if live playback cannot keep up.
    val versionCode = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode }.getOrDefault(0L) }
    // The CPU engine is only the automatic fallback for phones without a working GPU path; it always runs at 720p.
    // Run the engine on the GPU on Snapdragon (Adreno) phones too, with the driver fix found by the GPU lab.
    val gpuFailedKey = "native_gpu_failed_$versionCode"
    var adrenoGpu by remember { mutableStateOf(!prefs.getBoolean(gpuFailedKey, false)) }
    remember { GpuPlaybackReport.installCrashCapture(context); true }
    NativeSvpTuning.adrenoGpu = adrenoGpu
    // Smoothing quality: 0 = Performance 720p, 1 = Balanced 900p, 2 = Quality 1080p, 3 = Max 1440p. The GPU may use up
    // to the highest level its quality check passed (1080p until checked; 1440p only after passing). CPU smoothing on
    // Snapdragon stays at 720p unless the CPU 1080p check passed. During playback the watchdog lowers [sessionCap] when
    // the device falls behind and raises it again after a calm stretch.
    val quality = remember { prefs.getInt("native_quality", 2).coerceIn(0, 3) }
    var gpuCheck by remember { mutableStateOf(GpuQualityStore.read(context)) } // "<max level>|summary"
    LaunchedEffect(Unit) {
        // The first-run check (run from the main screen) may finish while this screen is closed; pick it up on open.
        gpuCheck = GpuQualityStore.read(context)
    }
    // A film starts at what the device check allowed (1080p until the check has run).
    val gpuAllowed = com.deepak.videolibrary.player.SmoothingWatch.allowedByCheck(gpuCheck)
    var sessionCap by remember { mutableIntStateOf(3) }
    // The level a film starts at, for each film anew (and anew when its size changes, as between a copy and the film itself).
    var startCap by remember { mutableIntStateOf(3) }
    var startCapFor by remember { mutableStateOf("") }
    // The film's own size, known from its track. And the size that was too much for this device, kept for HDR films
    // and the others apart, for this app version: a film starts under it.
    var filmSize by remember { mutableStateOf(0 to 0) }
    // A panel of the player lies over the picture (set further down, where the panels are): such seconds call no size failed.
    val panelOpen = remember { booleanArrayOf(false) }
    fun failedKey(hdr: Boolean) = "native_failed_pixels_${if (hdr) "hdr" else "sdr"}_$versionCode"
    fun failedPixels(hdr: Boolean) = if (NativeSvpTuning.rememberFailed) prefs.getLong(failedKey(hdr), 0L) else 0L
    // That size failed again when it was tried from below: settled for this app version.
    fun settledKey(hdr: Boolean) = "native_failed_settled_${if (hdr) "hdr" else "sdr"}_$versionCode"
    // Power mode: 0 = Battery (at most 900p, lowered sooner when the phone warms), 1 = Balanced (default; also at most 900p
    // while Android's battery saver is on), 2 = Quality (lowered only when the phone is getting seriously hot).
    val powerMode = remember { prefs.getInt("native_power_mode", 1).coerceIn(0, 2) }
    var batterySaver by remember { mutableStateOf(false) }
    // What heat allows is in force from the film's first picture on: read as the player opens, not a moment later.
    var heatCap by remember { mutableIntStateOf(com.deepak.videolibrary.player.DeviceHeat.allowedNow(context, powerMode)) }
    val modeCap = if (powerMode == 0 || (powerMode == 1 && batterySaver)) 1 else 3
    val gpuLevel = minOf(minOf(quality, gpuAllowed, sessionCap), minOf(startCap, heatCap, modeCap)).coerceAtLeast(0)
    val cpuLevel = minOf(quality, 0, sessionCap).coerceAtLeast(0)
    sixty.heat.level = gpuLevel // for the note about warmth: it is due only where heat makes this smaller
    // The top stop: smoothed frames smaller than the screen are enlarged (up to 1440p) with a sharp filter.
    val displayOrientation = androidx.compose.ui.platform.LocalConfiguration.current.orientation
    val sharpTarget = remember(displayOrientation) {
        val metrics = context.resources.displayMetrics
        intArrayOf(minOf(metrics.widthPixels, 2560), minOf(metrics.heightPixels, 1440))
    }
    val sharp = smooth60 && nativeAvailable && quality == 3 && gpuLevel >= 2
    NativeSvpTuning.upscaleTarget = if (sharp) sharpTarget else null
    val nativeEffects = remember(gpuLevel, cpuLevel, adrenoGpu, sharp, sharpTarget[0], sharpTarget[1]) {
        listOf(NativeSvpScale(NativeSvpTuning.levelSize(gpuLevel), NativeSvpTuning.levelSize(cpuLevel)), NativeSvpEffect(nativeController))
    }
    val nativeInUse by rememberUpdatedState(smooth60 && nativeAvailable)
    val nativeFrames = remember { java.util.concurrent.atomic.AtomicInteger() }
    var nativeShownFps by remember { mutableStateOf(0f) }
    // 0 = clean, 1 = balanced, 2 = maximum smoothing (legacy backend only).
    var smoothDebug by remember { mutableStateOf(prefs.getBoolean("smooth_60fps_debug", false)) }
    var smoothStrength by remember { mutableStateOf(prefs.getInt("smooth_60fps_strength", 1).coerceIn(0, 2)) }
    // Frame-rate indicator: what the video really plays at, and what the screen shows.
    val showFps = remember { prefs.getBoolean("show_fps_indicator", true) }
    var smoothViewRef by remember { mutableStateOf<SmoothVideoView?>(null) }
    var smoothStats by remember { mutableStateOf<com.deepak.videolibrary.player.FrameBlendRenderer.Stats?>(null) }
    var fileFps by remember { mutableStateOf(0f) }
    var decodedFps by remember { mutableStateOf(0f) }
    var displayHz by remember { mutableStateOf(0f) }
    // Prefer a 60 Hz display mode for even output cadence. SmoothVideoView performs
    // motion estimation separately; the display-mode request alone adds no frames.
    DisposableEffect(activity, highFpsVideo) {
        val window = activity?.window
        val beforeId = window?.attributes?.preferredDisplayModeId ?: 0
        if (highFpsVideo && window != null) {
            val display = window.decorView.display
            val current = display?.mode
            val fastest = display?.supportedModes
                ?.filter { current == null || (it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight) }
                ?.maxByOrNull { it.refreshRate }
            if (fastest != null && fastest.refreshRate >= 90f) {
                val params = window.attributes
                params.preferredDisplayModeId = fastest.modeId
                window.attributes = params
            }
        }
        onDispose {
            if (highFpsVideo && window != null) {
                val params = window.attributes
                params.preferredDisplayModeId = beforeId
                window.attributes = params
            }
        }
    }
    DisposableEffect(activity, hdrVideo) {
        val window = activity?.window
        if (hdrVideo && window != null && Build.VERSION.SDK_INT >= 26) {
            window.colorMode = android.content.pm.ActivityInfo.COLOR_MODE_HDR
            NativeSvpTuning.lastVideoInfo += " | window colour mode set to HDR (now ${window.colorMode})"
        }
        onDispose { if (window != null && Build.VERSION.SDK_INT >= 26) window.colorMode = android.content.pm.ActivityInfo.COLOR_MODE_DEFAULT }
    }
    // The film that plays is told too: a film that plays without "60" and is larger than the screen asks for the mode
    // nearest 120 where its rate goes into that and the screen has a mode of its own under 60 (ScreenAsk), and the mode
    // is looked at anew when that film's size or rate changes. On any other screen such a film sets nothing and puts
    // nothing back. A film for "60" is no reason to look anew, also while its own ask for 60 still waits.
    DisposableEffect(activity, asksSixty, com.deepak.videolibrary.player.ScreenAsk.film(filmSize.first, filmSize.second, fileFps, sixty.wants)) {
        val window = activity?.window
        val beforeId = window?.attributes?.preferredDisplayModeId ?: 0
        // Whether this run set a mode: a run that is not for "60" puts the old mode back only then (ScreenAsk.putsBack).
        var changed = false
        if (window != null) {
            val display = window.decorView.display
            val current = display?.mode
            val modes = display?.supportedModes
                ?.filter { current == null || (it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight) }.orEmpty()
            val rates = modes.map { it.refreshRate }
            val filmAsks = !asksSixty && current != null && com.deepak.videolibrary.player.ScreenAsk.asksNow(
                current.physicalWidth, current.physicalHeight, rates,
                batterySaver = activity.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true,
            )
            val wanted = com.deepak.videolibrary.player.ScreenAsk.wanted(asksSixty, filmAsks, rates)
            val mode = modes.firstOrNull { it.refreshRate == wanted }
            if (mode != null) {
                val params = window.attributes
                params.preferredDisplayModeId = mode.modeId
                window.attributes = params
                changed = true
                com.deepak.videolibrary.player.ScreenAsk.asked = filmAsks
                if (filmAsks) NativeSvpTuning.say(SmoothLog.line("screen", "ask" to "film", "mode" to SmoothLog.decimal(mode.refreshRate.toDouble(), 2),
                    "was" to SmoothLog.decimal((display?.refreshRate ?: 0f).toDouble(), 2)))
            }
        }
        onDispose {
            com.deepak.videolibrary.player.ScreenAsk.asked = false
            if (com.deepak.videolibrary.player.ScreenAsk.putsBack(asksSixty, changed) && window != null) {
                val params = window.attributes
                params.preferredDisplayModeId = beforeId
                window.attributes = params
            }
        }
    }
    val profile =
        remember(settings) {
            SmbProfile(
                settings.host,
                settings.share,
                settings.rootPath,
                settings.username,
                settings.password,
                settings.domain,
                settings.requireSigning,
                settings.requireEncryption,
                alternateHosts = com.deepak.videolibrary.smb.HostFallback.parse(settings.alternateHosts),
            )
        }
    // SkyWing Server (D-083): null when this library is not attached, and then everything plays as before.
    val server = remember { com.deepak.videolibrary.ServiceLocator.get(context).server }
    // Phase 4C (D-132): a server-only library has no drive: it never switches to SMB, it says why and Retry asks again.
    val serverOnly = remember { server?.serverOnly == true }
    // Where each item of the current player's queue plays from; set as the player starts.
    var playSources by remember { mutableStateOf<List<PlaySource>>(emptyList()) }
    // A server stream failed and the server had gone: the rest of this play stays on SMB.
    var serverOff by remember { mutableStateOf(false) }
    // Smaller copies (Phase 5B). Kept over a rebuilt player: the films whose copy failed, which stay at full size until
    // another size is picked, and how often the film followed the server to its other address since the last picture.
    val fellBack = remember { mutableStateMapOf<String, Boolean>() }
    var moves by remember { mutableIntStateOf(0) }
    // The films whose own file shows no picture on this device, and the words for one on screen (Phase 5C, D-163).
    val noPicture = remember { NoPicture() }
    val soundPicks = remember { SoundPicks() }
    var deviceVideo by remember { mutableStateOf<DeviceVideo?>(null) }
    fun sayFullSize() = android.widget.Toast.makeText(context, "The smaller copy isn't available now. Playing at full size.", android.widget.Toast.LENGTH_LONG).show()
    // Server-only and the server could not be used: Retry builds the player again, which asks the server again.
    var rebuildOnRetry by remember { mutableStateOf(false) }
    // Retry was tapped: the next player waits for a check of the server, as it may have come back just now (D-173).
    var checksFirst by remember { mutableStateOf(false) }
    // A virtual folder is a real ExoPlayer playlist: video N advances to N+1 automatically.
    val queue = remember(video.relativePath, playlist) {
        val entries = playlist.ifEmpty { listOf(video) }
        entries.distinctBy { it.relativePath }.ifEmpty { listOf(video) }
    }
    val initialIndex = remember(video.relativePath, queue) { queue.indexOfFirst { it.relativePath == video.relativePath }.coerceAtLeast(0) }
    // Once a player has had video effects set (even an empty list), Media3 keeps sending every frame through its
    // GPU effects pipeline, which costs speed (a 120 fps video stalled at ~100). Without smoothing the player must
    // never touch effects, so switching smoothing off rebuilds the player at the same spot instead.
    var playerGeneration by remember { mutableIntStateOf(0) }
    val handover = remember { PlayerHandover() }
    val effectsUsed = remember { booleanArrayOf(false) }
    val reserve = remember { arrayOfNulls<ReserveControl>(1) }
    // Away from home Auto changes the size of a film while it plays (Phase 5D).
    val auto = remember { server?.let { AutoPlay(it.streams.client, { it.playback }, soundPicks) { line -> AppDiagnostics.record(context, "quality", line) } } }
    val player = remember(queue, profile, playerGeneration) {
        AppDiagnostics.record(context, "player", "open")
        effectsUsed[0] = false
        val renderers = NativeSvpRenderersFactory(context, nativeController).setEnableDecoderFallback(true)
        // Size the sample buffer to the device: tablets with plenty of heap keep the full 96 MB
        // for 4K Wi-Fi jitter, smaller devices get less so playback never competes with the UI.
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val bufferBytes = when {
            activityManager.isLowRamDevice -> 32 * 1024 * 1024
            activityManager.memoryClass >= 256 -> 96 * 1024 * 1024
            else -> 64 * 1024 * 1024
        }
        // At 28 Mbps, 20 seconds needs about 70 MB. Bound sample memory while
        // allowing a useful buffer for Wi-Fi jitter; do not force software decoding.
        val control = ReserveControl(bufferBytes).also { reserve[0] = it }
        ExoPlayer.Builder(context, renderers).setLoadControl(control).build().apply {
            // When a video has several audio languages, start with English (a video with no English track plays its default).
            trackSelectionParameters = trackSelectionParameters.buildUpon().setPreferredAudioLanguage("en").build()
            if (smooth60 && nativeAvailable) {
                setVideoEffects(nativeEffects)
                effectsUsed[0] = true
            }
            setVideoFrameMetadataListener { timeUs, releaseNs, _, _ ->
                nativeFrames.incrementAndGet()
                auto?.pictures?.shown(releaseNs)
                // The film's rate is measured from its pictures, for a file that names none.
                com.deepak.videolibrary.player.ScreenAsk.picture(timeUs)
            }
            // Audio attributes and how calls are handled are set by the effect further down (pausesFor).
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_NETWORK)
            val factory = smbSourceFactory(context, profile)
            val phoneFactory = phoneSourceFactory(context)
            startQueue(queue.map { item -> localMediaSource(item, factory, phoneFactory) }, initialIndex, handover.point)
            playWhenReady = false
        }
    }
    // Which of the player's reports is a new place of a film; one for this visit, so a new player carries on with it.
    val keeper = remember { vm.newPlaceKeeper() }
    val reports = remember(player) {
        PlaceReports(player, pathAt = { index -> queue.getOrElse(index) { video }.relativePath }) { path, at, length, atOnce ->
            vm.keepPlace(keeper, path, at, length, atOnce)
        }
    }
    val queueEnded by rememberUpdatedState(onQueueEnded)
    val filmEnd = remember(player) { FilmEnd(player, nativeFrames::get) { queueEnded() } }
    // Picture in picture now: the Start button in the options (design phase: no longer in the top bar).
    val enterPip: (() -> Unit)? = if (activity?.packageManager?.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) == true) ({
        val size = player.videoSize
        val ratio = if (size.height > 0) size.width.toFloat() * size.pixelWidthHeightRatio / size.height else 16f / 9f
        runCatching { activity.enterPictureInPictureMode(PictureInPictureParams.Builder()
            .setAspectRatio(Rational((ratio.coerceIn(0.42f, 2.39f) * 1000).roundToInt(), 1000)).build()) }
    }) else null
    // What this player's films play as, once chosen, and the ones being chosen now (by path).
    val planned = remember(player) { mutableStateMapOf<String, PlannedStream>() }
    val opening = remember(player) { mutableStateMapOf<String, Boolean>() }
    var waitedMs by remember(player) { mutableLongStateOf(0L) }
    // Goes up when another film of the list has come up: its saved place is read then.
    var transitionSerial by remember { mutableIntStateOf(0) }
    /**
     * Recreates the player at the same video and moment; it gets smoothing only if smoothing is on at that point. A
     * paused film stays paused, unless [keepPause] is off.
     */
    fun rebuildPlayer(keepPause: Boolean = true) {
        val at = player.currentMediaItemIndex.coerceAtLeast(0) to player.currentPosition.coerceAtLeast(0)
        val path = queue.getOrNull(at.first)?.relativePath
        if (path != null) soundPicks.handOver(path, planned[path], player)
        if (handover.giveWay(reports.placed, at, player.playWhenReady, keepPause)) transitionSerial++
        noPicture.startingAgain()
        playerGeneration++
    }
    if (auto != null) AutoEyes(player, auto, { queue.getOrNull(player.currentMediaItemIndex)?.relativePath }, planned) { rebuildPlayer() }
    LaunchedEffect(player, smooth60, nativeAvailable, nativeEffects) {
        if (smooth60 && nativeAvailable) {
            // Effects only take hold on a player that had them from the start: a player built without smoothing
            // ignores them (smoothing switched back on stayed at the plain frame rate). Rebuild it with smoothing.
            if (effectsUsed[0]) player.setVideoEffects(nativeEffects) else rebuildPlayer()
        } else if (effectsUsed[0]) {
            rebuildPlayer()
        }
    }
    // The smoothing asks to step aside for a film of the list when the film's pictures show it (the file named no rate).
    nativeController.films = queue.size
    val queueNow by rememberUpdatedState(queue)
    DisposableEffect(nativeController) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        nativeController.onAside = { index, why ->
            main.post {
                val path = queueNow.getOrNull(index)?.relativePath
                if (path != null && path !in smoothAside) {
                    sixty.films.aside(path, why)
                    smoothAside = smoothAside + (path to why)
                    sayNow(SmoothLog.line("off", "why" to why))
                }
            }
        }
        onDispose { nativeController.onAside = null }
    }
    // Another list in this screen: what smoothing learned about the film before doesn't count for the new one.
    DisposableEffect(queue) { onDispose { nativeController.forgetFilm() } }
    // The engine says on the process's error output when it leaves the graphics chip. That is read while a player with
    // smoothing is on screen, and put back when it goes.
    DisposableEffect(smooth60, nativeAvailable) {
        val reads = smooth60 && nativeAvailable
        if (reads) com.deepak.videolibrary.player.EngineErrorOutput.start(NativeSvpTuning::engineSays)
        onDispose { if (reads) com.deepak.videolibrary.player.EngineErrorOutput.stop() }
    }
    // Ask the system for steady (non-throttling-spike) performance while smoothing, where it supports that.
    DisposableEffect(activity, smooth60, nativeAvailable) {
        val window = activity?.window
        val power = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        val sustained = smooth60 && nativeAvailable && window != null && power?.isSustainedPerformanceModeSupported == true
        if (sustained) runCatching { window?.setSustainedPerformanceMode(true) }
        onDispose { if (sustained) runCatching { window?.setSustainedPerformanceMode(false) } }
    }
    // Quality watchdog for every native mode; its rules are SmoothingWatch's. Nothing is judged in the first three seconds
    // of playing. More than ten pictures missing from 60 in each of two seconds in a row, or more than two a second over
    // ten seconds, lower the level by one step (on the same engine); at the smallest size a Snapdragon GPU falls back to
    // the CPU engine. A stall report from the OpenCL wrapper falls back to the CPU straight away. After two calm minutes
    // (and at least three minutes after the last step down) it steps back up towards the chosen quality.
    val currentGpuLevel by rememberUpdatedState(gpuLevel)
    val currentCpuLevel by rememberUpdatedState(cpuLevel)
    val gpuTarget by rememberUpdatedState(minOf(quality, gpuAllowed, heatCap, modeCap))
    val cpuTarget by rememberUpdatedState(minOf(quality, 0))
    // Heat: a warm phone plays 900p at most, lowered at once and before the engine falls behind; a hot one is lowered
    // further, how early depends on the power mode. Raised again one step at a time after 90 calm seconds, and only
    // as a film starts, jumps or stands still, where the change of size isn't seen.
    LaunchedEffect(smooth60, nativeAvailable, powerMode) {
        if (!(smooth60 && nativeAvailable)) return@LaunchedEffect
        val power = context.getSystemService(android.os.PowerManager::class.java) ?: return@LaunchedEffect
        val heat = com.deepak.videolibrary.player.SmoothingWatch.Heat()
        var lastStatus = -1
        var lastAllowed = -1
        var quiet = true // a player that opens has shown nothing yet
        var begun = false
        while (true) {
            batterySaver = power.isPowerSaveMode
            val status = power.currentThermalStatus
            deviceNotes.heat = status
            // Android's forecast for ten seconds ahead, asked every ten seconds only: asked often, it answers nothing.
            if (sixty.heat.forecastDue(SystemClock.elapsedRealtime()) && Build.VERSION.SDK_INT >= 30) {
                deviceNotes.headroom = runCatching { SmoothLog.forecast(power.getThermalHeadroom(10)) }.getOrNull()
            }
            // How far the graphics chip is held back, where the device tells an app; never read on the main thread here.
            val chipShare = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.deepak.videolibrary.player.DeviceHeat.chipShare() }
            val allowed = com.deepak.videolibrary.player.SmoothingWatch.allowedByHeat(powerMode, status, chipShare, heatCap)
            if (status != lastStatus || allowed != lastAllowed) {
                lastStatus = status
                lastAllowed = allowed
                GpuPlaybackReport.log(context, "thermal status=$status powerMode=$powerMode batterySaver=$batterySaver headroom=${deviceNotes.headroom ?: "-"}" +
                    " chipShare=${chipShare?.let { SmoothLog.decimal(it.toDouble(), 2) } ?: "-"} allowed=$allowed")
            }
            // As smoothing begins (the player opens, or "60" is switched on) nothing smoothed has been shown: the cap
            // is what heat allows now. After that it comes down at once and goes up only at a quiet moment.
            val cap = if (begun) heat.cap(SystemClock.elapsedRealtime(), allowed, heatCap, quiet) else heat.begin(allowed)
            if (cap < heatCap) {
                // The note only where the size that plays gets smaller by it, and once for a film.
                val smaller = sixty.heat.smaller(cap, NativeSvpTuning.lastStream?.contains("OpenCL") == true)
                heatCap = cap
                levelNote.because("heat")
                AppDiagnostics.record(context, "native-quality", "heat: capped at ${NativeSvpTuning.LEVEL_NAMES[cap]}")
                if (begun && smaller && sixty.heat.sayWarm()) sixty.note.show(com.deepak.videolibrary.player.DeviceHeat.note(status, NativeSvpTuning.LEVEL_NAMES[cap]))
            } else if (cap > heatCap) {
                heatCap = cap
                levelNote.because("heat")
                AppDiagnostics.record(context, "native-quality", "heat: raised to ${NativeSvpTuning.LEVEL_NAMES[heatCap]}")
            }
            begun = true
            quiet = sixty.heat.await(2000)
        }
    }
    LaunchedEffect(player, smooth60, nativeAvailable) {
        if (!(smooth60 && nativeAvailable)) return@LaunchedEffect
        val stallLog = NativeSvpTuning.stallLog(context)
        // Reading and writing the log files happens off the main thread, so it can never hold up a frame.
        suspend fun stallCount() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { stallLog.readText() }.getOrDefault("").split("=== OpenCL stall").size
        }
        val clock = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
        var stallsBefore = stallCount()
        var lastOutputs = NativeSvpTuning.outputs.get()
        var lastNewInputs = NativeSvpTuning.newInputs.get()
        var lastLeft = NativeSvpTuning.leftOut.now()
        var lastPictures = NativeSvpTuning.newPictures.get()
        var lastInputs = NativeSvpTuning.inputs.get()
        var lastDropped = player.videoDecoderCounters?.droppedBufferCount ?: 0
        nativeController.lateness.take() // what was gathered before this loop began belongs to no second of it
        nativeController.aim.forget()
        NativeSvpTuning.steps.take()
        NativeSvpTuning.fences.take()
        // The app's and the device's memory and the clock speeds, read every second, never on the main thread.
        val pageBytes = runCatching { android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE) }.getOrDefault(4096L)
        fun text(path: String): String? = runCatching { java.io.File(path).readText() }.getOrNull()
        val cpuFiles = List(Runtime.getRuntime().availableProcessors()) { "/sys/devices/system/cpu/cpu$it/cpufreq/scaling_cur_freq" }
        // The graphics chip's clock stands in another place on each family of chips, and most devices don't tell an app.
        var gpuFile: String? = null
        fun readMemory() {
            deviceNotes.rssMb = SmoothLog.rssMb(text("/proc/self/statm").orEmpty(), pageBytes)
            deviceNotes.nativeMb = (android.os.Debug.getNativeHeapAllocatedSize() / (1024 * 1024)).toInt()
            deviceNotes.availMb = SmoothLog.availMb(text("/proc/meminfo").orEmpty())
            deviceNotes.cpuMhz = SmoothLog.mhz(cpuFiles.map { text(it) })
            deviceNotes.gpuMhz = SmoothLog.mhz(listOfNotNull(gpuFile).map { text(it) })
        }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            gpuFile = (listOf("/sys/class/kgsl/kgsl-3d0/gpuclk", "/sys/kernel/gpu/gpu_clock", "/sys/class/misc/mali0/device/clock") +
                runCatching { java.io.File("/sys/class/devfreq").list().orEmpty().filter { n -> listOf("mali", "gpu", "kgsl").any { it in n } }.map { "/sys/class/devfreq/$it/cur_freq" } }.getOrDefault(emptyList()))
                .firstOrNull { text(it)?.trim()?.toLongOrNull() != null }
            readMemory()
            // What smoothing is set to, once for each playback: the numbers behind every line that follows.
            val settingsLine = GpuPlaybackReport.settings(context).line()
            android.util.Log.i(SmoothLog.TAG, settingsLine)
            GpuPlaybackReport.log(context, settingsLine)
        }
        GpuPlaybackReport.log(context, "--- playback session ${java.util.Date()} ---")
        // The screen's refreshes, looked at twice a second as the player's library does: where the smoothing's
        // pictures aim within a refresh is counted against them.
        launch { com.deepak.videolibrary.player.RefreshClock.watch(context, nativeController.aim) }
        var lastCount = nativeFrames.get()
        var lastAt = SystemClock.elapsedRealtime()
        // When the level goes down a step and when it comes up again is the watch's to say.
        val watch = com.deepak.videolibrary.player.SmoothingWatch()
        var shownEver = false // this film has shown a picture in this player
        var shownFor = ""
        // What the smoothing does by itself is told in the player's own note, which is never cut.
        fun tell(text: String) = sixty.note.show(text)
        while (true) {
            delay(1000)
            val now = SystemClock.elapsedRealtime()
            val count = nativeFrames.get()
            val stretchMs = now - lastAt
            val shownNow = count - lastCount
            val fps = shownNow * 1000f / stretchMs.coerceAtLeast(1L)
            lastCount = count
            lastAt = now
            val stream = NativeSvpTuning.lastStream
            val onGpu = stream?.contains("OpenCL") == true
            val onAdrenoGpu = NativeSvpTuning.lastAdreno && onGpu
            val outputsNow = NativeSvpTuning.outputs.get()
            val newInputsNow = NativeSvpTuning.newInputs.get()
            val leftNow = NativeSvpTuning.leftOut.now()
            val leftOut = com.deepak.videolibrary.player.LeftOutCount.leftOut(lastLeft, leftNow)
            val lateWithout = com.deepak.videolibrary.player.LeftOutCount.late(lastLeft, leftNow)
            val picturesNow = NativeSvpTuning.newPictures.get()
            val inputsNow = NativeSvpTuning.inputs.get()
            val droppedNow = player.videoDecoderCounters?.also { it.ensureUpdated() }?.droppedBufferCount ?: 0
            val engine = NativeSvpTuning.lastEngine
            val levelNow = if (onGpu) currentGpuLevel else currentCpuLevel
            if (stream != null) levelNote.seen(levelNow)?.let { NativeSvpTuning.say(it) }
            // What "60" did in this second, for Android's log (the fixed film test reads it) and for the report's file.
            val stepTimes = NativeSvpTuning.steps.take()
            // Where this second's pictures aimed within the screen's refresh.
            nativeController.aim.speed = player.playbackParameters.speed
            val aimed = nativeController.aim.second()
            val logLine = SmoothSecond(
                ms = stretchMs, run = NativeSvpTuning.runs.get(), state = player.playbackState, playing = player.isPlaying,
                speed = player.playbackParameters.speed, posS = player.currentPosition / 1000.0,
                shown = shownNow, engineOut = (outputsNow - lastOutputs).toInt(), newPictures = (picturesNow - lastPictures).toInt(),
                inputs = (inputsNow - lastInputs).toInt(), dropped = SmoothLog.since(lastDropped, droppedNow),
                waiting = NativeSvpTuning.waiting.get(), steps = stepTimes,
                level = levelNow, cap = sessionCap,
                width = engine?.width ?: 0, height = engine?.height ?: 0, backend = engine?.backend ?: "-",
                late = nativeController.lateness.take(),
                engineMsgs = NativeSvpTuning.engineSaid.get(), otherMsgs = com.deepak.videolibrary.player.EngineErrorOutput.others,
                heat = deviceNotes.heat, headroom = deviceNotes.headroom, rssMb = deviceNotes.rssMb, nativeMb = deviceNotes.nativeMb,
                availMb = deviceNotes.availMb, cpuMhz = deviceNotes.cpuMhz, gpuMhz = deviceNotes.gpuMhz, asks = NativeSvpTuning.asking,
                newInputs = (newInputsNow - lastNewInputs).toInt(),
                skipped = leftOut, lateWithout = lateWithout,
                wantSame = aimed.same, wantGaps = aimed.gaps, aimMs = aimed.offNs?.let { SmoothLog.msOf(it) } ?: "-",
                fences = NativeSvpTuning.fences.take(),
            ).line()
            lastDropped = droppedNow
            android.util.Log.i(SmoothLog.TAG, logLine)
            // A film that sticks: where Media3's threads and the smoothing's worker stand is written down, once, and not from this thread.
            val stuck = stuckWatch.second(now, player.playbackState == Player.STATE_BUFFERING, player.bufferedPosition - player.currentPosition, player.isPlaying, shownNow)
            if (stuck != null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.deepak.videolibrary.player.ThreadPlaces.lines(stuck).forEach { NativeSvpTuning.say(it) }
            }
            // A film that sticks is built anew, as after a passing error of the engine: at the same place with smoothing
            // still on, up to three times for a film; after that the film plays without it.
            if (playingPath != shownFor) { shownFor = playingPath; shownEver = false }
            if (shownNow > 0) shownEver = true
            val length = player.duration
            // Only while a picture can be shown at all: not with the screen off behind the small floating window.
            val canShow = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            val mayStand = shownEver && canShow && (length == C.TIME_UNSET || player.currentPosition < length - 10_000L)
            val anew = if (NativeSvpTuning.stuckGuard) stuckGuard.second(now, stuck, shownNow, player.isPlaying,
                canShow && player.playbackState == Player.STATE_BUFFERING, player.bufferedPosition - player.currentPosition, mayStand,
                nativeController.placeUs, nativeController.newestFilmUs) else null
            if (anew != null) {
                val tries = if (smoothRetry.first == playingPath) smoothRetry.second else 0
                if (tries < 3) {
                    sayNow(SmoothLog.line("retry", "n" to tries + 1, "why" to "stuck-$anew"))
                    smoothRetry = playingPath to tries + 1
                } else {
                    smoothFailedPath = playingPath
                    sayNow(SmoothLog.line("off", "why" to "stuck-$anew", "tries" to tries))
                    tell("Smoothing unavailable for this video; using normal playback")
                }
                rebuildPlayer()
                return@LaunchedEffect
            }
            // What happened once in this second (the engine opened, closed, said something) goes into the file before the second's own line.
            val stamp = clock.format(java.util.Date())
            val notes = NativeSvpTuning.notes.take()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                notes.forEach { GpuPlaybackReport.log(context, "$stamp $it") }
                GpuPlaybackReport.log(context, "$stamp $logLine")
                readMemory()
            }
            val taken = (inputsNow - lastInputs).toInt()
            val fed = taken > 0
            lastOutputs = outputsNow
            lastNewInputs = newInputsNow
            lastLeft = leftNow
            lastPictures = picturesNow
            lastInputs = inputsNow
            val stallsNow = if (onAdrenoGpu) stallCount() else stallsBefore
            if (onAdrenoGpu && stallsNow > stallsBefore) {
                stallsBefore = stallsNow
                // One stall can be a passing driver hiccup: use the CPU engine for now, and give up on the GPU for
                // good only after the third stall.
                val stalls = prefs.getInt("native_gpu_stalls_$versionCode", 0) + 1
                prefs.edit().putInt("native_gpu_stalls_$versionCode", stalls).apply()
                if (stalls >= 3) prefs.edit().putBoolean(gpuFailedKey, true).apply()
                adrenoGpu = false
                levelNote.because("stall")
                watch.stalled()
                AppDiagnostics.record(context, "native-quality", "GPU stalled, CPU engine")
                tell("GPU smoothing stalled; switched to the CPU engine")
                continue
            }
            val step = watch.second(com.deepak.videolibrary.player.SmoothingWatch.Second(
                nowMs = now, playing = player.isPlaying && stream != null && canShow, speed = player.playbackParameters.speed, fed = fed,
                positionMs = player.currentPosition, shownFps = fps,
                level = if (onGpu) currentGpuLevel else currentCpuLevel, target = if (onGpu) gpuTarget else cpuTarget,
                canLeaveTheChip = onAdrenoGpu,
                filmWidth = filmSize.first, filmHeight = filmSize.second, failedPixels = failedPixels(hdrVideo),
                fullSize = planned[playingPath]?.plan !is StreamPlan.Converted,
                failedSettled = prefs.getBoolean(settledKey(hdrVideo), false),
                // What tells whether the engine itself was the cause of a slow second.
                run = NativeSvpTuning.runs.get(), inputs = taken, filmFps = nativeController.fileRate,
                // The worker's waiting for a free texture: what ended in this second, and a wait that is still going on.
                workerWaitMs = stepTimes[com.deepak.videolibrary.player.SmoothStep.WAIT].sumUs / 1000f +
                    NativeSvpTuning.waitsSinceNs.let { if (it == 0L) 0f else ((System.nanoTime() - it) / 1e6f).coerceIn(0f, 1000f) },
                panelOpen = panelOpen[0],
                hdr = hdrVideo, asking = NativeSvpTuning.asking, engineWidth = engine?.width ?: 0, engineHeight = engine?.height ?: 0,
                leftOut = leftOut, lateWithout = lateWithout * 1000f / stretchMs.coerceAtLeast(1L),
            ))
            when (step) {
                is com.deepak.videolibrary.player.SmoothingWatch.Step.Down -> {
                    sessionCap = step.to
                    levelNote.because("slow")
                    AppDiagnostics.record(context, "native-quality", "down to ${NativeSvpTuning.LEVEL_NAMES[step.to]} at ${step.fps} fps")
                    tell("Smoothing kept up only at ${step.fps} fps; lowered to ${NativeSvpTuning.LEVEL_NAMES[step.to]}")
                    // The size that was left is kept for the device: the smallest one that was too much for films of this kind.
                    val kept = failedPixels(hdrVideo)
                    if (NativeSvpTuning.rememberFailed && step.failedPixels > 0 && (kept == 0L || step.failedPixels < kept)) {
                        prefs.edit().putLong(failedKey(hdrVideo), step.failedPixels).apply()
                        NativeSvpTuning.say(SmoothLog.line("failed", "what" to "kept", "hdr" to (if (hdrVideo) 1 else 0), "pixels" to step.failedPixels, "level" to step.to))
                    }
                    // It was a size that had failed before and was tried again from below: no more tries in this app version.
                    if (NativeSvpTuning.rememberFailed && step.settled) {
                        prefs.edit().putBoolean(settledKey(hdrVideo), true).apply()
                        NativeSvpTuning.say(SmoothLog.line("failed", "what" to "settled", "hdr" to (if (hdrVideo) 1 else 0), "pixels" to step.failedPixels, "level" to step.to))
                    }
                }
                com.deepak.videolibrary.player.SmoothingWatch.Step.LeaveTheChip -> {
                    // For this playback only (a busy or hot moment); the GPU is tried again next time.
                    adrenoGpu = false
                    levelNote.because("slow")
                    AppDiagnostics.record(context, "native-quality", "GPU too slow at lowest level, CPU engine")
                    tell("GPU smoothing could not keep up even at 720p; switched to the CPU engine")
                }
                is com.deepak.videolibrary.player.SmoothingWatch.Step.Up -> {
                    sessionCap = step.to
                    if (startCap < step.to) startCap = step.to // the watch goes up into a size that had been too much
                    levelNote.because("calm")
                    AppDiagnostics.record(context, "native-quality", "up to ${NativeSvpTuning.LEVEL_NAMES[step.to]}")
                    tell("Smoothing raised to ${NativeSvpTuning.LEVEL_NAMES[step.to]}")
                }
                com.deepak.videolibrary.player.SmoothingWatch.Step.Off -> {
                    // Nothing smaller is left and no other engine: this film plays without smoothing.
                    smoothFailedPath = playingPath
                    sayNow(SmoothLog.line("off", "why" to "slow"))
                    AppDiagnostics.record(context, "native-quality", "too slow at the smallest size, smoothing off for this video")
                    tell("Smoothing can't keep up with this video; using normal playback")
                }
                com.deepak.videolibrary.player.SmoothingWatch.Step.Forget -> {
                    // The size that had been too much holds now: it is no longer kept.
                    NativeSvpTuning.say(SmoothLog.line("failed", "what" to "forgotten", "hdr" to (if (hdrVideo) 1 else 0), "pixels" to failedPixels(hdrVideo), "level" to (if (onGpu) currentGpuLevel else currentCpuLevel)))
                    prefs.edit().remove(failedKey(hdrVideo)).remove(settledKey(hdrVideo)).apply()
                    AppDiagnostics.record(context, "native-quality", "a size that had been too much holds again")
                }
                null -> Unit
            }
        }
    }
    // Runs always (not only with the on-screen numbers) so the playback report can show how normal playback went.
    LaunchedEffect(player) {
        var lastCount = -1
        var lastAt = 0L
        var lastNativeCount = nativeFrames.get()
        while (true) {
            delay(1000)
            val counters = player.videoDecoderCounters
            counters?.ensureUpdated()
            val count = counters?.renderedOutputBufferCount ?: 0
            val now = SystemClock.elapsedRealtime()
            if (lastCount in 0..count && now > lastAt && player.isPlaying) decodedFps = (count - lastCount) * 1000f / (now - lastAt)
            // While a film's own ask of the screen is in force, the player library's own wish for the screen's rate is
            // left out; for every other film it stays as it is.
            val rateWish = if (com.deepak.videolibrary.player.ScreenAsk.asked) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
            if (player.videoChangeFrameRateStrategy != rateWish) player.videoChangeFrameRateStrategy = rateWish
            val nativeCount = nativeFrames.get()
            if (lastAt > 0 && now > lastAt && player.isPlaying) nativeShownFps = (nativeCount - lastNativeCount) * 1000f / (now - lastAt)
            lastNativeCount = nativeCount
            lastCount = count
            lastAt = now
            fileFps = player.videoFormat?.frameRate?.takeIf { it > 0f } ?: 0f
            if (fileFps > 61f) highFpsVideo = true
            displayHz = activity?.window?.decorView?.display?.refreshRate ?: 0f
            if (!nativeInUse && player.isPlaying) {
                val display = activity?.window?.decorView?.display
                val modes = display?.supportedModes?.map { "%.0f".format(it.refreshRate) }?.distinct()?.joinToString("/")
                NativeSvpTuning.logNormal(
                    java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) +
                        " shown=${"%.1f".format(decodedFps)}fps file=${player.videoFormat?.frameRate ?: -1f}fps " +
                        "dropped=${counters?.droppedBufferCount} skipped=${counters?.skippedOutputBufferCount} " +
                        "display=${"%.0f".format(displayHz)}Hz modes=$modes pos=${player.currentPosition / 1000}s " +
                        "${player.videoFormat?.width}x${player.videoFormat?.height} ${player.videoFormat?.sampleMimeType}",
                )
            }
        }
    }
    var currentIndex by remember { mutableIntStateOf(initialIndex) }
    val activeVideo = queue.getOrElse(currentIndex) { video }
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsInteraction by remember { mutableIntStateOf(0) }
    var showTracks by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    SideEffect { panelOpen[0] = showTracks || showSettings || showQuality || showQueue }
    fun revealControls() {
        controlsVisible = true
        controlsInteraction++
    }
    val orientation = remember(activity) { com.deepak.videolibrary.ui.PlayerOrientation(activity) }
    DisposableEffect(orientation) { onDispose { orientation.restore() } }
    // Turn the screen to match every video. The player only reports a size change when the size differs from the
    // previous video, so also check the current picture size regularly and when the next video starts.
    LaunchedEffect(player, orientation) {
        while (true) {
            val size = player.videoSize
            val format = player.videoFormat
            val quarterTurn = size.unappliedRotationDegrees == 90 || size.unappliedRotationDegrees == 270 ||
                (size.width == 0 && (format?.rotationDegrees == 90 || format?.rotationDegrees == 270))
            val w = if (size.width > 0) (size.width * size.pixelWidthHeightRatio).toInt() else format?.width ?: 0
            val h = if (size.height > 0) size.height else format?.height ?: 0
            if (w > 0 && h > 0) {
                if (quarterTurn) orientation.onVideoShape(h, w) else orientation.onVideoShape(w, h)
            }
            delay(400)
        }
    }
    DisposableEffect(activity) {
        val window = activity?.window
        val beforeBrightness = window?.attributes?.screenBrightness
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val behavior = controller?.systemBarsBehavior
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        // Light icons over the black video, even in a light app theme; the theme's choice comes back on close.
        val lightBars = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = false
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            if (lightBars != null) controller?.isAppearanceLightStatusBars = lightBars
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (behavior != null)controller?.systemBarsBehavior = behavior
            if (window != null &&
                beforeBrightness != null
            ) {
                val attrs = window.attributes
                attrs.screenBrightness = beforeBrightness
                window.attributes = attrs
            }
        }
    }
    LaunchedEffect(controlsVisible, controlsInteraction, currentIndex, showTracks, showSettings, showQuality, controlsTimeout) {
        if (controlsVisible && !showTracks && !showSettings && !showQuality) {
            delay(controlsTimeout)
            controlsVisible = false
        }
    }
    val aspectModes =
        listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT,
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            AspectRatioFrameLayout.RESIZE_MODE_FILL,
            AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH,
            AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT,
        )
    val aspectLabels = listOf("Fit", "Crop", "Stretch", "Width", "Height")
    var aspectIndex by remember { mutableIntStateOf(0) }
    val aspect = aspectModes[aspectIndex]
    var zoom by remember { mutableFloatStateOf(1f) }
    // Chosen in Settings, Player.
    val holdSpeed = remember { prefs.getFloat("hold_speed", 1.5f) }
    val pipEnabled = remember { prefs.getBoolean("pip_enabled", false) }
    // Playback speed for this visit to the player (the speed button steps through SPEED_STEPS).
    var speed by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(player, speed) { player.setPlaybackSpeed(speed) }
    // Screen lock: touches do nothing until Unlock is tapped (or Back is pressed).
    var locked by remember { mutableStateOf(false) }
    var unlockHint by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(player.playWhenReady) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var retry by remember { mutableIntStateOf(0) }
    var retryPending by remember { mutableStateOf(false) }
    var boost by remember { mutableStateOf(false) }
    var gestureMessage by remember { mutableStateOf("") }
    var lastTapTime by remember { mutableLongStateOf(0L) }
    // Double-tap jumps add up while you keep tapping (each more tap on the same side is another 10 s), and the player
    // jumps once at the end (4 Nov 2026): every jump restarts smoothing, and many in a row could stall playback.
    var tapJumpTarget by remember { mutableStateOf<Long?>(null) }
    var tapJumpJob by remember { mutableStateOf<Job?>(null) }
    var lastTapSide by remember { mutableIntStateOf(-1) }
    var seekingGesture by remember { mutableStateOf(false) }
    var seekingTarget by remember { mutableLongStateOf(0L) }

    /** Jumps the player and moves the seek bar with it straight away, so the bar never snaps back for a moment. */
    fun seekPlayer(target: Long) {
        position = target.coerceAtLeast(0L)
        player.seekTo(target)
    }

    LaunchedEffect(player) {
        playSources = emptyList()
        if (server != null) {
            // Where to play from: this waits only when an old Server state needs a fresh check (D-083). Items that
            // can play from the server get its stream; the rest keep today's sources.
            val (state, chosen) = withContext(Dispatchers.IO) {
                // Server-only (D-132): no drive to start on while a check runs, so the check is waited for (6 s at most).
                val state = when {
                    serverOff -> null
                    serverOnly || checksFirst -> server.hub.beforeServerOnlyPlay()
                    else -> server.hub.beforePlay()
                }
                state to queue.map { item ->
                    val choice = choosePlaySource(item.relativePath, item.serverId, state, server.status.value.removed, serverOnly)
                    val id = item.serverId
                    val url = if (choice is PlaySource.Server && id != null) server.streams.url(id, choice.via) else null
                    // Not paired any more: no stream address, so it plays over SMB (server-only: nothing to play from).
                    if (choice is PlaySource.Server && url == null) {
                        (if (serverOnly) PlaySource.Unavailable else PlaySource.Smb) to null
                    } else {
                        choice to url
                    }
                }
            }
            checksFirst = false
            val asksDrive = queue.mapIndexed { i, item -> asksTheDriveFirst(chosen[i].first, item.serverId, state) }
            if (chosen.any { it.second != null } || true in asksDrive) {
                val serverFactory = filmFileFactory(OkHttpDataSource.Factory(server.streams.client))
                val pick = vm.qualityPick
                /** Chosen when the player opens the film (D-152). Whatever goes wrong, it plays at full size. */
                suspend fun chosenFor(item: VideoEntity, id: String, via: Address, original: MediaSource): MediaSource = try {
                    val staysFull = withContext(Dispatchers.Main) {
                        opening[item.relativePath] = true
                        soundPicks.staysFull(item.relativePath, player.takeIf { item.relativePath == playingPath })
                    }
                    val began = SystemClock.elapsedRealtime()
                    val device = deviceVideo ?: withContext(Dispatchers.IO) { readDeviceVideo(context) }
                    auto?.opens(item.relativePath)
                    val stream = planStream(
                        id, via, pick, device, server.playback, originalShows = noPicture.originalShows(item.relativePath),
                        sound = soundPicks[item.relativePath], staysFull = staysFull,
                    )
                    withContext(Dispatchers.Main) {
                        deviceVideo = device
                        planned[item.relativePath] = stream
                        opening.remove(item.relativePath)
                        if (missedItsPick(pick, stream)) {
                            fellBack[item.relativePath] = true
                            if (item.relativePath == playingPath) sayFullSize()
                        }
                        if (stream.plan is StreamPlan.Converted && stream.reason != ChoiceReason.PICKED && item.relativePath == playingPath &&
                            noPicture.tellOnce(item.relativePath)
                        ) {
                            android.widget.Toast.makeText(context, COPY_INSTEAD_TEXT, android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                    val copy = stream.plan as? StreamPlan.Converted
                    AppDiagnostics.record(
                        context, "quality",
                        "via=$via plan=${copy?.name ?: "original"} reason=${stream.reason} speedKbps=${stream.speedBps?.div(1_000)} " +
                            "tookMs=${SystemClock.elapsedRealtime() - began}",
                    )
                    auto?.source(item.relativePath, original.mediaItem, stream, via, pick, device, noPicture.originalShows(item.relativePath))
                        ?: if (copy == null) original else convertedSource(server.streams.client, copy.url)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppDiagnostics.record(context, "quality", "failed ${e.javaClass.simpleName}")
                    withContext(Dispatchers.Main) { opening.remove(item.relativePath) }
                    original
                }
                suspend fun onlyAtHome(item: VideoEntity): Boolean {
                    withContext(Dispatchers.Main) { opening[item.relativePath] = true }
                    return server.playsOnlyAtHome().also { withContext(Dispatchers.Main) { opening.remove(item.relativePath) } }
                }
                val smb = smbSourceFactory(context, profile)
                val phone = phoneSourceFactory(context)
                player.useSources(
                    queue.mapIndexed { i, item ->
                        val via = (chosen[i].first as? PlaySource.Server)?.via
                        val url = chosen[i].second
                        val id = item.serverId
                        if (url == null || via == null || id == null) {
                            val local = localMediaSource(item, smb, phone)
                            return@mapIndexed if (asksDrive[i]) unlessOnlyAtHome(local) { onlyAtHome(item) } else local
                        }
                        val stream = MediaItem.fromUri(url.toString())
                        val original = SubtitlesStopNothing(serverFactory.createMediaSource(stream))
                        if (playsOriginalAtOnce(via, pick, item.relativePath in fellBack, noPicture.originalShows(item.relativePath))) original
                        else ChosenSource(stream) { chosenFor(item, id, via, original) }
                    },
                )
            }
            playSources = chosen.map { it.first }
            // Server-only (D-132): no drive to fall back on. Say so and wait for Retry, which asks the server again.
            if (playSources.getOrNull(handover.point?.first ?: initialIndex) is PlaySource.Unavailable) {
                message = com.deepak.videolibrary.server.SERVER_UNREACHABLE
                rebuildOnRetry = true
                return@LaunchedEffect
            }
        }
        if (handover.point != null) {
            // Built again: it has stood at its film and moment from the start, and a jump made since holds.
            currentIndex = player.currentMediaItemIndex.coerceAtLeast(0)
            playingPath = queue.getOrNull(currentIndex)?.relativePath ?: playingPath
        } else {
            val saved = vm.placeBeforePlay(video)
            val resume = if (saved != null && !(saved.durationMs > 0 && saved.positionMs >= saved.durationMs - 10_000)) saved.positionMs else 0L
            reports.startAt(initialIndex, resume.coerceAtLeast(0)) { keeper.open(video.relativePath, resume.coerceAtLeast(0)) }
        }
        reports.placed = true
        player.prepare()
        if (!handover.paused && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) player.play()
        handover.taken()
        var saves = 0
        var waitingSince = 0L
        var loadedTo = 0L
        while (true) {
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.coerceAtLeast(0)
            isPlaying = player.playWhenReady
            val now = SystemClock.elapsedRealtime()
            waitingSince = if (player.playbackState != Player.STATE_BUFFERING) 0L else if (waitingSince == 0L) now else waitingSince
            waitedMs = if (waitingSince == 0L) 0L else now - waitingSince
            currentIndex = player.currentMediaItemIndex.coerceAtLeast(0)
            playingPath = queue.getOrNull(currentIndex)?.relativePath ?: playingPath
            val loaded = player.bufferedPosition
            // Right after a jump this is only the new place: nothing has come in yet.
            if (loaded > loadedTo && player.totalBufferedDuration > 0) {
                (playSources.getOrNull(currentIndex) as? PlaySource.Server)?.let { server?.hub?.filmComesIn(it.via) }
            }
            loadedTo = loaded
            // The seek bar is refreshed twice a second; the resume position is saved every 5 seconds.
            if (++saves >= 10) {
                saves = 0
                reports.whilePlaying(position, duration)
            }
            // Last: it may start the next film, and the place above is this one's.
            filmEnd.look()
            delay(500)
        }
    }
    // Quality (D-151): shown while the film on screen plays from the server.
    val viaOnScreen = (playSources.getOrNull(currentIndex) as? PlaySource.Server)?.via
    SideEffect { reserve[0]?.away = viaOnScreen == Address.OUTSIDE }
    // At home nothing is asked before a play, so the sizes are asked for when the list is first opened.
    val askedSizes = remember { mutableStateMapOf<String, PlaybackOptions>() }
    val sizesOnScreen = planned[playingPath]?.options ?: askedSizes[playingPath]
    val chips = qualityChips(
        sizesOnScreen.takeIf { deviceVideo != null }, vm.qualityPick,
        deviceVideo ?: DeviceVideo(hevcMain10 = false, hdr10 = false, hlg = false), viaOnScreen ?: Address.HOME, planned[playingPath],
        playingPath in fellBack, noPicture.originalShows(playingPath),
    )
    LaunchedEffect(showQuality, playingPath, viaOnScreen) {
        val via = viaOnScreen ?: return@LaunchedEffect
        val id = queue.firstOrNull { it.relativePath == playingPath }?.serverId ?: return@LaunchedEffect
        if (!showQuality || server == null) return@LaunchedEffect
        try {
            if (deviceVideo == null) deviceVideo = withContext(Dispatchers.IO) { readDeviceVideo(context) }
            if (sizesOnScreen == null) (server.playback.choices(id, via) as? ApiResult.Ok)?.let { askedSizes[playingPath] = it.value }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnostics.record(context, "quality", "sizes ${e.javaClass.simpleName}")
        }
    }

    /** A pick changes the film on screen at its own moment and holds for the ones after it. A pause is kept. */
    fun pickQuality(pick: QualityPick) {
        showQuality = false
        revealControls()
        val via = viaOnScreen ?: return
        val before = vm.qualityPick
        val hadFallenBack = fellBack.remove(playingPath) != null
        if (pick == before && !hadFallenBack) return
        vm.qualityPick = pick
        // At home Auto and Original are the same stream, for every film of the list: nothing to start again. Unless this film
        // shows no picture: then Auto looks for a copy.
        val shows = noPicture.originalShows(playingPath)
        if (playsOriginalAtOnce(via, before, fellBack = false, shows) && playsOriginalAtOnce(via, pick, fellBack = false, shows)) return
        retry = 0
        message = null
        rebuildPlayer()
    }
    /** Another sound of the smaller copy on screen: the copy starts again with it, at the same moment. A pause is kept. */
    fun pickSound(index: Int) {
        showTracks = false
        revealControls()
        if (index == (planned[playingPath]?.plan as? StreamPlan.Converted)?.sound) return
        soundPicks[playingPath] = sizesOnScreen?.sounds?.placeOf(index) ?: return
        retry = 0
        message = null
        rebuildPlayer()
    }
    /** What Retry does: on the screen, and "play" on a headset after an error. */
    fun retryNow() {
        if (checksFirst) return
        retry = 0
        val index = player.currentMediaItemIndex
        val serverWasAway = server != null && retryAsksTheServer(playSources.getOrNull(index), queue.getOrNull(index)?.serverId, serverOff)
        if (rebuildOnRetry || serverWasAway) {
            // Its smaller copy may work again too: chosen anew, not at full size for good.
            fellBack.remove(playingPath)
            // Server-only (D-132), or the server was away (D-173): a new player asks it again, from the same film and moment.
            rebuildOnRetry = false
            checksFirst = true
            message = "Reconnecting…"
            rebuildPlayer(keepPause = false)
        } else {
            retryPending = true
        }
    }
    // The away note (D-084): once per video, when it streams through the outside address at a high average bit rate.
    // A film that is chosen when it opens waits for that; a smaller copy needs no note.
    val planOnScreen = queue.getOrNull(currentIndex)?.let { planned[it.relativePath] }
    LaunchedEffect(currentIndex, playSources, planOnScreen) {
        val via = (playSources.getOrNull(currentIndex) as? PlaySource.Server)?.via ?: return@LaunchedEffect
        val item = queue.getOrNull(currentIndex) ?: return@LaunchedEffect
        val id = item.serverId ?: return@LaunchedEffect
        val chosenLater = !playsOriginalAtOnce(via, vm.qualityPick, item.relativePath in fellBack)
        if (planOnScreen?.plan is StreamPlan.Converted || (chosenLater && planOnScreen == null)) return@LaunchedEffect
        if (server != null && mayPauseAway(item.size, item.serverDurationMs, via, planOnScreen?.reason) &&
            withContext(Dispatchers.IO) { server.awayNotes.shouldShow(id) }
        ) {
            android.widget.Toast.makeText(context, AWAY_NOTE_TEXT, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    LaunchedEffect(transitionSerial) {
        if (transitionSerial > 0) {
            val index = player.currentMediaItemIndex
            val item = queue.getOrNull(index)
            if (item != null) {
                // No look at the server here: it would show the film's beginning first and then jump (D-128).
                val saved = vm.resumeFor(item.relativePath)
                if (index == player.currentMediaItemIndex) {
                    val resume = if (saved == null || player.playbackState == Player.STATE_ENDED) 0L else com.deepak.videolibrary.player.PlaybackPolicy
                        .resumePosition(saved.positionMs, saved.durationMs)
                    keeper.open(item.relativePath, resume)
                    if (resume > 0) player.seekTo(index, resume)
                }
            }
            handover.placeRead()
        }
    }
    LaunchedEffect(retryPending) {
        if (retryPending) {
            if (retry < 4) {
                retry++
                val fromServer = playSources.getOrNull(player.currentMediaItemIndex) is PlaySource.Server
                message = if (fromServer) "Reconnecting… attempt $retry of 4" else "Reconnecting to SMB… attempt $retry of 4"
                delay(1_000L * retry)
                if (!player.openAgain()) rebuildPlayer()
                retryPending = false
            } else {
                message = if (serverOnly) {
                    com.deepak.videolibrary.server.SERVER_UNREACHABLE
                } else {
                    "Connection unavailable. Check Wi-Fi or SMB server, then tap Retry."
                }
                retryPending = false
            }
        }
    }
    DisposableEffect(player) {
        fun updateKeepAwake() {
            val active =
                player.playWhenReady &&
                    player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                    (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
            if (active) {
                activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        var bufferingSince = 0L
        val analytics = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                AppDiagnostics.record(context, "decoder", "name=$decoderName initMs=$initializationDurationMs")
                NativeSvpTuning.lastVideoInfo += " | decoder=$decoderName"
            }
            override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                AppDiagnostics.record(
                    context,
                    "frames",
                    "dropped=$droppedFrames elapsedMs=$elapsedMs bufferedMs=${player.totalBufferedDuration}",
                )
            }
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = player.playWhenReady
                sixty.heat.playing(playing)
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // A headset button must not start the video while the app is in the background (not picture in picture).
                if (playWhenReady && !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                    activity?.isInPictureInPictureMode != true
                ) {
                    player.pause()
                    return
                }
                isPlaying = playWhenReady
                updateKeepAwake()
                if (!playWhenReady) reports.now()
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) { stuckWatch.jumped(SystemClock.elapsedRealtime()); sixty.heat.jumped() }
                reports.jumped(oldPosition, newPosition, duration)
            }
            override fun onPlaybackSuppressionReasonChanged(reason: Int) {
                isPlaying = player.playWhenReady
                updateKeepAwake()
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                AppDiagnostics.record(context, "video", "width=" + videoSize.width + " height=" + videoSize.height)
                // Sideways-stored clips (rotation 90/270) are shown the other way round; anamorphic ones are widened.
                val quarterTurn = videoSize.unappliedRotationDegrees == 90 || videoSize.unappliedRotationDegrees == 270
                val shownWidth = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt()
                if (quarterTurn) orientation.onVideoShape(videoSize.height, shownWidth)
                else orientation.onVideoShape(shownWidth, videoSize.height)
            }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                val path = queue.getOrNull(player.currentMediaItemIndex)?.relativePath ?: playingPath
                val stream = planned[path]
                val mayAsk = playSources.getOrNull(player.currentMediaItemIndex) is PlaySource.Server && vm.qualityPick != QualityPick.Original &&
                    path !in fellBack && stream?.reason != ChoiceReason.ONLY_ORIGINAL
                if (noPicture.heard(path, noPictureText(tracks), copy = stream?.plan is StreamPlan.Converted, mayAsk = mayAsk)) {
                    AppDiagnostics.record(context, "quality", "no picture in the original")
                    // Not while the player is still telling its listeners: this releases it. And not when it has been built again since.
                    val generation = playerGeneration
                    gestureScope.launch { if (generation == playerGeneration) rebuildPlayer() }
                    return
                }
                if (stream?.plan !is StreamPlan.Converted) soundPicks.takeUp(path, player)
                // The track list carries the file's colour info; player.videoFormat is still empty at this point.
                val fromTracks = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
                    .firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
                val format = fromTracks ?: player.videoFormat
                val floating = (activity as? com.deepak.videolibrary.MainActivity)?.playbackInPip == true
                // No picture track of this film yet: nothing is known. A film without any has told its kind too.
                if (fromTracks == null) sixty.tracks(path, null, noPicture = !tracks.isEmpty && tracks.groups.none { it.type == C.TRACK_TYPE_VIDEO }, smoothPref, floating)
                if (format != null) {
                    val transfer = format.colorInfo?.colorTransfer
                    val codecs = format.codecs.orEmpty()
                    val dolby = format.sampleMimeType == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION ||
                        codecs.startsWith("dvh") || codecs.startsWith("dva") || codecs.startsWith("dav1")
                    hdrVideo = dolby || transfer == androidx.media3.common.C.COLOR_TRANSFER_ST2084 ||
                        transfer == androidx.media3.common.C.COLOR_TRANSFER_HLG
                    // Such a film plays in regular mode: said once for each opened film while "60" is on. Only by
                    // what the film's own track list says, never by a format that may be the film before's.
                    if (fromTracks != null) sixty.tracks(path, com.deepak.videolibrary.player.FilmPictures.Track(dolby, hdrVideo), noPicture = false, smoothPref, floating)
                    // What is kept for the film (its rate, its size, its place among the films that step aside) is
                    // taken from its own picture track only: the first report after the player moved on in a list
                    // shows none, and the format the player holds then is still the film before's.
                    if (fromTracks != null) highFpsVideo = format.frameRate > 61f
                    // A film starts under the size that was too much for this device with films of its kind.
                    if (fromTracks != null && format.width > 0 && format.height > 0) {
                        // The size the engine is given: a film with points that aren't square is widened first.
                        val ratio = format.pixelWidthHeightRatio
                        filmSize = when {
                            ratio > 1.001f -> (format.width * ratio).toInt() to format.height
                            ratio > 0f && ratio < 0.999f -> format.width to (format.height / ratio).toInt()
                            else -> format.width to format.height
                        }
                        sixty.heat.film(filmSize.first, filmSize.second)
                        // Once for a film in this size, not at every change of its sound or subtitles.
                        val film = "$path ${filmSize.first}x${filmSize.second} ${if (hdrVideo) "hdr" else "sdr"}"
                        if (film != startCapFor) {
                            startCapFor = film
                            // Another film: its rate is measured anew, and the rate the last film's file named
                            // counts no longer, so that the screen's mode is looked at for this film at once.
                            com.deepak.videolibrary.player.ScreenAsk.newFilm()
                            fileFps = 0f
                            val failed = failedPixels(hdrVideo)
                            val start = com.deepak.videolibrary.player.SmoothingWatch.startLevel(3, filmSize.first, filmSize.second, failed)
                            if (start != startCap) { startCap = start; levelNote.because("failed") }
                            if (start < 3) sayNow(SmoothLog.line("failed", "what" to "start", "hdr" to (if (hdrVideo) 1 else 0), "pixels" to failed, "level" to start))
                        }
                    }
                    // For the log: smoothing is chosen and steps aside for this film (once for each film and reason).
                    // The file names about 60 pictures a second: smoothing steps aside before the film's first picture.
                    val smoothAlready = com.deepak.videolibrary.player.NoSixty.alreadySmooth(fromTracks?.frameRate)
                    if (smoothAlready) {
                        sixty.films.aside(path, "fast")
                        if (path !in smoothAside) smoothAside = smoothAside + (path to "fast")
                    }
                    val aside = if (!smoothPref || !nativeAvailable) null else if (hdrVideo || sixty.films.kind(path) != null) "hdr" else if (highFpsVideo || smoothAlready) "fast" else null
                    if (fromTracks != null && aside != null && asideSaid[0] != path to aside) {
                        asideSaid[0] = path to aside
                        sayNow(SmoothLog.line("off", "why" to aside))
                    }
                    AppDiagnostics.record(context, "hdr", "hdr=$hdrVideo dolbyVision=$dolby transfer=$transfer codecs=$codecs")
                    val ci = format.colorInfo
                    val screen = activity?.window
                    NativeSvpTuning.lastVideoInfo = "hdr=$hdrVideo dolbyVision=$dolby mime=${format.sampleMimeType} codecs=$codecs " +
                        "fps=${format.frameRate} colorSpace=${ci?.colorSpace} range=${ci?.colorRange} transfer=$transfer ${format.width}x${format.height} " +
                        "displayIsHdr=${if (Build.VERSION.SDK_INT >= 26) screen?.decorView?.display?.isHdr else null}"
                    AppDiagnostics.record(
                        context,
                        "codec",
                        "mime=" + format.sampleMimeType + " width=" + format.width + " height=" + format.height + " fps=" + format.frameRate,
                    )
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (error.saysOnlyAtHome()) {
                    AppDiagnostics.record(context, "error", "only on the drive, which isn't in reach")
                    message = PLAYS_ONLY_AT_HOME
                    rebuildOnRetry = true
                    return
                }
                val via = (playSources.getOrNull(player.currentMediaItemIndex) as? PlaySource.Server)?.via
                val fromServer = via != null
                val path = queue.getOrNull(player.currentMediaItemIndex)?.relativePath ?: playingPath
                val converted = planned[path]?.plan is StreamPlan.Converted
                val route = errorRoute(error.errorCode, smoothing = nativeInUse, fromServer = fromServer && server != null, converted = converted)
                /** This film's smaller copy is no good now: on at full size, from the same moment, until another size is picked. */
                fun backToOriginal() {
                    fellBack[path] = true
                    retry = 0
                    AppDiagnostics.record(context, "quality", "back to the original ${error.errorCodeName}")
                    // Sound that outlasts the picture can leave a copy without its very last piece: nothing to say then.
                    if (!atItsEnd(player.currentPosition, player.duration)) sayFullSize()
                    rebuildPlayer()
                }
                // A server error's message can name the outside address, and GpuLab saves this text into a report
                // the owner may share: for a server item only the error's class is kept (D-083).
                val errorText = safeErrorText(error.errorCodeName, error, fromServer)
                AppDiagnostics.record(context, "error", error.errorCodeName)
                NativeSvpTuning.lastVideoInfo = "PLAYBACK ERROR $errorText | was: ${NativeSvpTuning.lastVideoInfo}"
                NativeSvpTuning.logNormal("ERROR $errorText")
                // Both effect-pipeline failure kinds: set-up and while running.
                if (route == ErrorRoute.SMOOTHING) {
                    // Most engine errors are passing: fast scrubbing tripping Media3's frame hand-over ("Textures are all
                    // in use"), a mid-video size change, a timeline jump. Restart the player at the same spot with
                    // smoothing still on, up to three times per video, before giving up on smoothing for that video.
                    val detail = generateSequence(error as Throwable?) { it.cause }.mapNotNull { it.message }.joinToString(" | ")
                    // Errors that will happen again whatever we do: no retry.
                    val permanent = listOf("SDR only", "libraries are unavailable", "Unsupported source frame rate", "requires two decoded frames", com.deepak.videolibrary.player.STUCK_MESSAGE)
                        .any { detail.contains(it) }
                    val tries = if (smoothRetry.first == playingPath) smoothRetry.second else 0
                    val kind = SmoothLog.failureKind(detail)
                    if (!permanent && tries < 3) {
                        sayNow(SmoothLog.line("retry", "n" to tries + 1, "why" to kind))
                        smoothRetry = playingPath to tries + 1
                        rebuildPlayer()
                        return
                    }
                    smoothFailedPath = playingPath
                    sayNow(SmoothLog.line("off", "why" to kind, "tries" to tries))
                    rebuildPlayer()
                    // An HDR or Dolby Vision film has its own note, and needs no second one.
                    if (sixty.films.kind(playingPath) == null) {
                        sixty.note.show("Smoothing unavailable for this video; using normal playback")
                    }
                    return
                }
                // A server stream that fails to load (IO errors, 2000-2999, or a timeout). An HTTP reply is an answer:
                // the film goes on over SMB, which plays it or says why as today (a 401 or 403 may mean this device
                // was removed: the sync job finds out). No reply: the watch is told and checks at once, and then the
                // film either carries on over SMB from the same moment with no message (the server has gone, D-083)
                // or the server is retried as SMB is today. A smaller copy that is refused goes on at full size, and a
                // server that has moved to its other address is followed there (D-153). The front door without the server behind
                // it is no reply (D-173).
                if (route == ErrorRoute.SERVER && server != null) {
                    val reply = error.serverReply()?.takeUnless { it.isFrontDoorOnly }
                    val httpStatus = reply?.status
                    if (httpStatus == 401 || httpStatus == 403) {
                        com.deepak.videolibrary.server.ServerSyncWorker.enqueue(context, server.libraryId)
                    }
                    gestureScope.launch {
                        val state = if (httpStatus != null) null else try {
                            withContext(Dispatchers.IO) {
                                server.hub.reportUnreachable()
                                server.hub.checkedNow()
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                        // Another film was picked meanwhile and is being opened: it tells about itself.
                        if (player.playerError == null) return@launch
                        when (afterServerError(state, server.status.value.removed, httpStatus, serverOnly, via, converted, retry, moves, reply?.isForNow == true)) {
                            AfterServerError.SwitchToSmb -> {
                                serverOff = true
                                rebuildPlayer(keepPause = false)
                            }
                            AfterServerError.TryTheDrive -> rebuildPlayer(keepPause = false)
                            AfterServerError.RetryServer -> retryPending = true
                            AfterServerError.Stop -> {
                                message = if (httpStatus != null) {
                                    com.deepak.videolibrary.server.SERVER_COULD_NOT_PLAY
                                } else {
                                    com.deepak.videolibrary.server.SERVER_UNREACHABLE
                                }
                                rebuildOnRetry = true
                            }
                            AfterServerError.AskAgain -> {
                                moves++
                                retry = 0
                                // The choice is made anew there, a copy that failed at the old address included.
                                fellBack.remove(path)
                                rebuildPlayer()
                            }
                            AfterServerError.BackToOriginal -> backToOriginal()
                        }
                    }
                    return
                }
                if (route == ErrorRoute.BACK_TO_ORIGINAL) {
                    backToOriginal()
                    return
                }
                // Say what went wrong in plain words; the technical name stays at the end for reports.
                val reason = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> GONE_FROM_THE_DRIVE
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    -> "This device could not play this video's format."
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                    -> "This file is damaged or in a format the player cannot open."
                    else -> "Playback stopped."
                }
                message = "$reason (${error.errorCodeName})"
                retryPending =
                    error.errorCode in
                    setOf(
                        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                        PlaybackException.ERROR_CODE_TIMEOUT,
                    )
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                updateKeepAwake()
                if (playbackState == Player.STATE_BUFFERING) bufferingSince = SystemClock.elapsedRealtime()
                if (playbackState == Player.STATE_READY && bufferingSince > 0L) {
                    AppDiagnostics.record(
                        context,
                        "buffer",
                        "waitMs=${SystemClock.elapsedRealtime() - bufferingSince} bufferedMs=${player.totalBufferedDuration}",
                    )
                    bufferingSince = 0L
                }
                if (playbackState == Player.STATE_READY) {
                    retry = 0
                    moves = 0
                    message = null
                    AppDiagnostics.record(context, "player", "ready")
                }
                if (playbackState == Player.STATE_BUFFERING) AppDiagnostics.record(context, "player", "buffering")
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                orientation.newVideo()
                sixty.heat.newFilm()
                currentIndex = player.currentMediaItemIndex.coerceAtLeast(0)
                playingPath = queue.getOrNull(currentIndex)?.relativePath ?: playingPath
                // The next film starts at 0 and jumps to its place once that has been read.
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) keeper.forget(playingPath)
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .clearOverrides()
                    .build()
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    handover.filmChanged()
                    transitionSerial++
                }
                if (player.pickedAfterAnError(reason)) {
                    message = null
                    retry = 0
                    retryPending = false
                    if (!player.openAgain()) rebuildPlayer()
                }
                zoom = 1f
                revealControls()
            }
        }
        player.addListener(listener)
        player.addListener(filmEnd)
        player.addAnalyticsListener(analytics)
        updateKeepAwake()
        onDispose {
            reports.now()
            vm.leftPlayer()
            player.removeListener(listener)
            player.removeListener(filmEnd)
            player.removeAnalyticsListener(analytics)
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            AppDiagnostics.record(context, "player", "closed")
            singleTap?.cancel()
            player.release()
        }
    }
    DisposableEffect(player) {
        val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        // Asked for here, not by Media3, which refuses to play during a call and starts by itself after it (pausesFor).
        player.setAudioAttributes(attributes, false)
        val request = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change -> if (pausesFor(change)) player.pause() }
            .build()
        val focusListener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // The answer is not checked: during a call the request is refused, and the video plays anyway.
                if (playWhenReady) runCatching { audio.requestAudioFocus(request) }
            }
        }
        player.addListener(focusListener)
        if (player.playWhenReady) runCatching { audio.requestAudioFocus(request) }
        onDispose {
            player.removeListener(focusListener)
            runCatching { audio.abandonAudioFocusRequest(request) }
        }
    }
    // Bluetooth and wired headset buttons (play, pause, next, previous) control this player while it is open.
    // Declared after the effect that releases the player, so the session is let go first.
    val sessionRetry by rememberUpdatedState { retryNow() }
    DisposableEffect(player) {
        val session = runCatching { androidx.media3.session.MediaSession.Builder(context, player.forSession { sessionRetry() }).build() }.getOrNull()
        onDispose { runCatching { session?.release() } }
    }
    DisposableEffect(lifecycleOwner, activity, pipEnabled, player) {
        val main = activity as? com.deepak.videolibrary.MainActivity
        val previous = main?.onLeavePlayback
        if (main != null) {
            main.onLeavePlayback = {
                if (pipEnabled &&
                    Build.VERSION.SDK_INT >= 26 &&
                    main.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
                    player.isPlaying
                ) {
                    val size = player.videoSize
                    val ratio = if (size.height > 0)size.width.toFloat() * size.pixelWidthHeightRatio / size.height else 16f / 9f
                    runCatching {
                        main.enterPictureInPictureMode(
                            PictureInPictureParams
                                .Builder()
                                .setAspectRatio(
                                    Rational(
                                        (
                                            ratio.coerceIn(0.42f, 2.39f) *
                                                1000
                                        ).roundToInt(),
                                        1000,
                                    ),
                                ).build(),
                        )
                    }
                }
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && activity?.isInPictureInPictureMode != true) player.pause()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            main?.onLeavePlayback = previous
        }
    }
    BackHandler {
        if (locked) {
            locked = false
        } else if (showTracks) {
            showTracks = false
        } else if (showSettings) {
            showSettings = false
        } else if (showQuality) {
            showQuality = false
        } else {
            onClose()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (smooth60 && !nativeAvailable) {
            AndroidView(
                onReset = null,
                onRelease = { it.release() },
                factory = { SmoothVideoView(it).apply { onFailure = { smoothPref = false }; onStats = { stats -> smoothStats = stats }; smoothViewRef = this } },
                update = { view ->
                    view.attach(player)
                    view.strength = smoothStrength
                    view.debug = smoothDebug
                    view.resizeMode = aspect
                },
                modifier = Modifier.fillMaxSize().clipToBounds().graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                },
            )
        } else {
            // Every video now uses the direct (SurfaceView) output that HDR and high-frame-rate videos already used
            // (14 Nov 2026): Android can hand the picture straight to the screen, which costs less battery and drops
            // fewer frames at 4K than the earlier TextureView. To go back for normal videos, inflate playback_view
            // for them again and key this view on (hdrVideo || highFpsVideo).
            androidx.compose.runtime.key(true) { AndroidView(
                onReset = null,
                onRelease = {
                    it.player = null
                },
                factory = { playbackView(it) },
                update = { view ->
                    view.player = player
                    view.useController = false
                    view.resizeMode = aspect
                },
                modifier = Modifier.fillMaxSize().clipToBounds().graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                },
            ) }
        }
        // One full-width handler keeps both pinch pointers in the same coordinate space.
        // Separate stacked detectors previously competed and swallowed gestures.
        Box(
            Modifier.fillMaxSize().pointerInput(player, holdSpeed, activity, volumeGestureEnabled, brightnessGestureEnabled) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = down.position
                    val side = if (start.x < size.width / 2f) 0 else 1
                    var pinching = false
                    var moved = false
                    var mode = 0 // 0=tap/hold, 1=seek, 2=volume/brightness
                    var startPosition = player.currentPosition.coerceAtLeast(0L)
                    var appliedVolume = -1
                    var appliedBrightness = -1
                    val startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val startBrightness = activity
                        ?.window
                        ?.attributes
                        ?.screenBrightness
                        ?.takeIf { it >= 0f } ?: 0.5f
                    val startTime = System.currentTimeMillis()
                    var previousSpeed = player.playbackParameters.speed
                    var holding = false
                    var released = false
                    try {
                        while (!released) {
                            val remainingHold = if (!moved &&
                                !holding
                            ) {
                                (450L - (System.currentTimeMillis() - startTime)).coerceAtLeast(1L)
                            } else {
                                10_000L
                            }
                            val event = withTimeoutOrNull(remainingHold) { awaitPointerEvent() }
                            if (event == null) {
                                if (!moved && !holding) {
                                    previousSpeed = player.playbackParameters.speed
                                    player.setPlaybackSpeed(holdSpeed)
                                    holding = true
                                    boost = true
                                }
                                continue
                            }
                            if (event.changes.count { it.pressed } >= 2) {
                                pinching = true
                                moved = true
                                mode = 3
                                seekingGesture = false
                                if (holding) {
                                    player.setPlaybackSpeed(previousSpeed)
                                    holding = false
                                    boost = false
                                }
                                zoom = (zoom * event.calculateZoom()).coerceIn(1f, 4f)
                                gestureMessage = "Zoom ${(zoom * 100).roundToInt()}%"
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            if (pinching) {
                                event.changes.forEach { it.consume() }
                                if (event.changes.none { it.pressed }) break
                                continue
                            }
                            val pointer = event.changes.firstOrNull { it.id == down.id }
                            if (pointer == null || !pointer.pressed) {
                                released = true
                                break
                            }
                            val current = pointer.position
                            val dx = current.x - start.x
                            val dy = current.y - start.y
                            if (!moved && (abs(dx) > 18f || abs(dy) > 18f)) {
                                moved = true
                                mode = if (abs(dx) > abs(dy) * 1.2f) 1 else 2
                                if (holding) {
                                    player.setPlaybackSpeed(previousSpeed)
                                    holding = false
                                    boost = false
                                }
                            }
                            if (!moved && !holding && System.currentTimeMillis() - startTime >= 450L) {
                                previousSpeed = player.playbackParameters.speed
                                player.setPlaybackSpeed(holdSpeed)
                                holding = true
                                boost = true
                            }
                            if (moved) {
                                pointer.consume()
                                if (mode == 1) {
                                    val total = player.duration.takeIf { it > 0L } ?: duration
                                    seekingTarget = (startPosition + (dx / size.width.coerceAtLeast(1) * 90_000f).toLong())
                                        .coerceIn(0L, total.takeIf { it > 0L } ?: Long.MAX_VALUE)
                                    seekingGesture = true
                                    gestureMessage = "Seek ${formatPlaybackTime(seekingTarget)}"
                                } else {
                                    val fraction = -dy / size.height.coerceAtLeast(1).toFloat()
                                    if (side == 1 && volumeGestureEnabled) {
                                        val target = (startVolume + fraction * maxVolume).roundToInt().coerceIn(0, maxVolume)
                                        if (target !=
                                            appliedVolume
                                        ) {
                                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                                            appliedVolume =
                                                target
                                        }
                                        gestureMessage = "Volume ${(100f * target / maxVolume).roundToInt()}%"
                                    } else if (side == 0 && brightnessGestureEnabled) {
                                        activity?.window?.let { window ->
                                            val attrs = window.attributes
                                            val percent = ((startBrightness + fraction).coerceIn(0.02f, 1f) * 100).roundToInt()
                                            attrs.screenBrightness = percent / 100f
                                            if (percent != appliedBrightness) {
                                                window.attributes = attrs
                                                appliedBrightness = percent
                                            }
                                            gestureMessage = "Brightness ${(attrs.screenBrightness * 100).roundToInt()}%"
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        if (holding) player.setPlaybackSpeed(previousSpeed)
                        boost = false
                    }
                    if (mode == 1 && seekingGesture) seekPlayer(seekingTarget)
                    seekingGesture = false
                    if (!moved && !holding && (showSettings || showTracks || showQuality)) {
                        // A tap on the video only closes an open menu.
                        showSettings = false
                        showTracks = false
                        showQuality = false
                    } else if (!moved && !holding) {
                        val now = System.currentTimeMillis()
                        val chaining = tapJumpTarget != null && now - lastTapTime < 600L && lastTapSide == side
                        if (chaining || (now - lastTapTime < 350L && lastTapSide == side)) {
                            singleTap?.cancel()
                            val delta = if (side == 0) -10_000L else 10_000L
                            val target = ((tapJumpTarget ?: player.currentPosition) + delta).coerceIn(
                                0L,
                                player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE,
                            )
                            tapJumpTarget = target
                            val total = (target - player.currentPosition) / 1000
                            gestureMessage = if (total < 0) "−${-total} sec" else "+$total sec"
                            lastTapTime = now
                            tapJumpJob?.cancel()
                            tapJumpJob = gestureScope.launch {
                                delay(600)
                                tapJumpTarget?.let { seekPlayer(it) }
                                tapJumpTarget = null
                            }
                        } else {
                            lastTapTime = now
                            lastTapSide = side
                            singleTap?.cancel()
                            singleTap = gestureScope.launch {
                                delay(350)
                                if (controlsVisible) controlsVisible = false else revealControls()
                            }
                        }
                    }
                }
            },
        )
        if (seekingGesture) {
            Text(
                "Release to seek: ${formatPlaybackTime(seekingTarget)}",
                color = Color.White,
                modifier = Modifier.align(Alignment.Center).offset(y = (-96).dp).playerReadout(Color(0xCC101010), 12.dp).padding(12.dp),
            )
        }
        val waiting = if (locked || message != null || seekingGesture || gestureMessage.isNotBlank()) null
            else waitingLine(playingPath in opening, planned[playingPath], waitedMs)
        if (waiting != null) {
            Text(
                waiting, color = Color.White,
                modifier = Modifier.align(Alignment.Center).offset(y = (-96).dp).playerReadout(Color(0xCC101010), 12.dp).padding(12.dp),
            )
        }
        if (boost) {
            val label = Modifier.align(Alignment.TopCenter).padding(16.dp)
            Text("$holdSpeed×", color = Color.White, modifier = if (LocalLibraryTheme.current.studio == null) label
                else label.studioEnter(Unit).playerReadout(Color.Transparent, 16.dp).padding(horizontal = 14.dp, vertical = 6.dp))
        }
        LaunchedEffect(gestureMessage) {
            if (gestureMessage.isNotEmpty()) {
                delay(1_100)
                gestureMessage = ""
            }
        }
        if (gestureMessage.isNotBlank()) {
            Text(
                gestureMessage,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center).offset(y = (-96).dp).playerReadout(Color(0xA6000000), 14.dp).padding(12.dp),
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = controlsVisible && !locked && (activity as? com.deepak.videolibrary.MainActivity)?.playbackInPip != true,
            modifier = Modifier.fillMaxSize(),
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)),
        ) {
            LibraryPlayerControls(
                // While attached, the server's stills above the seek bar (Phase 3B, D-108).
                stillAt = remember(activeVideo.id) { vm.stillsFor(activeVideo) },
                title = activeVideo.name,
                position = position,
                duration = duration,
                isPlaying = isPlaying,
                canPrevious = player.hasPreviousMediaItem(),
                canNext = player.hasNextMediaItem() || vm.playbackHasMore,
                queueLabel = "${currentIndex + 1} / ${queue.size}",
                aspectLabel = aspectLabels[aspectIndex],
                onRotate = { orientation.rotate() },
                onBack = onClose,
                onTogglePlayback = { if (player.playWhenReady) player.pause() else player.play() },
                onSeek = { seekPlayer(it); revealControls() },
                onPrevious = { player.seekToPreviousMediaItem(); revealControls() },
                onNext = {
                    if (player.hasNextMediaItem()) player.seekToNextMediaItem() else onNextBatch()
                    revealControls()
                },
                onOptions = { showSettings = !showSettings; showTracks = false; showQuality = false; revealControls() },
                quality = if (viaOnScreen == null) null else { wide ->
                    QualityButton(qualityLabel(chips), arrow = wide) { showQuality = !showQuality; showSettings = false; showTracks = false; revealControls() }
                },
                smoothOn = smooth60,
                onSmooth = {
                    // In an HDR or Dolby Vision film, and in one that smoothing stepped aside for, the button only says
                    // why it is off; the choice for other films stays.
                    when (val tap = sixty.films.tap(playingPath)) {
                        is com.deepak.videolibrary.player.NoSixtyNote.Tap.Say -> sixty.note.show(tap.text)
                        com.deepak.videolibrary.player.NoSixtyNote.Tap.Toggle -> {
                            smoothPref = !smoothPref
                            prefs.edit().putBoolean("experimental_smooth_60fps", smoothPref).apply()
                        }
                        com.deepak.videolibrary.player.NoSixtyNote.Tap.Wait -> Unit
                    }
                    revealControls()
                },
                onAspect = {
                    aspectIndex = (aspectIndex + 1) % aspectModes.size
                    zoom = 1f
                    // The button is a crop sign, so the picture says which mode it is.
                    gestureMessage = aspectLabels[aspectIndex]
                    revealControls()
                },
                onQueue = { showQueue = true; revealControls() },
                speedLabel = speedText(speed),
                onSpeed = {
                    speed = SPEED_STEPS[(SPEED_STEPS.indexOfFirst { it == speed } + 1) % SPEED_STEPS.size]
                    gestureMessage = "Speed ${speedText(speed)}"
                    revealControls()
                },
                onLock = {
                    locked = true
                    showSettings = false
                    showTracks = false
                    showQuality = false
                    unlockHint++
                },
                onInteraction = ::revealControls,
            )
        }
        NoPictureNote(noPicture.text.takeIf { !seekingGesture && gestureMessage.isBlank() }, Modifier.align(Alignment.Center))
        if (locked) {
            PlayerLockOverlay(hint = unlockHint, onTap = { unlockHint++ }, onUnlock = { locked = false; revealControls() })
        }
        val fpsLine = when {
            !showFps || locked -> null
            nativeInUse -> frameRateLine(true, fileFps, nativeShownFps)
            smooth60 -> smoothStats?.let { frameRateLine(true, it.sourceFps, it.outputFps) }
            else -> frameRateLine(false, fileFps, decodedFps)
        }
        if (fpsLine != null) BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            // Under the top buttons; on a narrow screen under the title's own line too, while they show.
            val top = if (maxWidth < 560.dp && controlsVisible) 100.dp else 56.dp
            Text(
                fpsLine, color = Color.White, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = top, start = 12.dp).playerReadout(Color(0x99000000), 8.dp).padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        if (showQueue) {
            SkyWingQueueDialog(queue.map { it.name }, currentIndex, vm.playbackHasMore,
                onDismiss = { showQueue = false; revealControls() },
                onSelect = { player.seekTo(it, 0L); showQueue = false; revealControls() })
        }
        if (showQuality && controlsVisible && viaOnScreen != null) {
            QualityList(chips, deviceVideo?.let { qualityNote(sizesOnScreen, it) }) { pickQuality(it) }
        }
        if (showTracks && controlsVisible) {
            val copy = planned[playingPath]?.plan as? StreamPlan.Converted
            PlayerTracks(
                player, smallerCopy = copy != null, sounds = soundRows(sizesOnScreen?.sounds.orEmpty(), copy?.sound), onSound = ::pickSound,
                onPlace = { soundPicks[playingPath] = it },
                onPicked = { revealControls() }, onClose = { showTracks = false },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 56.dp, end = 12.dp),
            )
        }
        if (showSettings && controlsVisible) {
            // Opens just under the top-right three-dot button.
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                PlayerMenu(
                    onTracks = { showSettings = false; showTracks = true; revealControls() },
                    onPip = enterPip?.let { start -> { showSettings = false; start() } },
                    onResetZoom = { showSettings = false; zoom = 1f; aspectIndex = 0; revealControls() },
                    // Cinema Glass: a dark glass panel; every other theme keeps this solid colour.
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp, top = 56.dp)
                        .playerGlassPanel(RoundedCornerShape(12.dp), solid = Color(0xEE202020)).padding(6.dp),
                )
            }
        }
        message?.let { warning ->
            PlayerWarning(warning, Modifier.align(Alignment.BottomCenter)) { retryNow() }
        }
        SixtyHost(sixty, playingPath)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private fun smbSourceFactory(context: Context, profile: SmbProfile) = driveSourceFactory(
    SmbPlaybackDataSource.Factory(profile) { detail -> AppDiagnostics.record(context, "smb_read", detail) },
)

@androidx.annotation.OptIn(UnstableApi::class)
private fun phoneSourceFactory(context: Context) =
    filmFileFactory(androidx.media3.datasource.DefaultDataSource.Factory(context))

/** Today's source for a queue item: a video stored on this phone plays from the phone, everything else over SMB. */
@androidx.annotation.OptIn(UnstableApi::class)
private fun localMediaSource(
    item: VideoEntity,
    smb: ProgressiveMediaSource.Factory,
    phone: ProgressiveMediaSource.Factory,
): MediaSource {
    if (item.relativePath.startsWith(PHONE_URI_PREFIX)) {
        // A video stored on this phone: plain content:// playback, no SMB involved.
        return phone.createMediaSource(MediaItem.fromUri(Uri.parse(item.relativePath)))
    }
    val uri = Uri
        .Builder()
        .scheme("smbvideo")
        .authority("library")
        .appendPath(item.name)
        .appendQueryParameter("path", item.relativePath)
        .appendQueryParameter("size", item.size.toString())
        .build()
    return SubtitlesStopNothing(smb.createMediaSource(MediaItem.fromUri(uri)))
}

/** The speeds the speed button steps through, starting from normal. */
private val SPEED_STEPS = listOf(1f, 1.25f, 1.5f, 2f, 0.5f, 0.75f)

private fun speedText(speed: Float): String =
    (if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()) + "×"

private fun formatPlaybackTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1_000
    val minutes = seconds / 60
    val hours = minutes / 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes % 60, seconds % 60)
    } else {
        "%d:%02d".format(minutes, seconds % 60)
    }
}
