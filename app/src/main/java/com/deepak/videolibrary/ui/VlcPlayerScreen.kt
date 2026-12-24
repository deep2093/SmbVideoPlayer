package com.deepak.videolibrary.ui

import androidx.compose.ui.res.stringResource
import com.deepak.videolibrary.R

import android.app.PictureInPictureParams
import android.content.*
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.util.Rational
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.deepak.videolibrary.MainActivity
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.player.OnlyAtHome
import com.deepak.videolibrary.player.PlayedFile
import com.deepak.videolibrary.player.SmbProxyFile
import com.deepak.videolibrary.player.driveErrorText
import com.deepak.videolibrary.server.PLAYS_ONLY_AT_HOME
import com.deepak.videolibrary.server.PlaySource
import com.deepak.videolibrary.server.ServerProxyFile
import com.deepak.videolibrary.server.NotFromServer
import com.deepak.videolibrary.server.asksTheDriveFirst
import com.deepak.videolibrary.server.choosePlaySource
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.smb.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/** WMV/ASF compatibility path; ordinary Media3-only queues keep the existing 4K player. */
@Composable
internal fun VlcPlayerScreen(
    video: VideoEntity,
    settings: SmbSettings,
    vm: LibraryViewModel,
    playlist: List<VideoEntity>,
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
    val activity = context.findActivity()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val queue = remember(playlist, video.relativePath) { playlist.ifEmpty { listOf(video) }.distinctBy { it.relativePath } }
    var index by remember { mutableIntStateOf(queue.indexOfFirst { it.relativePath == video.relativePath }.coerceAtLeast(0)) }
    val current = queue[index]
    val native = remember { LibVLC(context, ArrayList(VLC_OPTIONS)) }
    val player = remember { MediaPlayer(native) }
    // SkyWing Server (D-083): null when this library is not attached, and then everything plays as before.
    val server = remember { com.deepak.videolibrary.ServiceLocator.get(context).server }
    // The open SmbProxyFile or ServerProxyFile.
    val source = remember { arrayOfNulls<PlayedFile>(1) }
    val gate = remember { Mutex() }
    var ready by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var wantsPlay by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0) }
    var duration by remember { mutableLongStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var controls by remember { mutableStateOf(true) }
    var controlsInteraction by remember { mutableIntStateOf(0) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var tracks by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var videoOutput by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences("player_prefs", Context.MODE_PRIVATE) }
    val pip = remember { prefs.getBoolean("pip_enabled", false) }
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    var locked by remember { mutableStateOf(false) }
    var unlockHint by remember { mutableIntStateOf(0) }
    fun debugStatus(message: String) {
        if ((context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) !=
            0
        ) {
            android.util.Log.i("SmbWmv", message)
        }
    }
    // Which of the player's reports is a new place of a film (Phase 4B).
    val keeper = remember { vm.newPlaceKeeper() }
    fun keepPlace(atOnce: Boolean) {
        if (ready) vm.keepPlace(keeper, current.relativePath, player.time.coerceAtLeast(0), player.length.coerceAtLeast(0), atOnce)
    }
    fun save() = keepPlace(atOnce = true)
    val latestSave by rememberUpdatedState(::save)
    val latestTick by rememberUpdatedState<() -> Unit> { keepPlace(atOnce = false) }
    val latestIndex by rememberUpdatedState(index)
    // Until the next film has been opened the player still says where the last one was.
    DisposableEffect(index) {
        keeper.forget(current.relativePath)
        onDispose { }
    }
    val focus = remember {
        AudioFocusRequest
            .Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes
                    .Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            ).setOnAudioFocusChangeListener { change ->
                // The same rule as in the main player.
                if (com.deepak.videolibrary.player.pausesFor(change)) {
                    player.pause()
                    wantsPlay = false
                    latestSave()
                }
            }.build()
    }
    fun play() {
        // The answer is not checked: during a call the request is refused, and the video plays anyway.
        audio.requestAudioFocus(focus)
        wantsPlay = true
        player.play()
    }
    fun pause() {
        wantsPlay = false
        player.pause()
        save()
    }
    // Bluetooth and wired headset buttons (play, pause, next, previous), as in the main player.
    val onHeadsetPlay by rememberUpdatedState<() -> Unit> { play() }
    val onHeadsetPause by rememberUpdatedState<() -> Unit> { pause() }
    val onHeadsetNext by rememberUpdatedState<() -> Unit> { save(); if (index < queue.lastIndex) index++ else onNextBatch() }
    val onHeadsetPrevious by rememberUpdatedState<() -> Unit> { if (index > 0) { save(); index-- } }
    val mediaSession = remember { android.media.session.MediaSession(context, "SkyWingVlcPlayer") }
    DisposableEffect(mediaSession) {
        mediaSession.setCallback(object : android.media.session.MediaSession.Callback() {
            override fun onPlay() = onHeadsetPlay()
            override fun onPause() = onHeadsetPause()
            override fun onSkipToNext() = onHeadsetNext()
            override fun onSkipToPrevious() = onHeadsetPrevious()
        })
        mediaSession.isActive = true
        onDispose {
            mediaSession.isActive = false
            mediaSession.release()
        }
    }
    LaunchedEffect(mediaSession, playing) {
        mediaSession.setPlaybackState(
            android.media.session.PlaybackState.Builder()
                .setActions(
                    android.media.session.PlaybackState.ACTION_PLAY or android.media.session.PlaybackState.ACTION_PAUSE or
                        android.media.session.PlaybackState.ACTION_PLAY_PAUSE or android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT or
                        android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                ).setState(
                    if (playing) android.media.session.PlaybackState.STATE_PLAYING else android.media.session.PlaybackState.STATE_PAUSED,
                    android.media.session.PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    if (playing) 1f else 0f,
                ).build(),
        )
    }
    LaunchedEffect(index, attempt) {
        ready = false
        error = null
        zoom = 1f
        position = 0
        duration = 0
        videoOutput = false
        gate.withLock {
            withContext(Dispatchers.IO) {
                // A read that waits for the line would hold this up.
                source[0]?.giveUp()
                player.stop()
                source[0]?.close()
                source[0] = null
            }
            var opened: PlayedFile? = null
            var fromServer = false
            try {
                val saved = vm.placeBeforePlay(current)
                val resume = if (saved != null && (saved.durationMs <= 0 || saved.positionMs < saved.durationMs - 10000)) saved.positionMs else 0L
                // On every attempt: after an error the player says 0 again until it has jumped.
                keeper.open(current.relativePath, resume)
                val descriptor = withContext(Dispatchers.IO) {
                    // A linked video plays from the server when it is there (1 MiB range reads); else over SMB as today.
                    val id = current.serverId
                    val streamUrl = server?.let { attached ->
                        val state = if (attached.serverOnly) attached.hub.beforeServerOnlyPlay() else attached.hub.beforePlay()
                        val choice = choosePlaySource(current.relativePath, id, state, attached.status.value.removed, attached.serverOnly)
                        if (asksTheDriveFirst(choice, id, state) && attached.playsOnlyAtHome()) throw OnlyAtHome()
                        if (choice is PlaySource.Server && id != null) attached.streams.url(id, choice.via) else null
                    }
                    if (server != null && streamUrl != null) {
                        fromServer = true
                        return@withContext ServerProxyFile.open(context, server.streams.client, streamUrl, current.size)
                            .also { opened = it }.descriptor
                    }
                    // Phase 4C (D-132): a server-only library has no drive to fall back on.
                    if (server?.serverOnly == true) throw IllegalStateException("No server to play from")
                    SmbProxyFile
                        .open(
                            context,
                            SmbDrive(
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
                                ),
                            ),
                            current.relativePath,
                            current.size,
                        ).also { opened = it }
                        .descriptor
                }
                currentCoroutineContext().ensureActive()
                source[0] = opened
                Media(native, descriptor.fileDescriptor).apply {
                    setHWDecoderEnabled(true, false)
                    if (resume > 0) addOption(":start-time=${resume / 1000.0}")
                    player.media = this
                    release()
                }
                vm.hideContinue(current.relativePath, false)
                ready = true
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))play()
            } catch (
                e: CancellationException,
            ) {
                opened?.close()
                throw e
            } catch (
                e: Exception,
            ) {
                opened?.close()
                // A server error's message can name the outside address: never shown (D-083).
                error = when {
                    e is OnlyAtHome -> PLAYS_ONLY_AT_HOME
                    fromServer -> "Could not open this video from the server. Try again."
                    server?.serverOnly == true -> com.deepak.videolibrary.server.SERVER_UNREACHABLE
                    else -> driveErrorText(e)
                }
                AppDiagnostics.record(context, "wmv", "open_failed_${e.javaClass.simpleName}")
            }
        }
    }
    LaunchedEffect(player) {
        var tick = 0
        var last = -1L
        while (true) {
            if (ready) {
                position = player.time.coerceAtLeast(0)
                duration =
                    player.length.coerceAtLeast(0)
                playing = player.isPlaying
                if (++tick >=
                    5
                ) {
                    tick = 0
                    debugStatus("position_ms=$position playing=$playing video_output=$videoOutput")
                    if (position !=
                        last
                    ) {
                        latestTick()
                        last = position
                    }
                }
            }
            delay(1000)
        }
    }
    LaunchedEffect(playing, videoOutput, position > 1000) {
        if (playing && videoOutput && position > 1000) {
            AppDiagnostics.record(context, "wmv", "video_output_active")
            debugStatus("video_output_active")
        }
    }
    LaunchedEffect(playing, controls, tracks, options, controlsInteraction) {
        if (playing && controls && !tracks && !options) {
            delay(3000)
            controls = false
        }
    }
    val orientation = remember(activity) { PlayerOrientation(activity) }
    DisposableEffect(orientation) { onDispose { orientation.restore() } }
    LaunchedEffect(index) { orientation.newVideo() }
    DisposableEffect(player) {
        /** The film can't go on: it says why, and Retry opens it again at its place. */
        fun stopped() {
            debugStatus("decoder_error")
            val opened = source[0]
            // No answer (not a reply such as 404): the watch checks at once.
            if (opened is ServerProxyFile && opened.failure != null && opened.failure != NotFromServer::class.java.simpleName) {
                server?.hub?.reportUnreachable()
            }
            error =
                when (opened) {
                    is SmbProxyFile -> opened.failure
                    is ServerProxyFile -> opened.failure?.let { "The server stopped sending this video. Check the connection, then try again." }
                    else -> null
                } ?: "VLC could not decode this file. The file may be damaged or protected."
            playing = false
            wantsPlay = false
            controls = true
        }
        player.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    playing = true
                    debugStatus("playing")
                    AppDiagnostics.record(context, "wmv", "playing")
                }
                MediaPlayer.Event.Paused -> {
                    playing = false
                    latestSave()
                }
                MediaPlayer.Event.Vout -> {
                    videoOutput = event.voutCount > 0
                    if (event.voutCount > 0) {
                        runCatching { player.currentVideoTrack }.getOrNull()?.let { t ->
                            // Orientation codes 5..8 are the transposed (quarter-turn) layouts.
                            if (t.orientation in 5..8) orientation.onVideoShape(t.height, t.width)
                            else orientation.onVideoShape(t.width, t.height)
                        }
                    }
                    debugStatus("vout_count=${event.voutCount}")
                }
                // Not ready: it is about the film before, whose read was given up as another one was opened.
                MediaPlayer.Event.EndReached -> when {
                    !ready -> Unit
                    // Not its end: a read failed.
                    source[0]?.failure != null -> stopped()
                    else -> {
                        latestSave()
                        if (latestIndex <
                            queue.lastIndex
                        ) {
                            index = latestIndex + 1
                        } else {
                            playing = false
                            wantsPlay = false
                            controls = true
                            onQueueEnded()
                        }
                    }
                }
                MediaPlayer.Event.EncounteredError -> if (ready) stopped()
            }
        }
        onDispose {
            latestSave()
            vm.leftPlayer()
            player.setEventListener(null)
            player.detachViews()
            audio.abandonAudioFocusRequest(focus)
            // Native stop can wait for an outstanding SMB read; never block the UI thread.
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                gate.withLock {
                    source[0]?.giveUp()
                    player.stop()
                    player.release()
                    source[0]?.close()
                    source[0] =
                        null
                    native.release()
                }
            }
        }
    }
    DisposableEffect(activity, lifecycle, player, pip) {
        val main = activity as? MainActivity
        val oldLeave = main?.onLeavePlayback
        if (main !=
            null
        ) {
            main.onLeavePlayback =
                {
                    if (pip &&
                        player.isPlaying
                    ) {
                        runCatching {
                            main.enterPictureInPictureMode(
                                PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build(),
                            )
                        }
                    }
                }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP &&
                activity?.isInPictureInPictureMode != true
            ) {
                wantsPlay = false
                player.pause()
                latestSave()
            }
        }
        lifecycle.addObserver(observer)
        val noisy = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                if (i?.action ==
                    AudioManager.ACTION_AUDIO_BECOMING_NOISY
                ) {
                    wantsPlay = false
                    player.pause()
                    latestSave()
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            noisy,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose {
            lifecycle.removeObserver(observer)
            context.unregisterReceiver(noisy)
            main?.onLeavePlayback = oldLeave
        }
    }
    DisposableEffect(activity) {
        val window = activity?.window
        val before = window?.attributes?.screenBrightness
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        // Light icons over the black video, even in a light app theme; the theme's choice comes back on close.
        val lightBars = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = false
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (lightBars != null) controller?.isAppearanceLightStatusBars = lightBars
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (window !=
                null &&
                before != null
            ) {
                val a = window.attributes
                a.screenBrightness = before
                window.attributes = a
            }
        }
    }
    LaunchedEffect(wantsPlay, error) {
        if (wantsPlay &&
            error == null
        ) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    BackHandler {
        if (locked) {
            locked = false
        } else if (showQueue) {
            showQueue = false
        } else if (tracks) {
            tracks = false
        } else if (options) {
            options = false
        } else {
            onClose()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).clipToBounds()) {
        AndroidView(
            factory = {
                VLCVideoLayout(it).also { layout ->
                    player.attachViews(layout, null, true, true)
                    layout.importantForAccessibility =
                        android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES
                }
            },
            update = { layout ->
                layout.contentDescription =
                    if (playing &&
                        position > 1000 &&
                        videoOutput
                    ) {
                        "WMV playback active"
                    } else {
                        "WMV loading"
                    }
            },
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription =
                        if (playing &&
                            position > 1000 &&
                            videoOutput
                        ) {
                            "WMV playback active"
                        } else {
                            "WMV loading"
                        }
                }.graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                },
        )
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(player) {
                    detectTransformGestures {
                        _,
                        _,
                        factor,
                        _,
                        ->
                        zoom = (zoom * factor).coerceIn(1f, 4f)
                    }
                }.pointerInput(player) {
                    detectTapGestures(onTap = {
                        controls =
                            !controls
                    }, onDoubleTap = { where ->
                        player.setTime(
                            (
                                player.time + if (where.x <
                                    size.width / 2
                                ) {
                                    -10000
                                } else {
                                    10000
                                }
                            ).coerceAtLeast(0),
                        )
                        controls = true
                    })
                },
        )
        androidx.compose.animation.AnimatedVisibility(
            visible = (controls || !playing) && !locked && (activity as? MainActivity)?.playbackInPip != true,
            modifier = Modifier.fillMaxSize(),
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)),
        ) {
            LibraryPlayerControls(
                // While attached, the server's stills above the seek bar (Phase 3B, D-108).
                stillAt = remember(current.id) { vm.stillsFor(current) },
                title = current.name,
                position = position,
                duration = duration,
                isPlaying = playing,
                canPlay = ready,
                canPrevious = index > 0,
                canNext = index < queue.lastIndex || vm.playbackHasMore,
                queueLabel = "${index + 1} / ${queue.size}",
                onBack = onClose,
                onTogglePlayback = { if (player.isPlaying) pause() else play() },
                onSeek = { player.setTime(it); position = it; keepPlace(atOnce = false) },
                onPrevious = { save(); index-- },
                onNext = { save(); if (index < queue.lastIndex) index++ else onNextBatch() },
                onOptions = { options = true },
                onRotate = { orientation.rotate() },
                aspectLabel = "Zoom ${(zoom * 100).toInt()}%",
                onAspect = { zoom = if (zoom > 1f) 1f else 1.5f },
                onQueue = { showQueue = true },
                onLock = {
                    locked = true
                    showQueue = false
                    tracks = false
                    options = false
                    unlockHint++
                },
                onInteraction = { controls = true; controlsInteraction++ },
            )
        }
        if (locked) {
            PlayerLockOverlay(hint = unlockHint, onTap = { unlockHint++ }, onUnlock = { locked = false; controls = true; controlsInteraction++ })
        }
        error?.let { message ->
            Column(
                Modifier.align(Alignment.Center).widthIn(max = 420.dp)
                    .background(MaterialTheme.colorScheme.errorContainer).padding(20.dp),
            ) {
                Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
                TextButton(onClick = { studioTouch?.tap(); attempt++ }) { Text(stringResource(R.string.ui_retry_9f5cd8a)) }
            }
        }
    }
    if (showQueue) {
        SkyWingQueueDialog(queue.map { it.name }, index, vm.playbackHasMore,
            onDismiss = { showQueue = false; controls = true; controlsInteraction++ },
            onSelect = { save(); index = it; showQueue = false; controls = true; controlsInteraction++ })
    }
    if (tracks) {
        // Cinema Glass: the same dark glass panel as the main player's menus; every other theme keeps Material's own.
        AlertDialog(onDismissRequest = { tracks = false }, modifier = Modifier.playerDialogRim(), containerColor = playerDialogColor(), title = { Text(stringResource(R.string.ui_audio_and_subtitles_57d12f7)) }, text = {
            Column {
                VlcTracks("Audio", player.audioTracks.orEmpty().map { it.id to it.name }, on = player.audioTrack) {
                    player.setAudioTrack(it)
                    tracks = false
                }
                VlcTracks("Subtitle", player.spuTracks.orEmpty().map { it.id to it.name }, on = player.spuTrack) {
                    player.setSpuTrack(it)
                    tracks = false
                }
            }
        }, confirmButton = { TextButton(onClick = { studioTouch?.tap(); tracks = false }) { Text(stringResource(R.string.ui_close_bbfa773)) } })
    }
    if (options) {
        // Cinema Glass: a dark glass panel here too (see the tracks dialog above).
        AlertDialog(onDismissRequest = { options = false }, modifier = Modifier.playerDialogRim(), containerColor = playerDialogColor(), title = { Text(stringResource(R.string.ui_playback_options_75eab23)) }, text = {
            Column {
                TextButton(onClick = { studioTouch?.tap(); options = false; tracks = true }) { Text("Audio and subtitles") }
                TextButton(onClick = { studioTouch?.tap(); zoom = 1f }) { Text(stringResource(R.string.ui_reset_zoom_e573797)) }
                Row { listOf(0.75f, 1f, 1.5f, 2f).forEach { speed -> TextButton(onClick = { studioTouch?.tick(); player.rate = speed }) { Text("$speed×") } } }
                // Picture in picture now; whether leaving the app starts it is in Settings, Player.
                if (activity?.packageManager?.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) == true) {
                    TextButton(onClick = {
                        studioTouch?.tap()
                        options = false
                        runCatching { activity.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
                    }) { Text(stringResource(R.string.ui_picture_in_picture_89f875f)) }
                }
                Text(stringResource(R.string.ui_volume_3b18e8e))
                var volume by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()) }
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
                Slider(volume, {
                    volume =
                        it
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, it.toInt(), 0)
                }, valueRange = 0f..max)
                Text(stringResource(R.string.ui_brightness_e1a2b65))
                var light by remember {
                    mutableFloatStateOf(
                        activity
                            ?.window
                            ?.attributes
                            ?.screenBrightness
                            ?.takeIf { it >= 0 } ?: 0.5f,
                    )
                }
                Slider(light, {
                    light =
                        it
                    activity?.window?.let { w ->
                        val a = w.attributes
                        a.screenBrightness = it
                        w.attributes = a
                    }
                }, valueRange = 0.02f..1f)
            }
        }, confirmButton = { TextButton(onClick = { studioTouch?.tap(); options = false }) { Text(stringResource(R.string.ui_close_bbfa773)) } })
    }
}

/** English to start with, when the film has it, as in the main player. */
internal val VLC_OPTIONS = listOf("--no-video-title-show", "--no-stats", "--file-caching=1500", "--audio-language=en")

/** VLC's sounds or subtitles, by number and name; [on] is the one with the tick. In the dialog's own colours. */
@Composable
internal fun VlcTracks(kind: String, tracks: List<Pair<Int, String?>>, on: Int, onPick: (Int) -> Unit) {
    tracks.sortedBy { (id, name) -> vlcTrackOrder(id, name) }.forEach { (id, name) ->
        TrackLine("$kind: $name", selected = id == on, color = Color.Unspecified, tick = MaterialTheme.colorScheme.primary) { onPick(id) }
    }
}

/** The list's order: "Disable" (VLC's own first line, -1), then English, then the file's order. */
internal fun vlcTrackOrder(id: Int, name: String?): Int = when {
    id < 0 -> 0
    name?.contains("English", ignoreCase = true) == true -> 1
    else -> 2
}
