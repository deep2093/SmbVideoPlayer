package com.deepak.videolibrary

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import com.deepak.videolibrary.data.*
import com.deepak.videolibrary.scan.ScanRepository
import com.deepak.videolibrary.settings.*
import com.deepak.videolibrary.thumbs.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.io.File

/** Each saved server/account/root has its own persistent index and artwork. */
class ServiceLocator internal constructor(context: Context, val libraryId: String, val settings: SettingsStore) {
    private val registry = context.getSharedPreferences("library_registry", Context.MODE_PRIVATE)
    private val legacy = registry.getString("legacy_library", null) == libraryId
    val artworkContext: Context = object : ContextWrapper(context) {
        override fun getFilesDir(): File = if (legacy) context.filesDir else File(context.filesDir, "libraries/$libraryId").apply { mkdirs() }
    }
    val db: LibraryDatabase = Room.databaseBuilder(context, LibraryDatabase::class.java,
        if (legacy) "library.db" else "library-$libraryId.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9).build()
    /** Custom folders of videos a scan removed, given back when the file returns (renamed, moved back, re-cased). */
    val keptAssignments = KeptAssignments(File(artworkContext.filesDir, "kept-assignments.json"))
    val scanRepository = ScanRepository(
        db,
        context.getSharedPreferences("scan-owners-$libraryId", Context.MODE_PRIVATE),
        { folders.roots() },
        keptAssignments,
    )
    val thumbnails = ThumbnailGenerator(artworkContext, db) { server != null }
    val lengthBackfill = com.deepak.videolibrary.thumbs.VideoLengthBackfill(artworkContext, db)
    val covers = CoverBuilder(artworkContext, db)

    /** Cover-art choices (per library). Its own small database keeps the main library schema unchanged. */
    private val artworkDb: com.deepak.videolibrary.artwork.ArtworkDatabase = Room.databaseBuilder(
        context, com.deepak.videolibrary.artwork.ArtworkDatabase::class.java, "artwork-$libraryId.db",
    ).build()
    val providerKeys = com.deepak.videolibrary.artwork.online.ProviderKeys(context)
    val sceneMetadataPreferences = com.deepak.videolibrary.metadata.SceneMetadataPreferences(context, libraryId)
    val sceneMetadataStore = com.deepak.videolibrary.metadata.SceneMetadataStore(context, libraryId)
    val scenePosters = com.deepak.videolibrary.metadata.ScenePosterCache(context, libraryId)
    val moviePosters = com.deepak.videolibrary.artwork.MoviePosterCache(context, libraryId)
    val artwork = com.deepak.videolibrary.artwork.ArtworkRepository(
        artworkContext, artworkDb, com.deepak.videolibrary.artwork.ArtworkPreferences(context, libraryId),
    )
    val folderCovers = com.deepak.videolibrary.artwork.FolderCovers(artwork)
    val performerSearch = com.deepak.videolibrary.artwork.online.PerformerSearch.default(providerKeys, sceneMetadataPreferences)
    val portraitFetcher = com.deepak.videolibrary.artwork.PortraitFetcher(context, artwork, performerSearch, sceneMetadataPreferences)

    // SkyWing Server (doc 06, D-080). This library's identity fixes its host, share and start folder.
    private val appContext: Context = context.applicationContext ?: context
    private val identity: SmbSettings = settings.load()
    /** host/share, the key of this library's hides and positions. */
    val connectionKey: String = identity.host.trim().lowercase(java.util.Locale.ROOT) + "/" + identity.share.trim().lowercase(java.util.Locale.ROOT)
    val serverAttachment = com.deepak.videolibrary.server.AttachmentStore(
        context.getSharedPreferences(com.deepak.videolibrary.server.ServerServices.prefsName(libraryId), Context.MODE_PRIVATE),
    )
    /** Where attached settings changes are sent from (they outlive a screen). Declared before [server]. */
    private val settingsScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    /** The Virtual and Custom folders of this library (Phase 6C, D-203). */
    val folders = FolderLists(
        db, connectionKey, OldFolderLists(context, connectionKey), settingsScope,
        mapping = { serverAttachment.read()?.mapping },
        onQueued = { com.deepak.videolibrary.server.ServerSyncWorker.enqueue(appContext, libraryId) },
        earlier = EarlierLibrary(context, connectionKey, libraryId) { id ->
            context.getDatabasePath(if (registry.getString("legacy_library", null) == id) "library.db" else "library-$id.db")
        },
    )

    /** This device's folders from before all devices shared them (Phase 6C, D-206); made right before they first go. */
    val foldersCopy = FoldersCopy(File(artworkContext.filesDir, "folders-before-sharing.json")) {
        LibraryBackup(db, libraryId, connectionKey, folders).export()
    }

    init {
        // The lists of an earlier version come over before anybody opens a page; every way in asks for it again.
        settingsScope.launch {
            try {
                folders.takeOver()
            } catch (e: Exception) {
                android.util.Log.w("ServiceLocator", "The folder lists did not move: ${e.javaClass.simpleName}")
            }
        }
    }

    /** The artwork settings while attached (Phase 3B, D-107); null while not attached. Declared before [server]. */
    @Volatile var attachedSettings: com.deepak.videolibrary.server.AttachedSettings? = null
        private set

    /**
     * The server's services while this library is attached; null means the drive only, exactly as before. Built with
     * the library (off the main thread); one that can't be built (a Keystore that refuses) leaves the drive only, so
     * the app still opens. Its timed checks start at once while the app is in front.
     */
    @Volatile var server: com.deepak.videolibrary.server.ServerServices? =
        if (serverAttachment.read() != null) builtServerOrNull()?.also { if (appInFront) it.hub.onForeground() } else null
        private set

    private val serverState = MutableStateFlow(server)

    /**
     * [server] to watch (Phase 4C): the screens that change with attaching and leaving (the Settings list, the empty
     * Videos page, the Hidden list) follow it at once. Set after the attachment is written or forgotten.
     */
    val serverChanges: kotlinx.coroutines.flow.StateFlow<com.deepak.videolibrary.server.ServerServices?> = serverState

    private fun builtServerOrNull(): com.deepak.videolibrary.server.ServerServices? = try {
        buildServer()
    } catch (e: Exception) {
        // The class only: never the message.
        android.util.Log.w("ServiceLocator", "SkyWing Server not started: ${e.javaClass.simpleName}")
        null
    }

    /** Counts the moves on the drive that [moveInFolderLists] wrote down, so an open Folders page reads its list again. */
    val folderListsMoved = MutableStateFlow(0)

    /**
     * [from] became [to] on the drive: the Original folders that list it by its path follow it. On the main thread, where
     * the app's own changes to that list are made, so neither writes over the other. The other folders: [FolderLists.moved].
     */
    @androidx.annotation.MainThread
    fun moveInFolderLists(key: String, from: String, to: String) {
        val originals = OriginalRootStore(artworkContext)
        originals.save(key, OriginalRootStore.normalize(originals.load(key).map { movedPath(it, from, to) }))
        folderListsMoved.value++
    }

    /** After attaching: the services, built once. */
    @Synchronized fun startServer(): com.deepak.videolibrary.server.ServerServices =
        server ?: buildServer().also { built ->
            server = built
            serverState.value = built
            if (appInFront) built.hub.onForeground()
        }

    /** After detaching: the app's own scans are back. */
    @Synchronized fun stopServer() {
        attachedSettings?.stop()
        attachedSettings = null
        server?.close()
        server = null
        serverState.value = null
    }

    /**
     * Stop using SkyWing Server (doc 06 section 3.3): unsent taps go once, the device leaves, then the key, the token,
     * the attachment and the server's data are forgotten. The library stays; the next Refresh reconciles over SMB.
     */
    suspend fun detachServer(): com.skywing.client.connect.LeaveResult {
        val running = server ?: return com.skywing.client.connect.LeaveResult.Left
        // Read before the attachment is forgotten (Phase 4C, D-133).
        val serverOnly = running.serverOnly
        androidx.work.WorkManager.getInstance(appContext)
            .cancelUniqueWork(com.deepak.videolibrary.server.ServerSyncWorker.name(libraryId))
        return com.deepak.videolibrary.server.Detach(
            flush = { running.flushBeforeLeaving() },
            leave = { running.session.leave() },
            // A Keystore that refuses only leaves an unused key behind. The admin password saved here goes too.
            forgetKey = {
                runCatching { com.deepak.videolibrary.server.ServerServices.deviceKey(libraryId).forget() }
                running.savedPassword.forget()
            },
            clearSecrets = { com.deepak.videolibrary.server.ServerServices.secrets(libraryId, artworkContext.filesDir).clear() },
            clearAttachment = { serverAttachment.clear() },
            clearServerData = {
                running.syncLock.withLock {
                    db.serverDao().clearServerData()
                    com.deepak.videolibrary.server.forgetServerArtwork(db, java.io.File(artworkContext.filesDir, "server-art")) { id ->
                        com.deepak.videolibrary.thumbs.ThumbStore.thumbFile(artworkContext, id).isFile
                    }
                }
            },
            close = { stopServer() },
            forgetVideos = if (serverOnly) ({ running.syncLock.withLock { db.dao().deleteAllVideos() } }) else null,
        ).run()
    }

    /** The server items this library covers: the folders its own scan starts from, mapped as attached (D-081). */
    suspend fun serverScope(): com.deepak.videolibrary.server.ServerScope {
        val mapping = serverAttachment.read()?.mapping ?: com.skywing.client.skywing.PathMapping("", "")
        val roots = com.deepak.videolibrary.scan.scanRoots(
            SettingsStore.normalizeRoot(identity.rootPath),
            db.libraryState().savedCollections(connectionKey).mapNotNull { it.sourcePath },
            folders.roots(),
        )
        return com.deepak.videolibrary.server.ServerScope(mapping, roots, settings.groupingRule(identity))
    }

    private fun smbHosts(): List<String> {
        val current = settings.load().takeIf { LibraryIdentity.of(it) == libraryId } ?: identity
        return listOf(current.host) + com.deepak.videolibrary.smb.HostFallback.parse(current.alternateHosts)
    }

    private fun buildServer() = com.deepak.videolibrary.server.ServerServices(
        appContext, libraryId, serverAttachment, db, ::serverScope, keptAssignments, connectionKey, ::smbHosts, artworkContext.filesDir,
        onArtworkChanged = {
            artwork.settingsChanged()
            com.deepak.videolibrary.thumbs.CustomThumbs.serverChanged()
        },
        localArtwork = { labels ->
            com.deepak.videolibrary.server.LocalArtworkCollector(
                artworkContext, db, artwork, sceneMetadataStore, moviePosters, java.io.File(artworkContext.filesDir, "server-art/import-stills"),
            ).collect(labels)
        },
        deviceArtSettings = {
            com.deepak.videolibrary.server.ServerArtSettings.toServer(artwork.settings.value, sceneMetadataPreferences.settings.value)
        },
        nameFolders = { nameFolders?.invoke() },
        onServerSettings = { attachedSettings?.refresh() },
        folders = folders,
        keepFoldersCopy = { foldersCopy.keep(serverAttachment.read()?.attachedAt ?: 0) },
        onVirtualFolders = folderCovers::virtualFolders,
    ).also { built ->
        attachedSettings = com.deepak.videolibrary.server.AttachedSettings(
            artwork.preferences,
            sceneMetadataPreferences,
            com.deepak.videolibrary.server.SharedSettings(
                kept = { built.savedServerSettings() },
                save = { row -> built.admin.saveSettings(row).also { if (it is com.skywing.client.connect.ApiResult.Ok) built.keepServerSettings(it.value) } },
                keep = {},
                gate = built.gate,
            ),
            scope = settingsScope,
            onChanged = { artwork.settingsChanged() },
        ).also { it.refresh() }
    }

    /** The library screen's Virtual and Custom folders for the names report (Phase 3B); set while that screen exists. */
    @Volatile var nameFolders: (suspend () -> List<com.deepak.videolibrary.server.AppNameFolder>)? = null

    companion object {
        /** True while an activity is started (process-wide), so an attached library's server checks only then. */
        @Volatile var appInFront: Boolean = false

        // Holds the application context only, as [instances] does.
        @android.annotation.SuppressLint("StaticFieldLeak")
        @Volatile private var latest: ServiceLocator? = null

        /** The library built last, or null before the first [get]; never builds one (safe on the main thread). */
        fun peek(): ServiceLocator? = latest

        private val instances = HashMap<String, ServiceLocator>()
        private var store: SettingsStore? = null
        @Synchronized fun get(context: Context): ServiceLocator {
            val app = context.applicationContext
            val settings = store ?: SettingsStore(app).also { store = it }
            val id = LibraryIdentity.of(settings.load())
            val registry = app.getSharedPreferences("library_registry", Context.MODE_PRIVATE)
            // Adopt the existing database exactly once, before the first connection can be changed.
            if (!registry.contains("legacy_library")) {
                check(registry.edit().putString("legacy_library", id).commit()) { "Could not register existing library" }
            }
            return instances.getOrPut(id) { ServiceLocator(app, id, settings) }.also { latest = it }
        }
    }
}
