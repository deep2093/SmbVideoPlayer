package com.deepak.videolibrary.server

import android.content.Context
import android.os.SystemClock
import com.deepak.videolibrary.data.FolderLists
import com.deepak.videolibrary.data.KeptAssignments
import com.deepak.videolibrary.data.LibraryDatabase
import com.deepak.videolibrary.smb.HostFallback
import com.deepak.videolibrary.ui.AppDiagnostics
import com.deepak.videolibrary.vpn.SmbReachability
import com.deepak.videolibrary.vpn.VpnState
import com.deepak.videolibrary.vpn.WireGuardManager
import com.skywing.client.android.KeystoreDeviceKey
import com.skywing.client.android.KeystoreSecretStore
import com.skywing.client.connect.AppIdentity
import com.skywing.client.connect.ApiResult
import com.skywing.client.connect.ConnectionWatch
import com.skywing.client.connect.DeviceSession
import com.skywing.client.connect.FallbackProbe
import com.skywing.client.skywing.HiddenImport
import com.skywing.client.skywing.HiddenKind
import com.skywing.client.skywing.ImportSummary
import com.skywing.client.skywing.ItemStreams
import com.skywing.client.skywing.LibraryApi
import com.skywing.client.skywing.LibrarySync
import com.skywing.client.skywing.LocalHide
import com.skywing.client.skywing.ProgressApi
import com.skywing.client.skywing.ProgressSync
import com.skywing.client.skywing.UserDataApi
import com.skywing.client.skywing.UserDataSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import okhttp3.OkHttpClient
import com.skywing.api.ArtworkSettingsReply
import com.skywing.client.connect.ConnectionState
import com.skywing.client.skywing.ArtworkAdminApi
import com.skywing.client.skywing.ArtworkApi
import com.skywing.client.skywing.ArtworkChoices
import com.skywing.client.skywing.ArtworkReviewApi
import com.skywing.client.skywing.ArtworkSync
import com.skywing.client.skywing.FlushResult
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.Request
import com.skywing.client.skywing.LocalArtwork
import com.skywing.client.skywing.SharedFolderSync
import com.skywing.client.skywing.SharedFolderSyncResult
import com.skywing.client.skywing.SharedFoldersApi
import com.skywing.client.skywing.ArtworkImport
import java.io.File
import kotlinx.coroutines.launch
import java.time.Clock

/**
 * Everything one attached library uses to talk to its SkyWing Server (doc 06; D-080 to D-083): the kit's session and
 * APIs over this library's stores, the sinks, the hide writer, the connection hub and the sync lock. Built only while
 * the library is attached; [close] on detach.
 */
class ServerServices(
    context: Context,
    val libraryId: String,
    val attachment: AttachmentStore,
    private val db: LibraryDatabase,
    private val scope: suspend () -> ServerScope,
    kept: KeptAssignments,
    val connectionKey: String,
    private val smbHosts: () -> List<String>,
    filesDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    /** The server's pictures changed: the app's screens draw their cards and covers again (Phase 3B). */
    onArtworkChanged: () -> Unit = {},
    /** This device's artwork history for the one-time import, by the names' labels (Phase 3B, D-098). */
    private val localArtwork: suspend (labels: Map<String, String>) -> LocalArtwork? = { null },
    /** This device's artwork settings as the server's row (the server takes them only while never set, D-107). */
    private val deviceArtSettings: () -> com.skywing.api.ArtworkSettings? = { null },
    /** The library's Virtual and Custom folders for the names report; null until the library screen has listed them. */
    private val nameFolders: suspend () -> List<AppNameFolder>? = { null },
    /** The server's artwork settings were read or saved (Phase 3B): the settings screens show them. */
    private val onServerSettings: () -> Unit = {},
    /** The library's Virtual and Custom folders (Phase 6C), and what puts them aside before all devices share them. */
    folders: FolderLists,
    keepFoldersCopy: suspend () -> Unit,
    /** Virtual folders another device deleted or made, for their covers: id here and name. */
    onVirtualFolders: suspend (gone: List<Pair<String, String>>, made: List<Pair<String, String>>) -> Unit = { _, _ -> },
) {
    private val app = context.applicationContext
    private val job = SupervisorJob()
    private val background = CoroutineScope(job + Dispatchers.IO)

    val session = DeviceSession(OkHttpClient(), deviceKey(libraryId), attachment.profiles, secrets(libraryId, filesDir), Clock.systemUTC())
    /** The admin unlock, one for every screen that needs it (Build 2). */
    val gate = AdminGate({ password -> session.admin.unlock(password) })

    /** The admin password on this phone, for an owner who ticked "Use fingerprint or PIN next time" (Build 2). */
    val savedPassword = SavedAdminPassword(
        KeystoreUnlockKeys(app, libraryId),
        FileByteStore(File(filesDir, "server-admin/$libraryId.bin")),
    )
    val library = LibraryApi(session)
    val userData = UserDataApi(session)
    val streams = ItemStreams(session)

    /** The kit keeps the link's speed for 10 minutes; on another network it is measured again (Phase 5B). */
    private val playbackHere = PerNetwork<PlaybackCalls> {
        AskedOnce(KitPlayback(com.skywing.client.skywing.PlaybackApi(session)), android.os.SystemClock::elapsedRealtime)
    }
    val playback: PlaybackCalls get() = playbackHere.current
    fun onNetwork(handle: Long) = playbackHere.on(handle)
    val awayNotes = AwayNoteStore(app.getSharedPreferences(prefsName(libraryId), Context.MODE_PRIVATE))
    val pending = RoomPendingWrites(db)
    val librarySink = RoomLibrarySink(db, scope, kept, connectionKey, folders)
    val librarySync = LibrarySync(library, librarySink)
    val userDataSync = UserDataSync(userData, RoomUserDataSink(db, scope, connectionKey), pending)
    val hideWriter = HideWriter(db, connectionKey, clock)

    /** The folders all devices share (Phase 6C); one for the library, and only once it is attached: it needs the path mapping. */
    private val sharedFolders by lazy {
        val mapping = checkNotNull(attachment.read()).mapping
        val rows = RoomSharedFolders(db, folders, connectionKey, mapping, scope, keepFoldersCopy, onImported = attachment::noteFolders, onVirtualFolders = onVirtualFolders)
        rows to SharedFolderSync(SharedFoldersApi(session), rows, rows, mapping)
    }

    /** The server's last answer: it is from before the shared folders, so their changes wait for its update. */
    @Volatile private var foldersTooOld = false

    private val foldersStep = FoldersStep(db) {
        val (rows, sync) = sharedFolders
        sync.sync().also {
            foldersTooOld = it.serverTooOld()
            // Also when it failed on the way: the next sync doesn't name them again.
            attachment.noteFolders(null, rows.named(it.left))
        }
    }

    /** Changes of folders that wait to be sent. */
    suspend fun foldersWaiting(): Int = foldersStep.waiting()

    /** Which paths the server covers for this library now: the same scope the sinks use (D-081). */
    suspend fun currentScope(): ServerScope = scope()

    /** This library has no drive: it was set up with the pairing code only (D-131). Read each time: attaching sets it. */
    val serverOnly: Boolean get() = attachment.read()?.serverOnly == true

    /** The server's list has come over at least once: a film without a number isn't in it. */
    val listed: Boolean get() = attachment.read()?.importDone == true

    /** Watch progress: the same place and the same Continue watching on every device (Phase 4B). */
    val progress: ServerProgress = ServerProgress(
        ProgressWriter(db, connectionKey, clock),
        RoomProgress(db, scope, connectionKey),
        background,
        calls = ::progressCalls,
        server = { hub.state.value },
        beforePlay = { withContext(Dispatchers.IO) { hub.beforePlay() } },
        firstCheck = { hub.checkedState() },
        closing = { closing },
        fallback = { ServerSyncWorker.enqueue(app, libraryId) },
        clock = clock,
        uptime = SystemClock::elapsedRealtime,
        lookTook = { ms -> AppDiagnostics.record(app, "progress", "lookMs=$ms") },
        onHistorySent = attachment::noteHistorySent,
    )
    private var kitProgress: ProgressCalls? = null

    /** The kit's positions sync, one for the library, made on first use: the path mapping exists once attached. */
    @Synchronized private fun progressCalls(): ProgressCalls? = kitProgress ?: attachment.read()?.let { attached ->
        val sync = ProgressSync(ProgressApi(session), progress.rows, progress.rows, attached.mapping)
        object : ProgressCalls {
            override suspend fun sync() = sync.sync()
            override suspend fun pull(itemId: String, via: com.skywing.client.connect.Address) = sync.pull(itemId, via)
        }.also { kitProgress = it }
    }

    /** The kit's artwork calls (Phase 3B). */
    val artworkApi = ArtworkApi(session)

    /** The Virtual and Custom folders reported as names, and their renames (Phase 3B, D-109). */
    val names = NameReporter(ArtworkNameCalls(artworkApi), RoomNameStore(db, attachment), clock)

    /** What the library shows from the server's artwork (Phase 3B, D-106), read by the app's display code. */
    val artwork = ServerArtwork(
        db,
        File(filesDir, "server-art"),
        importDone = { attachment.read()?.artworkImportDone == true },
        onChanged = onArtworkChanged,
    )

    /** Set when the device stops using the server: the picture copy stops between pictures (Phase 3B). */
    @Volatile var closing = false

    private fun artworkChanged() {
        background.launch { runCatching { artwork.reload() } }
    }

    /** The artwork feed (D-106), the hand choices waiting to go (D-097), the admin calls and the picture copy (D-108). */
    val artworkSink = RoomArtworkSink(db, counts = { attachment.saveReviewCounts(it) }, onChanged = ::artworkChanged)
    val artworkSync = ArtworkSync(artworkApi, artworkSink)
    val pendingChoices = RoomPendingChoices(db, File(filesDir, "server-art/pending"))
    val choices = ArtworkChoices(artworkApi, pendingChoices)
    val admin = ArtworkAdminApi(session)
    private val reviewApi = ArtworkReviewApi(session)

    /** Hand choices made on this device go to the server through the queue (Phase 3B, D-097). */
    val choiceWriter = ServerChoiceWriter(
        db, pendingChoices, File(filesDir, "server-art/pending"), artwork, clock,
        onQueued = { ServerSyncWorker.enqueue(app, libraryId) },
    )
    val pictures = ServerPictures(
        db,
        File(filesDir, "server-art"),
        closing = { closing },
        urlFor = { want ->
            (hub.state.value as? ConnectionState.Server)?.address?.let { via ->
                artworkApi.pictureUrl(want.ownerKind, want.ownerId, want.slot, want.version, via, want.tall)
            }
        },
        fetch = ::download,
        onChanged = ::artworkChanged,
    )

    /** The Videos banner's large pictures, fetched when the banner shows them (server 0.5.3, D-114). */
    val largePictures = ServerLargePictures(
        File(filesDir, "server-art/large"),
        urlFor = { want ->
            address()?.takeUnless { closing }
                ?.let { via -> artworkApi.pictureUrl(want.ownerKind, want.ownerId, want.slot, want.version, via) }
                ?.let(::largeUrl)
        },
        fetch = ::download,
        widthOf = { file ->
            android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                .also { android.graphics.BitmapFactory.decodeFile(file.path, it) }.outWidth
        },
    )

    /** Writes [url]'s picture to [into], at most [PICTURE_BYTES]; false for a refusal or a picture too large. */
    private suspend fun download(url: HttpUrl, into: File): Boolean = withContext(Dispatchers.IO) {
        into.outputStream().use { output -> copyPicture(pictureCall(url), output) }
    }

    /** [download] for a picture that may not be wanted any more before it is there (D-176). */
    private suspend fun downloadWhileWanted(url: HttpUrl, into: File): Boolean {
        val call = pictureCall(url)
        return call.endingWithItsJob { withContext(Dispatchers.IO) { into.outputStream().use { output -> copyPicture(call, output) } } }
    }

    /** [url]'s picture in memory, at most [PICTURE_BYTES]; null for a refusal, no answer or a picture too large. */
    private suspend fun pictureBytes(url: HttpUrl): ByteArray? = withContext(Dispatchers.IO) {
        val out = java.io.ByteArrayOutputStream()
        val ok = try {
            copyPicture(pictureCall(url), out)
        } catch (e: java.io.IOException) {
            false
        }
        if (ok) out.toByteArray() else null
    }

    private fun pictureCall(url: HttpUrl) = streams.client.newCall(Request.Builder().url(url).build())

    private fun copyPicture(call: okhttp3.Call, output: java.io.OutputStream): Boolean =
        call.execute().use { response ->
            val body = response.body ?: return@use false
            if (!response.isSuccessful || body.contentLength() > PICTURE_BYTES) return@use false
            body.byteStream().use { input -> copyAtMost(input, output, PICTURE_BYTES) }
        }

    /** The address in use, or null while the server is away. */
    private fun address(): com.skywing.client.connect.Address? = (hub.state.value as? ConnectionState.Server)?.address

    /** Change cover's searches and "Earlier suggestions" through the server (Phase 3B, D-110). */
    val search = ServerSearch(ReviewSearchCalls(reviewApi, ::address), picture = ::pictureBytes)

    /** The review list of [group] (`scene`, `portrait`, `movie`) from the server (Phase 3B, D-110). */
    fun review(group: String): ServerReview = ServerReview(
        KitReviewCalls(reviewApi),
        group,
        videos = { ids ->
            ids.distinct().chunked(VIDEO_CHUNK).flatMap { db.serverArtDao().videosWithServerIds(it) }
                .filter { it.serverId != null }.associateBy { it.serverId!! }
        },
        clock = clock,
    )

    /** The seek-bar stills while dragging (Phase 3B, D-108). */
    val stills = ServerStills(
        object : StillsCalls {
            override suspend fun index(itemId: String) = artworkApi.stills(itemId)

            override fun sheetUrl(itemId: String, n: Int, version: Long): HttpUrl? =
                address()?.let { via -> artworkApi.stillsSheetUrl(itemId, n, version, via) }
        },
        app.cacheDir,
        fetch = ::downloadWhileWanted,
        scope = background,
    )

    /** A film's frames from the server, for the frame picker and "Make a moving cover" (Phase 3B, D-110). */
    fun frames(itemId: String, durationMs: Long): ServerFrames = ServerFrames(
        { id, at, exact -> artworkApi.frame(id, at, exact) },
        itemId,
        com.deepak.videolibrary.thumbs.FrameGrabber.Info(durationMs, 0, 0),
    )

    /** The SMB address answers (a TCP connect only, never a session or the drive). */
    val smbAnswers = FallbackProbe { SmbReachability(app).isDirectlyReachable(smbHosts(), SMB_PROBE_MS) }

    val hub: ConnectionHub = ConnectionHub(
        ConnectionWatch(session, AppIdentity("android", appVersion(app)), smbAnswers),
        background,
        clock,
    ) {
        // The positions by themselves too: a job that waits to try again, or copies pictures, holds up the next one.
        progress.sender.atOnce()
        ServerSyncWorker.enqueue(app, libraryId)
    }

    /**
     * Whether a film that only the drive has can't be had here (D-174, [asksTheDriveFirst]). The drive is asked as it is before each
     * connection, over the way this device goes now, a VPN included: a TCP connect only. The app's own VPN may just be coming up: that
     * is waited for.
     */
    suspend fun playsOnlyAtHome(): Boolean {
        val vpn = WireGuardManager.get(app)
        withTimeoutOrNull(VPN_WAIT_MS) { combine(vpn.state, vpn.launchBusy) { state, busy -> busy || state == VpnState.Connecting }.first { !it } }
        if (withContext(Dispatchers.IO) { HostFallback.anyAnswers(smbHosts()) }) return false
        val state = withTimeoutOrNull(ConnectionHub.SERVER_ONLY_WAIT_MS) { hub.checkedState() } ?: hub.state.value
        return playsOnlyAtHome(state, status.value.removed, listed)
    }

    /** Every sync, import and resync of this library, the attach screen's too. */
    val syncLock = Mutex()

    init {
        background.launch { runCatching { artwork.reload() } }
    }

    private val _status = MutableStateFlow(SyncStatus(at = null, action = null, removed = false))
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    private var listedFolders: List<AppNameFolder>? = null

    private val steps = SyncAll(
        lock = syncLock,
        library = { librarySync.sync() },
        importNeeded = { attachment.read()?.importDone == false },
        import = { importHides() },
        userData = { userDataSync.sync() },
        artwork = ArtworkSteps(
            names = {
                listedFolders = nameFolders()
                listedFolders?.let { names.report(nameTargets(it)) } ?: ApiResult.Ok(Unit)
            },
            importNeeded = { attachment.read()?.artworkImportDone == false && listedFolders != null },
            import = { importArtwork(listedFolders.orEmpty().associate { it.appKey to it.label }) },
            flushChoices = {
                when (val flushed = choices.flush()) {
                    is FlushResult.Done -> ApiResult.Ok(Unit)
                    is FlushResult.Stopped -> flushed.result
                }
            },
            feed = { artworkSync.sync() },
            dropConfirmed = { pendingChoices.dropConfirmed() },
            settings = { saveServerSettings() },
            pictures = { pictures.fillBatch() },
            cleanUp = { pictures.deleteUnused() },
        ),
        progress = { progress.sync() },
        progressLeft = { before -> progress.rows.waiting(before) },
        whereNow = { session.me() }, // without an answer nothing changes
        folders = foldersStep::run,
        foldersLeft = foldersStep::left,
        clock = clock,
    )

    /**
     * Under [syncLock]: the library sync, then (until it is done) the hide import, then the user-data sync, the positions
     * (Phase 4B) and the names report; then the artwork steps (Phase 3B, see [ArtworkSteps]).
     */
    suspend fun syncAll(withArtwork: Boolean = true): SyncRun = steps.run(withArtwork)

    /** The server's shared artwork settings and which keys it holds, kept for Settings (Phase 3B); a refusal keeps the last. */
    /** Reads the server's artwork settings again (after a key changed on the admin page). */
    suspend fun refreshServerSettings(): ApiResult<ArtworkSettingsReply> = saveServerSettings()

    private suspend fun saveServerSettings(): ApiResult<ArtworkSettingsReply> =
        admin.settings().also { if (it is ApiResult.Ok) keepServerSettings(it.value) }

    /** Keeps the server's settings reply (read or just saved) and tells the settings screens. */
    fun keepServerSettings(reply: ArtworkSettingsReply) {
        attachment.saveServerArtSettings(SETTINGS_JSON.encodeToString(ArtworkSettingsReply.serializer(), reply))
        onServerSettings()
    }

    /**
     * No hide, no folder's change (Phase 6C; with a server too old for them they don't count), no hand choice (Phase 3B) and no position made before [before] (Phase 4B) waits to be sent: a failed sync is
     * then not tried again at once. After a run [before] is its start, as a film being watched always has a newer save, and a
     * folder that was changed meanwhile has a sync job of its own.
     */
    suspend fun nothingWaiting(before: Long = Long.MAX_VALUE): Boolean =
        pending.count() == 0 && (foldersTooOld || (if (before == Long.MAX_VALUE) foldersStep.waiting() else foldersStep.left()) == 0) && pendingChoices.count() == 0 && progress.rows.waiting(before) == 0

    /** The server's artwork settings and saved keys as last read; null before the first read. */
    fun savedServerSettings(): ArtworkSettingsReply? = attachment.serverArtSettings()?.let { text ->
        runCatching { SETTINGS_JSON.decodeFromString(ArtworkSettingsReply.serializer(), text) }.getOrNull()
    }

    /** Before leaving: the folders' changes (Phase 6C; not before the first sync, nothing is shared then), the waiting taps, the positions (Phase 4B), then the waiting hand choices, each sent once (Phase 3B). */
    suspend fun flushBeforeLeaving() {
        closing = true
        syncLock.withLock { flushEach({ if (sharedFolders.first.cursor() != null) foldersStep.run() }, { userDataSync.flush() }, { progress.flush() }, { choices.flush() }) }
    }

    fun record(status: SyncStatus) {
        _status.value = status
    }

    private val _importUnmatched = MutableStateFlow<List<String>>(emptyList())

    /** Up to 20 hidden paths the last hide import could not match: shown in Diagnostics on this device only, never logged. */
    val importUnmatched: StateFlow<List<String>> = _importUnmatched.asStateFlow()

    /** The notice on Home after the artwork import, until it is closed (Phase 3B): how many couldn't be matched. */
    val artworkImportNotice: StateFlow<Int?> get() = attachment.artworkImportNotice

    fun closeArtworkNotice() = attachment.artworkNoticeSeen()

    /**
     * The one-time artwork import (D-098), after the names report: this device's history goes up once; on `Ok` the
     * attachment remembers it, so from then on the server's slots are final here (D-106).
     */
    suspend fun importArtwork(labels: Map<String, String>): ApiResult<ImportSummary> {
        val attached = attachment.read() ?: return ApiResult.NotFound
        val local = localArtwork(labels)?.copy(settings = deviceArtSettings()) ?: return ApiResult.NotFound
        val result = ArtworkImport(artworkApi, attached.mapping).run(local)
        if (result is ApiResult.Ok) {
            attachment.read()?.let { attachment.write(it.copy(artworkImportDone = true)) }
            attachment.saveArtworkImport(result.value.unmatched)
            artwork.reload()
        }
        return result
    }

    fun close() {
        closing = true
        gate.close()
        hub.onBackground()
        background.cancel()
    }

    private suspend fun importHides(): ApiResult<ImportSummary> {
        val attached = attachment.read() ?: return ApiResult.NotFound
        val videos = db.dao()
        val hides = db.serverDao().fileAndFolderHides(connectionKey).map { hide ->
            if (hide.kind == "FILE") {
                LocalHide(HiddenKind.ITEM, hide.target, videos.findVideo(hide.target)?.size)
            } else {
                LocalHide(HiddenKind.FOLDER, hide.target, null)
            }
        }
        val result = HiddenImport(userData, attached.mapping).run(hides)
        if (result is ApiResult.Ok) {
            _importUnmatched.value = result.value.unmatchedSample.take(20)
            attachment.read()?.let { attachment.write(it.copy(importDone = true)) }
        }
        return result
    }

    companion object {
        const val SMB_PROBE_MS = 1_500
        private const val VPN_WAIT_MS = 10_000L

        /** The device key, the same one across restarts until forgotten (D-080). */
        fun deviceKey(libraryId: String) = KeystoreDeviceKey("skywing-server-device-$libraryId")

        /** The token, sealed with a Keystore key, in the library's own files (D-080). */
        fun secrets(libraryId: String, filesDir: File) =
            KeystoreSecretStore("skywing-server-token-$libraryId", FileByteStore(File(filesDir, "server-token.bin")))

        fun prefsName(libraryId: String) = "server-$libraryId"

        fun appVersion(context: Context): String =
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0"
    }
}

/** The largest picture copied from the server: its moving-cover limit, which the app takes too (final review I3). */
internal const val PICTURE_BYTES = 20_000_000L
private val SETTINGS_JSON = Json { ignoreUnknownKeys = true }
private const val VIDEO_CHUNK = 500
