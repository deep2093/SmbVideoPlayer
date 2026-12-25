package com.deepak.videolibrary.ui

import android.app.Application
import com.deepak.videolibrary.server.ServerSyncWorker
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.cachedIn
import androidx.room.withTransaction
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.data.*
import com.deepak.videolibrary.data.CustomFolderEntity
import com.deepak.videolibrary.data.ScanErrorEntity
import com.deepak.videolibrary.data.ScanSessionEntity
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.files.TransferWorker
import com.deepak.videolibrary.scan.ScanMode
import com.deepak.videolibrary.scan.ScanWorker
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.smb.SmbConnection
import com.deepak.videolibrary.smb.SmbEntry
import com.deepak.videolibrary.smb.SmbErrors
import com.deepak.videolibrary.thumbs.ThumbStore
import com.deepak.videolibrary.thumbs.ThumbnailWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface TestState {
    data object Idle : TestState
    data object Running : TestState
    data class Success(val message: String) : TestState
    data class Failure(val message: String) : TestState
}

/**
 * Library pages hold a place for every video (owner, 2026-12-14): fast scroll spans the whole list and can jump far,
 * instead of ending at the last video loaded so far.
 */
internal val LIBRARY_PAGING = PagingConfig(pageSize = 60, initialLoadSize = 90, enablePlaceholders = true, jumpThreshold = 180)

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel @JvmOverloads constructor(app: Application, private val services: ServiceLocator = ServiceLocator.get(app)) : AndroidViewModel(app) {
    val artworkContext get() = services.artworkContext
    /** This view model's library, for screens that read it directly (the attached review window). */
    internal val serviceLocator: ServiceLocator get() = services
    private val dao = services.db.dao()
    private val settingsStore = services.settings
    private val stateDao = services.db.libraryState()
    var settings by mutableStateOf(settingsStore.load())
        private set

    /** Attached to a SkyWing Server now; read on each call, as attaching starts the server's services. */
    fun attachedToServer(): Boolean = services.server != null

    /** The server's services as they change (null: not attached), for screens that follow attaching and leaving. */
    val serverNow: StateFlow<com.deepak.videolibrary.server.ServerServices?> = services.serverChanges

    /** Set up with the pairing code only: no drive at all (Phase 4C, D-131). */
    fun serverOnlyLibrary(): Boolean = services.server?.serverOnly == true

    /** Drive settings are saved (an address or a share), so the empty Videos screen keeps today's words (Phase 4C). */
    fun driveSaved(): Boolean = com.deepak.videolibrary.server.driveSaved(settings)
    val namespace = MutableStateFlow(connectionKey(settings))
    private val storageReady = MutableStateFlow(false)
    // Which Folders tabs show, in order (0 Custom, 1 Virtual, 2 Original). At least one always shows.
    private val sectionPrefs = app.getSharedPreferences("folder_sections", android.content.Context.MODE_PRIVATE)
    var folderSections by mutableStateOf(FolderSections.parse(sectionPrefs.getString("order", null)))
        private set
    fun updateFolderSections(sections: List<Int>) {
        if (sections.isEmpty()) return
        val current = folderSections.getOrNull(foldersTab)
        folderSections = sections
        sectionPrefs.edit().putString("order", sections.joinToString(",")).apply()
        // Stay on the same tab if it is still shown.
        foldersTab = sections.indexOf(current).takeIf { it >= 0 } ?: 0
    }

    /** The open Folders page (an index into [folderSections]); starts on Virtual folders when it is shown. */
    var foldersTab by mutableIntStateOf(folderSections.indexOf(1).takeIf { it >= 0 } ?: 0)

    /** Page state kept while the app is open (open Settings sections, scroll positions). */
    val ui = UiSession()
    val matchFolderFilter = MutableStateFlow<MatchFolderEntity?>(null)
    val matchFolderQuery = MutableStateFlow("")
    private val folderQueryFlow = MutableStateFlow("")
    private val originalQueryFlow = MutableStateFlow("")
    private val originalLocation = MutableStateFlow(settings.rootPath.trim('/'))
    private val originalRootStore = OriginalRootStore(app)
    private val originalRootsRevision = MutableStateFlow(0)

    /** The drive folders you added to Original folders: the only ones that section lists at its top. */
    val originalRoots: StateFlow<List<String>> = combine(namespace, originalRootsRevision, services.folderListsMoved) { key, _, _ ->
        originalRootStore.load(key)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, originalRootStore.load(namespace.value))
    private fun connectionKey(s: SmbSettings) =
        s.host.trim().lowercase(java.util.Locale.ROOT) + "/" + s.share.trim().lowercase(java.util.Locale.ROOT)

    private fun <T> Flow<T>.state(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    // Grid preset preferences are independent for each library tab.
    private val layoutPrefs = app.getSharedPreferences("library_layout", Application.MODE_PRIVATE)
    /** The floating bottom toolbar is the only navigation (4 Nov 2026): no sidebar, no plain bottom bar. */
    val navigationPosition: String get() = "FLOATING"
    private val isTablet = app.resources.configuration.smallestScreenWidthDp >= 600
    private val allowedGridPresets = LibraryLayout.presets.toSet()
    private fun restoredGrid(key: String, default: String): String =
        LibraryLayout.normalize(layoutPrefs.getString(key, default), default)

    // Columns are set in Settings > App layout, separately for portrait and landscape. The first time, both start
    // from the single size used before (which pinching used to change).
    var videoGridPortrait by mutableStateOf(restoredGrid("video_grid_portrait", restoredGrid("video_grid_preset", if (isTablet) "4" else "2")))
        private set
    var videoGridLandscape by mutableStateOf(restoredGrid("video_grid_landscape", if (isTablet) "5" else "4"))
        private set
    var folderGridPortrait by mutableStateOf(restoredGrid("folder_grid_portrait", restoredGrid("folder_grid_preset", if (isTablet) "3" else "2")))
        private set
    var folderGridLandscape by mutableStateOf(restoredGrid("folder_grid_landscape", if (isTablet) "5" else "4"))
        private set

    /** The column choice for folder or video pages in the current orientation. */
    fun gridPreset(folders: Boolean, landscape: Boolean): String = when {
        folders && landscape -> folderGridLandscape
        folders -> folderGridPortrait
        landscape -> videoGridLandscape
        else -> videoGridPortrait
    }

    var videoListMode by mutableStateOf(layoutPrefs.getBoolean("video_list", false))
        private set
    var folderListMode by mutableStateOf(layoutPrefs.getBoolean("folder_list", false))
        private set
    var videoSort by mutableStateOf(
        VideoSort.entries.firstOrNull {
            it.name == layoutPrefs.getString("video_sort", "NAME")
        } ?: VideoSort.NAME,
    )
        private set
    var sortDescending by mutableStateOf(layoutPrefs.getBoolean("sort_descending", false))
        private set

    var folderSort by mutableStateOf(layoutPrefs.getString("folder_sort", "NAME") ?: "NAME")
        private set
    var folderSortDescending by mutableStateOf(layoutPrefs.getBoolean("folder_sort_descending", false))
        private set

    private val sortChoice = MutableStateFlow(videoSort.name to sortDescending)
    private val folderSortChoice = MutableStateFlow(folderSort to folderSortDescending)
    fun selectFolderSort(sort: String) {
        folderSortDescending = if (folderSort == sort) !folderSortDescending else false
        folderSort = sort
        folderSortChoice.value = folderSort to folderSortDescending
        layoutPrefs
            .edit()
            .putString("folder_sort", sort)
            .putBoolean("folder_sort_descending", folderSortDescending)
            .apply()
    }

    fun toggleVideoLayout() {
        videoListMode = !videoListMode
        layoutPrefs.edit().putBoolean("video_list", videoListMode).apply()
    }

    // ---- File Explorer layout ----
    /** NAME, DATE, SIZE or TYPE. Folders are always listed before files. */
    var explorerSort by mutableStateOf(layoutPrefs.getString("explorer_sort", "NAME") ?: "NAME")
        private set
    var explorerSortDescending by mutableStateOf(layoutPrefs.getBoolean("explorer_sort_descending", false))
        private set
    var explorerGridMode by mutableStateOf(layoutPrefs.getBoolean("explorer_grid", false))
        private set

    /** Choosing the current sort again flips its direction, like the other library sorts. */
    fun selectExplorerSort(sort: String) {
        explorerSortDescending = if (explorerSort == sort) !explorerSortDescending else false
        explorerSort = sort
        layoutPrefs.edit()
            .putString("explorer_sort", sort)
            .putBoolean("explorer_sort_descending", explorerSortDescending)
            .apply()
    }

    // ---- Card shape per page ----
    private val pageShapes = PageShapeStore(app)

    /** True when the cards on [page] are taller (3:4) instead of landscape. Separate for each server. */
    fun isTallPage(page: String): Boolean = pageShapes.isTall(namespace.value + "|" + page)

    fun setTallPage(page: String, tall: Boolean) = pageShapes.setTall(namespace.value + "|" + page, tall)

    fun toggleExplorerLayout() {
        explorerGridMode = !explorerGridMode
        layoutPrefs.edit().putBoolean("explorer_grid", explorerGridMode).apply()
    }

    /** Indexed library rows (with thumbnails) for the given share-relative paths. */
    suspend fun indexedVideos(paths: List<String>): Map<String, VideoEntity> = withContext(Dispatchers.IO) {
        paths.distinct().chunked(500).flatMap { dao.videosByPaths(it) }.associateBy { it.relativePath }
    }

    fun toggleFolderLayout() {
        folderListMode = !folderListMode
        layoutPrefs.edit().putBoolean("folder_list", folderListMode).apply()
    }

    fun selectVideoSort(sort: VideoSort) {
        sortDescending = if (sort == videoSort) !sortDescending else false
        videoSort = sort
        sortChoice.value = videoSort.name to sortDescending
        layoutPrefs
            .edit()
            .putString("video_sort", sort.name)
            .putBoolean("sort_descending", sortDescending)
            .apply()
    }

    fun updateGridPreset(folders: Boolean, landscape: Boolean, preset: String) {
        if (preset !in allowedGridPresets) return
        when {
            folders && landscape -> folderGridLandscape = preset
            folders -> folderGridPortrait = preset
            landscape -> videoGridLandscape = preset
            else -> videoGridPortrait = preset
        }
        val key = (if (folders) "folder" else "video") + "_grid_" + (if (landscape) "landscape" else "portrait")
        layoutPrefs.edit().putString(key, preset).apply()
    }

    fun chooseFolderListMode(list: Boolean) {
        if (folderListMode != list) toggleFolderLayout()
    }

    fun chooseVideoListMode(list: Boolean) {
        if (videoListMode != list) toggleVideoLayout()
    }

    // ---- library ----

    val query = MutableStateFlow("")
    val groupFilter = MutableStateFlow<String?>(null)

    private var folderSearchValue by mutableStateOf("")
    var folderSearch: String
        get() = folderSearchValue
        set(value) {
            folderSearchValue = value
            folderQueryFlow.value = value
        }

    /** Saved grid scroll (index, offset) per original-folder path; survives leaving the screen. */
    val originalScroll = HashMap<String, Pair<Int, Int>>()
    private var originalPathValue by mutableStateOf(settings.rootPath.trim('/'))
    var originalPath: String
        get() = originalPathValue
        set(value) {
            originalPathValue = value
            originalLocation.value = value
        }
    private var originalQueryValue by mutableStateOf("")
    var originalQuery: String
        get() = originalQueryValue
        set(value) {
            originalQueryValue = value
            originalQueryFlow.value = value
        }

    private val videoScope = combine(query.debounce(200), groupFilter, sortChoice, namespace, matchFolderFilter) { q, g, sort, key, rule ->
        LibraryScope(key, q, g, sort = sort.first, descending = sort.second, match = rule?.takeIf { it.sourcePath == null }?.term, sourcePath = rule?.sourcePath, includeSubfolders = rule?.includeSubfolders ?: true)
    }
    private val folderScope = combine(folderQueryFlow.debounce(200), sortChoice, namespace) { q, sort, key ->
        LibraryScope(key, q, groupMatches = true, sort = sort.first, descending = sort.second)
    }
    /** What the Original folders page shows: the added folders at its top, the real drive folders inside them. */
    private data class OriginalPage(val dir: String, val query: String, val atTop: Boolean, val roots: List<String>, val key: String, val sort: String, val descending: Boolean)
    private val originalPage = combine(originalLocation, originalQueryFlow.debounce(200), sortChoice, namespace, originalRoots) { dir, q, sort, key, roots ->
        OriginalPage(dir, q, dir == settings.rootPath.trim('/'), roots, key, sort.first, sort.second)
    }

    /** The videos listed on an Original folders page: none at the top (only the added folders), unless searching them. */
    private fun originalVideoScope(p: OriginalPage): LibraryScope = if (p.atTop) {
        LibraryScope(p.key, p.query, members = FolderMembers(if (p.query.isBlank()) emptyList() else p.roots, emptyList()), pathMatches = true, sort = p.sort, descending = p.descending)
    } else {
        LibraryScope(p.key, p.query, directory = p.dir, subtree = p.query.isNotBlank(), pathMatches = true, sort = p.sort, descending = p.descending)
    }

    /** Everything under the page: all added folders at the top, the folder and its sub-folders inside one. */
    private fun originalTotalScope(p: OriginalPage): LibraryScope = if (p.atTop) {
        LibraryScope(p.key, p.query, members = FolderMembers(p.roots, emptyList()), pathMatches = true)
    } else {
        LibraryScope(p.key, p.query, directory = p.dir, subtree = true, pathMatches = true)
    }
    private fun pages(scopes: Flow<LibraryScope>) = scopes
        .flatMapLatest { scope ->
            Pager(LIBRARY_PAGING, pagingSourceFactory = {
                stateDao.pages(LibraryQueries.videos(scope))
            }).flow
        }.cachedIn(viewModelScope)
    val videoPages = pages(videoScope)
    val folderPages = pages(folderScope)
    val videoResultsCount = videoScope.flatMapLatest { stateDao.count(LibraryQueries.count(it)) }.state(0)
    val folderResultsCount = folderScope.flatMapLatest { stateDao.count(LibraryQueries.count(it)) }.state(0)
    val groups = combine(folderScope, folderSortChoice) { scope, sort -> LibraryQueries.groups(scope, sort.first, sort.second) }
        .flatMapLatest { stateDao.folders(it) }
        .state(emptyList())
    val matchingFolders = combine(
        namespace,
        matchFolderQuery.debounce(200),
    ) { key, q -> LibraryQueries.matchingFolders(key, q) }
        .flatMapLatest {
            stateDao.matchingFolders(it)
        }.state(emptyList())

    /** The drive's folders: from the drive, or from the saved library while the drive can't be reached. */
    private val drive = com.deepak.videolibrary.data.DriveListing({ settingsStore.toProfile(settings) }, ::driveReachable) {
        com.deepak.videolibrary.data.SavedFolders(dao.allStamps(), services.db.serverArtDao().folderPaths().map { it.appPath })
    }

    /** For the "choose from the drive" windows: the list just read is the saved library's, with folders and videos only. */
    val driveListSaved: StateFlow<Boolean> get() = drive.fromSaved
    private val folderCollections = FolderCollectionRepository(services.db, drive) { settingsStore.toProfile(settings) }
    suspend fun folderChoices(path: String) = folderCollections.children(path)
    suspend fun descendantFolders(path: String) = folderCollections.descendants(path)
    fun addSourceFolders(paths: Set<String>, recursive: Boolean, onSaved: () -> Unit) {
        organizerError = null
        viewModelScope.launch {
            try {
                services.folders.change { folderCollections.add(paths,recursive,namespace.value) }
                onSaved(); refreshAfterChange()
            } catch(e: CancellationException) { throw e }
            catch(_: Exception) { organizerError = "Could not add folders. Check the connection and try again." }
        }
    }
    fun createMatchingFolder(name: String) = organize {
        val clean =
            cleanFolderName(name) ?: return@organize
        services.folders.change {
            requireNewMatchName(clean)
            stateDao.createMatch(MatchFolderEntity(connectionKey = namespace.value, name = clean, term = clean))
        }
        restoreSavedMatchCovers()
    }

    /** Two folders of one name can come from two devices (Phase 6C); here a person makes no second one. */
    private suspend fun requireNewMatchName(name: String) =
        check(!stateDao.matchNameExists(namespace.value, name)) { "There is already a Custom folder with this name." }
    fun renameMatchingFolder(folder: MatchFolderEntity, name: String) = organize {
        val clean =
            cleanFolderName(name) ?: return@organize
        if (clean == folder.name) return@organize
        services.folders.change {
            requireNewMatchName(clean)
            stateDao.renameMatch(folder.id, clean)
        }
        queueNameMove(com.deepak.videolibrary.artwork.ArtworkKeys.matchFolder(folder.id), clean)
        coverRevision++
    }
    fun deleteMatchingFolder(folder: MatchFolderEntity) = organize {
        services.folders.change { stateDao.deleteMatch(folder.id) }
        keepCover(com.deepak.videolibrary.artwork.ArtworkKeys.matchFolder(folder.id), savedCoverKey("match", folder.name))
    }
    fun hideMatchingFolder(
        folder: MatchFolderEntity,
    ) {
        tellIfLost(services.folders.later { services.folders.change { stateDao.hide(HiddenItem(namespace.value, "MATCH", folder.id.toString(), folder.name)) } })
    }
    fun stageMatchingFolder(folder: MatchFolderEntity, cut: Boolean) {
        viewModelScope.launch {
            val rows =
                withContext(
                    Dispatchers.IO,
                ) { stateDao.videoList(LibraryQueries.videos(LibraryScope(namespace.value, match = folder.takeIf { it.sourcePath == null }?.term, sourcePath = folder.sourcePath, includeSubfolders = folder.includeSubfolders))) }
            clipboardBatch = rows.map { Triple(it.relativePath, false, cut) }
            explorerClipboard = clipboardBatch.firstOrNull()
            notice = "${rows.size} matching videos ready to ${if (cut) "move" else "copy"}."
        }
    }
    fun mergeMatchingFolder(folder: MatchFolderEntity, targetName: String) = organize {
        val target = cleanFolderName(targetName) ?: return@organize
        val rows = stateDao.videoList(LibraryQueries.videos(LibraryScope(namespace.value, match = folder.takeIf { it.sourcePath == null }?.term, sourcePath = folder.sourcePath, includeSubfolders = folder.includeSubfolders)))
        services.folders.change {
            dao.createFolder(CustomFolderEntity(target))
            services.folders.file(rows.map { it.relativePath }, target)
        }
    }
    suspend fun matchingCover(folder: MatchFolderEntity, key: String): File? = artwork.cover("match:${folder.id}",key,
        LibraryScope(namespace.value,match=folder.takeIf { it.sourcePath == null }?.term,sourcePath=folder.sourcePath,includeSubfolders=folder.includeSubfolders))
    val originalListing = originalPage.flatMapLatest { p ->
        val directories = when {
            // The top lists exactly the folders you added (searching looks inside them).
            p.atTop && p.query.isBlank() -> LibraryQueries.roots(LibraryScope(p.key), p.roots)
            p.atTop -> LibraryQueries.allDirectories(originalTotalScope(p))
            // Inside an added folder: its real sub-folders, named as on the drive.
            else -> LibraryQueries.directories(originalVideoScope(p))
        }
        combine(stateDao.directories(directories), stateDao.count(LibraryQueries.count(originalVideoScope(p))), stateDao.count(LibraryQueries.count(originalTotalScope(p)))) { rows, direct, total ->
            OriginalListing(p.dir, p.query,
                rows.sortedWith(compareBy<DirectorySummary> { originalDisplayName(it.path).lowercase(java.util.Locale.ROOT) }.thenBy { it.path }), direct, total, true)
        }
    }.state(OriginalListing())
    fun originalPagesFor(path: String, text: String, roots: List<String>): Flow<androidx.paging.PagingData<VideoEntity>> {
        val page = OriginalPage(path, text, path == settings.rootPath.trim('/'), roots, namespace.value, videoSort.name, sortDescending)
        val scope = originalVideoScope(page)
        return Pager(LIBRARY_PAGING,pagingSourceFactory={stateDao.pages(LibraryQueries.videos(scope))}).flow
    }

    /** Whether [path] can be shown in Original folders: the top, or a folder inside one you added. */
    fun originalPathAllowed(path: String, roots: List<String> = originalRoots.value): Boolean {
        val top = settings.rootPath.trim('/')
        return path == top || roots.any { isWithinFolder(path, it) }
    }

    /** One level up from [path]: an added folder goes back to the top, a sub-folder to its parent. */
    fun originalParent(path: String): String {
        val top = settings.rootPath.trim('/')
        if (path in originalRoots.value) return top
        val parent = path.substringBeforeLast('/', "")
        return parent.takeIf { originalPathAllowed(it) } ?: top
    }

    /** Sets the drive folders listed in Original folders. Folders not scanned yet are scanned in the background. */
    fun setOriginalRoots(paths: Collection<String>) {
        val clean = OriginalRootStore.normalize(paths)
        if (paths.map { it.trim('/') }.filter { it.isNotEmpty() }.distinct().size > OriginalRootStore.MAX_ROOTS) {
            notice = "Original folders can list up to ${OriginalRootStore.MAX_ROOTS} drive folders; the rest were left out."
        }
        originalRootStore.save(namespace.value, clean)
        originalRootsRevision.value++
        coverRevision++
        scanMembersIfNeeded(FolderMembers(clean, emptyList()))
        viewModelScope.launch(Dispatchers.IO) { com.deepak.videolibrary.metadata.MissingArtworkLookup.start(getApplication(), services, recheck = false) }
    }

    /** Folders whose movie was not certain, waiting for you to choose one or reject them. */
    val movieReview: StateFlow<List<com.deepak.videolibrary.artwork.MovieReviewItem>> = services.moviePosters.reviewQueue

    /** Uses [movie]'s poster for the folder and removes it from the review list. */
    suspend fun chooseMovie(identity: String, movie: com.deepak.videolibrary.artwork.online.MovieCandidate): Boolean {
        val url = movie.posterUrl ?: return false
        return try {
            withContext(Dispatchers.IO) {
                val image = com.deepak.videolibrary.artwork.online.ArtworkHttp.downloadImage(url, 1000)
                try { services.moviePosters.save(identity, image, movie.id, movie.title) } finally { image.recycle() }
            }
            artwork.refresh()
            true
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /**
     * The Videos banner's videos (owner, 2026-12-15): from the ticked drive [folders], each with every folder beneath
     * it ("it should able to work with all subfolders"), the newest first, or a mix that holds for the day.
     */
    internal suspend fun bannerVideos(folders: Set<String>, shuffle: Boolean, seed: Long, skip: Int = 0): List<VideoEntity> = withContext(Dispatchers.IO) {
        if (folders.isEmpty()) return@withContext emptyList()
        val scope = com.deepak.videolibrary.data.LibraryScope(
            namespace.value,
            members = com.deepak.videolibrary.data.FolderMembers(folders.map { it.trim('/') }, emptyList()),
        )
        services.db.libraryState().videoList(com.deepak.videolibrary.data.LibraryQueries.featured(scope, seed.takeIf { shuffle }, BANNER_LIMIT, skip))
    }

    /** What the banner says about [video]: its matched scene's title, year and studio, else its file name as a title. */
    internal suspend fun bannerInfo(video: VideoEntity): BannerInfo = withContext(Dispatchers.IO) {
        // A match that cannot be read (a damaged entry) is no match: the file's own name is the title then.
        val scene = try {
            services.sceneMetadataStore.get(video.relativePath)?.takeIf { it.status == "CONFIRMED" }?.result
                ?.let { org.json.JSONObject(it).optJSONObject("scene") }
        } catch (_: org.json.JSONException) {
            null
        }
        fun known(text: String?) = text?.takeIf { it.isNotBlank() && it != "null" }
        BannerInfo(
            title = known(scene?.optString("title")) ?: bannerTitleOf(video.name),
            year = known(scene?.optString("date"))?.takeIf { it.length >= 4 }?.take(4),
            studio = known(scene?.optJSONObject("studio")?.optString("name")),
        )
    }

    /** A video from an Original folder (or below it), to play from the review list. */
    suspend fun firstVideoIn(path: String): VideoEntity? = withContext(Dispatchers.IO) {
        val state = services.db.libraryState()
        state.videoList(com.deepak.videolibrary.data.LibraryQueries.videos(com.deepak.videolibrary.data.LibraryScope(namespace.value, directory = path, subtree = false)))
            .firstOrNull()
            ?: state.videoList(com.deepak.videolibrary.data.LibraryQueries.videos(com.deepak.videolibrary.data.LibraryScope(namespace.value, directory = path, subtree = true))).firstOrNull()
    }

    fun rejectMovie(identity: String) {
        services.moviePosters.reject(identity)
    }

    /**
     * Looks up pictures for an Original folder and everything below it (its sub folders too): movie posters, or scenes.
     * The preferred provider is asked first, then the other; folder names first, then file names. Matches that are
     * not certain wait in the review list, and the review pop-up appears when the lookup has finished.
     */
    fun fetchOriginalFolderArtwork(path: String, scenes: Boolean) {
        services.server?.let { server ->
            viewModelScope.launch(Dispatchers.IO) { notice = fetchOnServer(server, path, scenes) }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val options = services.sceneMetadataPreferences.settings.value
            val hasKey = options.sceneProviders().any { services.providerKeys.get(it) != null }
            val name = path.substringAfterLast('/')
            notice = when {
                !options.enabled || !options.allowedOnlineLookup ->
                    "Online lookups are off. Turn them on in Settings > Online matching first."
                !hasKey -> "Add your ThePornDB key in Settings > Online matching first."
                else -> {
                    val context = getApplication<android.app.Application>()
                    com.deepak.videolibrary.artwork.MoviePosterWorker.enqueue(
                        context, services.libraryId, scope = path, force = true,
                        kind = if (scenes) com.deepak.videolibrary.artwork.MoviePosterWorker.KIND_SCENE else com.deepak.videolibrary.artwork.MoviePosterWorker.KIND_MOVIE,
                    )
                    if (scenes) com.deepak.videolibrary.metadata.SceneMetadataWorker.enqueueFolder(context, services.libraryId, path)
                    "Looking up ${if (scenes) "scenes" else "posters"} for $name and its sub folders. Anything unclear is listed for review when it finishes."
                }
            }
        }
    }

    /** "Fetch posters" / "Fetch scenes" while attached: the server looks them up, with its own keys (Phase 3B, D-110). */
    private suspend fun fetchOnServer(server: com.deepak.videolibrary.server.ServerServices, path: String, scenes: Boolean): String {
        val saved = server.savedServerSettings()
        val name = path.substringAfterLast('/')
        return when {
            saved != null && !saved.settings.matchOnline ->
                "Online lookups are off. Turn them on in Settings > Online matching first."
            saved != null && !com.deepak.videolibrary.server.serverHasLookupKey(saved.keys) ->
                "Add your ThePornDB key in Settings > Online matching first."
            else -> {
                val folderId = services.db.serverArtDao().folderIdOf(path)
                    ?: return "SkyWing Server does not have this folder yet. Try again after the next sync."
                val result = server.admin.fetchFolder(folderId, scenes)
                com.deepak.videolibrary.server.adminProblem(result)
                    ?: "Looking up ${if (scenes) "scenes" else "posters"} for $name and its sub folders. Anything unclear is listed for review when it finishes."
            }
        }
    }

    fun sceneLookupAllowed(): Boolean = services.sceneMetadataPreferences.settings.value.allowedOnlineLookup

    private fun sceneImageOptions(provider: String, scene: org.json.JSONObject, videoName: String, maxImages: Int): List<SceneCoverOption> {
        val images = scene.optJSONArray("images")
        val urls = (0 until (images?.length() ?: 0)).mapNotNull { i ->
            images?.optJSONObject(i)?.optString("url")?.takeIf { com.deepak.videolibrary.artwork.online.ImageUrlPolicy.isAllowed(it) }
        }.distinct().take(maxImages)
        val name = if (provider == com.deepak.videolibrary.metadata.SceneMetadataSettings.TPDB) "ThePornDB" else "StashDB"
        val title = scene.optString("title").ifBlank { videoName }
        return urls.map { SceneCoverOption(title = title, videoName = videoName, providerName = name, imageUrl = it, localFile = null) }
    }

    /** Scenes found earlier for this item that were not clear enough to apply, as pictures to choose from. */
    internal suspend fun sceneCoverSuggestions(key: String, video: VideoEntity?): List<SceneCoverOption> {
        val videos = if (video != null) listOf(video) else videosForCoverKey(key)
        services.server?.let { server ->
            // While attached, the server's scene suggestions for each film (Phase 3B, D-110).
            return videos.take(100).flatMap { item ->
                item.serverId?.let { server.search.sceneSuggestions(com.deepak.videolibrary.server.ServerOwner("item", it), item.name) }.orEmpty()
            }.take(45)
        }
        return withContext(Dispatchers.IO) {
            videos.take(100).flatMap { item ->
                val record = services.sceneMetadataStore.get(item.relativePath)
                if (record?.status != "REVIEW") return@flatMap emptyList()
                val list = runCatching { org.json.JSONArray(record.suggestions ?: "") }.getOrNull() ?: return@flatMap emptyList()
                (0 until list.length()).flatMap { i ->
                    val entry = list.optJSONObject(i) ?: return@flatMap emptyList()
                    val scene = entry.optJSONObject("scene") ?: return@flatMap emptyList()
                    sceneImageOptions(entry.optString("provider"), scene, item.name, 2)
                }
            }.take(30)
        }
    }

    /** Scenes matching [text] from every provider you have a key for, as pictures to choose from. */
    internal suspend fun searchSceneCovers(text: String, allowOnce: Boolean = false): List<SceneCoverOption> {
        // While attached, SkyWing Server searches with its own keys (Phase 3B, D-110).
        services.server?.let { return it.search.scenes(text, allowOnce) }
        if (!com.deepak.videolibrary.artwork.online.NetworkPolicy.allowed(getApplication(), artworkSettings.value)) {
            throw com.deepak.videolibrary.artwork.online.ProviderException(com.deepak.videolibrary.artwork.online.ProviderFailure.BLOCKED_BY_SETTINGS)
        }
        val providers = services.sceneMetadataPreferences.settings.value.sceneProviders().filter { services.providerKeys.get(it) != null }
        if (providers.isEmpty()) {
            throw com.deepak.videolibrary.artwork.online.ProviderException(com.deepak.videolibrary.artwork.online.ProviderFailure.NO_KEY)
        }
        return withContext(Dispatchers.IO) {
            val client = com.deepak.videolibrary.metadata.SceneMetadataClient(services.providerKeys)
            var failure: com.deepak.videolibrary.artwork.online.ProviderException? = null
            val found = providers.flatMap { provider ->
                try {
                    client.search(provider, text).flatMap { sceneImageOptions(it.provider, it.scene, text, 2) }
                } catch (e: com.deepak.videolibrary.artwork.online.ProviderException) {
                    failure = failure ?: e
                    emptyList()
                }
            }
            if (found.isEmpty() && failure != null) throw failure!!
            found.take(30)
        }
    }

    /** ThePornDB movies matching [text], for choosing a full movie poster by hand. */
    suspend fun searchMovies(text: String, allowOnce: Boolean = false): List<com.deepak.videolibrary.artwork.online.MovieCandidate> {
        services.server?.let { return it.search.movies(text, allowOnce) }
        if (!com.deepak.videolibrary.artwork.online.NetworkPolicy.allowed(getApplication(), artworkSettings.value)) {
            throw com.deepak.videolibrary.artwork.online.ProviderException(com.deepak.videolibrary.artwork.online.ProviderFailure.BLOCKED_BY_SETTINGS)
        }
        val key = services.providerKeys.get(com.deepak.videolibrary.artwork.ProviderIds.TPDB)
            ?: throw com.deepak.videolibrary.artwork.online.ProviderException(com.deepak.videolibrary.artwork.online.ProviderFailure.NO_KEY)
        return withContext(Dispatchers.IO) {
            val byTitle = com.deepak.videolibrary.artwork.online.TpdbMovies.search(key, text, byFileName = false)
            byTitle.ifEmpty { com.deepak.videolibrary.artwork.online.TpdbMovies.search(key, text, byFileName = true) }
        }
    }

    /** Takes folders out of Original folders. Nothing on the drive changes. */
    /** Takes one added folder out of Original folders; the drive is not touched. */
    fun takeOutOriginalFolder(path: String) {
        removeOriginalRoots(listOf(path))
        notice = "Removed from Original folders. Your drive is unchanged; add it again any time with Add folders."
    }

    fun removeOriginalRoots(paths: Collection<String>) {
        val drop = paths.map { it.trim('/') }.toSet()
        setOriginalRoots(originalRootStore.load(namespace.value).filterNot { it in drop })
        if (originalLocation.value.let { here -> drop.any { isWithinFolder(here, it) } }) originalPath = settings.rootPath.trim('/')
    }
    val continuing = namespace.flatMapLatest { stateDao.continuing(LibraryQueries.continuing(it)) }.state(emptyList())
    val hiddenItems = namespace.flatMapLatest { stateDao.hiddenItems(it) }.state(emptyList())

    /**
     * What Settings' Hidden list and its count show (D-134): on an attached library, a hide whose film or folder the
     * library has lost where the server looks is left out, as Unhide can't reach it. The filters keep [hiddenItems].
     */
    val hiddenList = combine(namespace.flatMapLatest { stateDao.hiddenPresence(it) }, services.serverChanges) { rows, server -> rows to server }
        .mapLatest { (rows, server) ->
            val scope = server?.currentScope()
            com.deepak.videolibrary.server.hiddenListShown(rows, attached = server != null) { path -> scope?.sharePathOf(path) != null }
        }
        .state(emptyList())
    val videoCount = dao.observeVideoCount().state(0)

    fun progressFlow(path: String) = stateDao.observeProgress(namespace.value, path)
    suspend fun resumeFor(path: String): PlaybackStateEntity? {
        storageReady.first { it }
        return placePath(path)?.let { stateDao.progress(namespace.value, it) }
    }
    fun saveProgress(path: String, position: Long, duration: Long) {
        val key = namespace.value
        val place = com.deepak.videolibrary.player.PlaybackPolicy.resumePosition(position, duration)
        if (keepOnServer { progress -> placePath(path)?.let { progress.writer.save(it, place, duration) } } != null) return
        if (path.startsWith(PHONE_URI_PREFIX)) return // Files on this phone are not part of the SMB library state.
        viewModelScope.launch(Dispatchers.IO) {
            storageReady.first { it }
            stateDao.saveProgress(key, path, place, duration)
        }
    }

    /** For one visit to a player: which of its reports is a new place (Phase 4B). Without a server every one is, as before. */
    fun newPlaceKeeper() = com.deepak.videolibrary.player.PlaceKeeper(strict = services.server != null)

    /**
     * The library's path that holds the place of [path]: itself, or for a file on this phone the film it was downloaded
     * from, while attached, so a film watched on a plane goes on at home. Null: no place is kept, as for the phone's own files.
     */
    suspend fun placePath(path: String): String? {
        if (!path.startsWith(PHONE_URI_PREFIX)) return path
        if (services.server == null) return null
        return withContext(Dispatchers.IO) {
            val size = phoneFileSize(path) ?: return@withContext null
            com.deepak.videolibrary.downloads.DownloadStore.dao(getApplication())
                .sourceOf(services.libraryId, path.substringAfterLast('/'), size)
                ?.takeIf { dao.findVideo(it) != null }
        }
    }

    private fun phoneFileSize(path: String): Long? = try {
        getApplication<Application>().contentResolver
            .query(android.net.Uri.parse(path), arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)
            ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
    } catch (e: RuntimeException) {
        null // The file is gone, or Android no longer lets the app see it: then it has no place here.
    }

    /** Where [video] starts: attached, after a look for a newer place from another device (for a moment at most). */
    suspend fun placeBeforePlay(video: VideoEntity): PlaybackStateEntity? {
        val path = placePath(video.relativePath) ?: return null
        services.server?.let { server -> dao.findVideo(path)?.serverId?.let { server.progress.look(it) } }
        return resumeFor(path)
    }

    /**
     * A player says the film [path] is at [position]: kept when [keeper] calls it a new place. Attached, it also goes to
     * the server: within the next half minute, or now with [atOnce], new or not, as the last save may wait still.
     */
    fun keepPlace(keeper: com.deepak.videolibrary.player.PlaceKeeper, path: String, position: Long, duration: Long, atOnce: Boolean) {
        val moved = keeper.offer(path, position)
        if (services.server == null) {
            if (moved) saveProgress(path, position, duration)
            return
        }
        val place = com.deepak.videolibrary.player.PlaybackPolicy.resumePosition(position, duration)
        if (!moved && !atOnce) return
        keepOnServer { progress ->
            if (moved) placePath(path)?.let { progress.writer.save(it, place, duration) }
            if (atOnce) progress.sender.atOnce() else progress.sender.saved()
        }
    }

    /** The player has closed, after its last [keepPlace]: the sync job runs too, in case the app is swiped away now. */
    fun leftPlayer() {
        keepOnServer { ServerSyncWorker.enqueue(getApplication(), services.libraryId) }
    }

    /**
     * Attached: [write] in the server's own scope, as closing the app's window ends this one, and the last save with it
     * (Phase 4B). Null when not attached: then everything is as before.
     */
    private fun keepOnServer(write: suspend (com.deepak.videolibrary.server.ServerProgress) -> Unit): Job? {
        val progress = services.server?.progress ?: return null
        return progress.keep {
            // A view model closed before its first start never says ready; a save must not wait for that for ever.
            kotlinx.coroutines.withTimeoutOrNull(STORAGE_WAIT_MS) { storageReady.first { it } }
            write(progress)
        }
    }

    fun hideContinue(path: String, hidden: Boolean = true) {
        if (path.startsWith(PHONE_URI_PREFIX)) return
        val key = namespace.value
        if (services.server != null) {
            // Opening a film brings it back only with the first save that moved: else it would be back on this device only.
            if (hidden) keepOnServer { it.remove(path) }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            storageReady.first { it }
            stateDao.hideContinue(key, path, hidden)
        }
    }
    fun playFromStart(path: String, onPlay: () -> Unit) {
        viewModelScope.launch {
            val kept = keepOnServer { it.startOver(path) }
            if (kept != null) kept.join() else withContext(Dispatchers.IO) {
                storageReady.first { it }
                stateDao.saveProgress(
                    namespace.value,
                    path,
                    0,
                    stateDao.progress(namespace.value, path)?.durationMs ?: 0,
                )
            }
            onPlay()
        }
    }
    fun clearResume(path: String) {
        if (keepOnServer { it.startOver(path) } != null) return
        viewModelScope.launch(Dispatchers.IO) {
            storageReady.first { it }
            stateDao.saveProgress(namespace.value, path, 0, stateDao.progress(namespace.value, path)?.durationMs ?: 0)
        }
    }
    fun hidePath(path: String, directory: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val server = services.server
            if (server != null) {
                // Attached: the row and the pending write together, then the sync job sends it (D-082).
                if (server.hideWriter.hide(path, directory)) ServerSyncWorker.enqueue(getApplication(), services.libraryId)
            } else {
                stateDao.hide(HiddenItem(namespace.value, if (directory) "DIRECTORY" else "FILE", path, path.substringAfterLast('/')))
            }
            coverRevision++
        }
    }
    fun hideGroup(
        group: String,
    ) {
        val hidden = services.folders.later { services.folders.change { stateDao.hide(HiddenItem(namespace.value, "GROUP", group, group)) } }
        viewModelScope.launch {
            saved(hidden)
            coverRevision++
        }
    }
    fun unhide(item: HiddenItem) {
        // A whole group or a Custom folder can be shown again here, too: that goes with the folders (Phase 6C).
        showAgain(services.server) { server ->
            if (server != null) server.hideWriter.unhide(item) else false.also { stateDao.unhide(item) }
        }
    }
    fun unhideAll() {
        showAgain(services.server) { server ->
            if (server != null) server.hideWriter.unhideAll() > 0 else false.also { stateDao.unhideAll(namespace.value) }
        }
    }

    /** Runs [show] as one change; when it gives true, a film's or drive folder's hide waits for the server now. */
    private fun showAgain(server: com.deepak.videolibrary.server.ServerServices?, show: suspend (com.deepak.videolibrary.server.ServerServices?) -> Boolean) {
        val shown = services.folders.later { services.folders.change { show(server) } }
        viewModelScope.launch {
            if (saved(shown) == true) ServerSyncWorker.enqueue(getApplication(), services.libraryId)
            coverRevision++
        }
    }
    private fun selectedScope(mode: String): LibraryScope = when {
        mode.startsWith("own:") -> ownFolders.value.firstOrNull { it.id == mode.removePrefix("own:") }?.let(::ownFolderScope)
            ?: LibraryScope(namespace.value, members = FolderMembers(emptyList(), emptyList()))
        else -> selectedScopeFor(mode)
    }
    private fun selectedScopeFor(mode: String): LibraryScope = when (mode) {
        "folders" -> LibraryScope(namespace.value, folderSearch, groupMatches = true, sort = videoSort.name, descending = sortDescending)
        "originals" -> if (originalPath == settings.rootPath.trim('/')) {
            // Play all at the top plays the folders you added, not the whole drive.
            LibraryScope(
                namespace.value,
                originalQuery,
                members = FolderMembers(originalRootStore.load(namespace.value), emptyList()),
                pathMatches = true,
                sort = videoSort.name,
                descending = sortDescending,
            )
        } else LibraryScope(
            namespace.value,
            originalQuery,
            directory = originalPath,
            subtree = true,
            pathMatches = true,
            sort = videoSort.name,
            descending = sortDescending,
        )
        else -> LibraryScope(
            namespace.value,
            query.value,
            groupFilter.value,
            sort = videoSort.name,
            descending = sortDescending,
            match = matchFolderFilter.value?.takeIf { it.sourcePath == null }?.term,
            sourcePath = matchFolderFilter.value?.sourcePath,
            includeSubfolders = matchFolderFilter.value?.includeSubfolders ?: true,
        )
    }
    private val playbackQueue = com.deepak.videolibrary.player.LibraryPlaybackQueue(stateDao)
    var playbackHasMore by mutableStateOf(false)
        private set
    private var queueLoading = false
    private var queueJob: Job? = null
    private var queueSerial = 0

    /** A film is over and waits for the next ones: what to do when none come. */
    private var whenNoneCome: (() -> Unit)? = null

    /** What was picked under Quality: for every film until the player is closed, then Auto again (D-151). Never saved. */
    var qualityPick: com.deepak.videolibrary.server.QualityPick by mutableStateOf(com.deepak.videolibrary.server.QualityPick.Auto)
    fun resetPlaybackQueue() {
        qualityPick = com.deepak.videolibrary.server.QualityPick.Auto
        queueSerial++
        queueJob?.cancel(); queueJob=null; queueLoading=false; whenNoneCome=null
        playbackQueue.reset(); playbackHasMore=false
    }
    fun playLibrary(mode: String, start: VideoEntity? = null, onPlay: (VideoEntity, List<VideoEntity>) -> Unit) {
        if(queueLoading)return
        val scope=selectedScope(mode)
        val serial=++queueSerial
        queueLoading=true
        queueJob=viewModelScope.launch {
            try {
                val queue=playbackQueue.begin(scope,start)
                playbackHasMore=playbackQueue.hasMore
                if(queue.isNotEmpty())onPlay(queue.first(),queue) else notice="No visible videos match this search."
            } catch(e:CancellationException){throw e}
            catch(_:Exception){notice="Could not load the playback queue. Try again."}
            finally {if(serial==queueSerial)queueLoading=false}
        }
    }
    /**
     * The films after the last one of the list, for Next and for a list whose last film is over (D-178). [whenNone] is for the
     * second: called when there are no more films, or when they can't be read, but not while they are still being read.
     */
    fun nextPlaybackBatch(whenNone: (() -> Unit)? = null, onPlay: (VideoEntity, List<VideoEntity>) -> Unit) {
        if (whenNone != null) whenNoneCome = whenNone
        if (queueLoading) return
        if (!playbackHasMore) return noneCame()
        val serial=queueSerial
        queueLoading=true
        queueJob=viewModelScope.launch {
            var queue = emptyList<VideoEntity>()
            try {
                queue = playbackQueue.next()
                playbackHasMore=playbackQueue.hasMore
            } catch(e:CancellationException){throw e}
            catch(_:Exception){notice="Could not load the next videos." + if (whenNoneCome == null) " Try Next again." else ""}
            finally {if(serial==queueSerial)queueLoading=false}
            if (queue.isEmpty()) return@launch noneCame()
            whenNoneCome = null
            onPlay(queue.first(), queue)
        }
    }
    private fun noneCame() {
        val then = whenNoneCome
        whenNoneCome = null
        then?.invoke()
    }
    var pasteDestination by mutableStateOf<String?>(null)
    var explorerNavigationRequest by mutableStateOf<String?>(null)
        private set
    fun openFailureFolder(path: String) {
        explorerNavigationRequest = path
    }
    fun consumeExplorerNavigation() {
        explorerNavigationRequest = null
    }
    val failedThumbnails = namespace.flatMapLatest { stateDao.thumbnailFailures(LibraryQueries.thumbnailFailures(it)) }.state(emptyList())

    // Failures the user cleared from the list. Kept per library in preferences (no database change);
    // the videos themselves are untouched and a retried file can fail and show up again.
    private val failureDismissPrefs = app.getSharedPreferences("thumb-failures-dismissed-${services.libraryId}", android.content.Context.MODE_PRIVATE)
    private val dismissedFailures = MutableStateFlow(failureDismissPrefs.getStringSet("paths", emptySet()).orEmpty().toSet())
    val visibleFailedThumbnails = combine(failedThumbnails, dismissedFailures) { failures, dismissed ->
        failures.filter { it.relativePath !in dismissed }
    }.state(emptyList())
    private fun updateDismissedFailures(change: (Set<String>) -> Set<String>) {
        val updated = change(dismissedFailures.value)
        dismissedFailures.value = updated
        failureDismissPrefs.edit().putStringSet("paths", updated).apply()
    }
    /** Hides the given failed thumbnails from the Scan list. Pass every visible path to clear all. */
    fun dismissThumbnailFailures(paths: Collection<String>) = updateDismissedFailures { it + paths }
    fun retryThumbnail(id: Long) {
        failedThumbnails.value.firstOrNull { it.id == id }?.let { video -> updateDismissedFailures { it - video.relativePath } }
        viewModelScope.launch {
            dao.setThumbStatus(id, "PENDING")
            startThumbnails()
        }
    }
    var selectedPaths by mutableStateOf<Set<String>>(emptySet())
        private set
    var selectionScope by mutableStateOf("videos")
        private set
    /** Selected entries that are folders (Files can select folders as well as files). */
    var selectedDirectories by mutableStateOf<Set<String>>(emptySet())
        private set
    fun toggleSelected(path: String, mode: String = "videos", directory: Boolean = false) {
        // Starting to select in another list drops the old selection, so lists never mix.
        if (selectionScope != mode) {
            selectedDirectories = emptySet()
            selectedPaths = emptySet()
        }
        selectionScope = mode
        val removing = path in selectedPaths
        selectedPaths =
            if (removing)selectedPaths - path else selectedPaths + path
        if (directory || removing) selectedDirectories = if (removing) selectedDirectories - path else selectedDirectories + path
    }
    fun clearSelection() {
        selectedPaths = emptySet()
        selectedDirectories = emptySet()
    }
    /** Downloads the selection: folders with everything inside them, files one by one. */
    fun downloadSelected() {
        val dirs = selectedDirectories
        dirs.forEach(::downloadDirectory)
        (selectedPaths - dirs).takeIf { it.isNotEmpty() }?.let(::downloadFiles)
        clearSelection()
    }
    /**
     * File actions (move, copy, rename, delete) run over SMB: while attached to SkyWing Server they show only where SMB
     * reaches the drive, at home or away through the WireGuard tunnel (doc 06 section 8). Always when not attached.
     */
    fun fileActionsShown(): Boolean {
        val server = services.server ?: return true
        return com.deepak.videolibrary.server.fileActionsShown(
            attached = true,
            state = server.hub.state.value,
            tunnelUp = com.deepak.videolibrary.metadata.RemoteAccess.active(getApplication()),
            serverOnly = server.serverOnly,
        )
    }

    /**
     * The same rule for listing the drive's folders. The first check is waited for, and like a play an old "on the
     * server" is checked again, so a list asked for just after leaving home doesn't wait for a drive that can't answer.
     */
    private suspend fun driveReachable(): Boolean {
        services.server?.hub?.beforeListing()
        return fileActionsShown()
    }

    /**
     * [hits] for the player. While the drive can't be reached they are the library's own rows, which the server knows
     * and plays; else the files as listed, which play from the drive.
     */
    suspend fun explorerVideos(hits: List<ExplorerHit>): List<VideoEntity> {
        val rows = if (driveReachable()) emptyMap() else indexedVideos(hits.map { it.path })
        return hits.map { explorerVideo(it, rows) }.distinctBy { it.relativePath }
    }

    /** False, with a notice, when file actions cannot reach the drive now. */
    private fun fileActionsAllowed(): Boolean {
        if (fileActionsShown()) return true
        notice = if (serverOnlyLibrary()) {
            "Moving, copying, renaming and deleting need a drive. This device uses SkyWing Server only."
        } else {
            "Moving, copying, renaming and deleting need the drive: at home, or away with Remote access on."
        }
        return false
    }

    /** Deletes the selected files from the server (queued like other file operations), then ends selection. */
    fun deleteSelected() {
        if (!fileActionsAllowed()) return
        val paths = selectedPaths.toList()
        val dirs = selectedDirectories
        paths.forEach { TransferWorker.enqueue(getApplication(), "DELETE", it, "", it in dirs, namespace.value, services.libraryId) }
        clearSelection()
        notice = "Deleting ${paths.size} ${if (paths.size == 1) "video" else "videos"}."
    }
    /** What Select all takes in Files: every listed folder and video (other files and hidden items are left out). */
    fun explorerSelectable(): List<Pair<String, SmbEntry>> {
        val all = if (explorerQuery.isNotBlank()) {
            explorerHits.map { it.path to it.entry }
        } else {
            explorerEntries.map { listOf(explorerPath, it.name).filter(String::isNotBlank).joinToString("/") to it }
        }
        val hiddenPaths = hiddenItems.value.filter { it.kind == "DIRECTORY" || it.kind == "FILE" }.map { it.target.trim('/') }.toSet()
        return all.filter { (path, entry) ->
            (entry.isDirectory || isPlayable(entry)) &&
                !com.deepak.videolibrary.files.ExplorerHiding.shouldHide(path, entry.name, true, hiddenPaths)
        }
    }
    fun selectAll(mode: String) {
        viewModelScope.launch {
            if (selectionScope != mode) selectedDirectories = emptySet()
            selectionScope = mode
            if (mode == CONTINUE_SCOPE) {
                selectedPaths = continuing.value.map { it.relativePath }.toSet()
                return@launch
            }
            if (mode == "explorer") {
                val listed = explorerSelectable()
                selectedPaths = listed.map { it.first }.toSet()
                selectedDirectories = listed.filter { it.second.isDirectory }.map { it.first }.toSet()
                return@launch
            }
            selectedDirectories = emptySet()
            val scope = selectedScope(mode)
            selectedPaths = withContext(Dispatchers.IO) { stateDao.videoList(LibraryQueries.videos(scope)).map { it.relativePath }.toSet() }
        }
    }
    fun stageSelected(cut: Boolean) {
        clipboardBatch = selectedPaths.map { Triple(it, it in selectedDirectories, cut) }
        explorerClipboard = clipboardBatch.firstOrNull()
        clearSelection()
    }

    // ---- "Merge into…": the selection goes into a Virtual, Custom or Original folder (see MergeWindow) ----

    /** What is ticked, as folders and videos. */
    fun mergeSelection(): FolderMembers = selectionMembers(selectedPaths, selectedDirectories)

    /** Adds the selection to the Virtual folder [id], or files it under [group], a name folder inside it. Nothing moves on the drive. */
    fun mergeIntoVirtual(id: String, group: String? = null) = merge(group) { picked ->
        val set = services.folders.virtualNow().firstOrNull { it.id == id } ?: return@merge null
        val all = set.members() + picked
        if (!fits(set.name, set.members(), all)) return@merge null
        services.folders.changeVirtual { sets -> sets.map { if (it.id == id) it.copy(folders = all.folders, files = all.files) else it } }
        set.name to all
    }

    /**
     * Adds the selection to the Custom folder [id], or files it under [group], a name folder inside it. Those are made
     * of the folder's single videos, so a ticked folder's videos go in one by one there. Nothing moves on the drive.
     */
    fun mergeIntoCustom(id: String, group: String? = null) = merge(group, singles = group != null) { picked ->
        val folder = services.folders.customNow().firstOrNull { it.id == id } ?: return@merge null
        val all = if (group != null) FolderMembers(folder.folders, (folder.files + picked.files).distinct()) else folder.members() + picked
        if (!fits(folder.name, folder.members(), all)) return@merge null
        services.folders.changeCustom { list -> list.map { if (it.id == id) it.copy(folders = all.folders, files = all.files) else it } }
        folder.name to all
    }

    /** Makes a folder in [section] (0 Custom, 1 Virtual), inside [parentId] when given, for the selection; a name already there is that folder. */
    fun mergeIntoNewFolder(section: Int, name: String, parentId: String? = null) {
        val clean = cleanFolderName(name) ?: return run { notice = organizerError }
        val id = java.util.UUID.randomUUID().toString()
        val none = FolderMembers(emptyList(), emptyList())
        var made = false
        merge(group = null, onDone = {
            // A folder made again with an earlier name gets back its cover; one that was there has its own.
            if (!made) Unit else if (section == 1) restoreCover(savedCoverKey("vset", clean), virtualSetKey(id)) else restoreCover(savedCoverKey("own", clean), ownFolderKey(id))
        }) { picked ->
            if (section == 1) {
                val there = services.folders.virtualNow().firstOrNull { it.parentId == parentId && it.name.equals(clean, ignoreCase = true) }
                val all = (there?.members() ?: none) + picked
                // Checked before it is made, so no empty folder is left behind.
                if (!fits(there?.name ?: clean, there?.members() ?: none, all)) return@merge null
                services.folders.changeVirtual { sets ->
                    made = there == null
                    if (there == null) sets + VirtualSet(id, clean, all.folders, files = all.files, parentId = parentId)
                    else sets.map { if (it.id == there.id) it.copy(folders = all.folders, files = all.files) else it }
                }
                (there?.name ?: clean) to all
            } else {
                val there = services.folders.customNow().firstOrNull { it.parentId == parentId && it.name.equals(clean, ignoreCase = true) }
                val all = (there?.members() ?: none) + picked
                if (!fits(there?.name ?: clean, there?.members() ?: none, all)) return@merge null
                services.folders.changeCustom { list ->
                    made = there == null
                    if (there == null) list + OwnFolder(id, clean, all.folders, all.files, parentId)
                    else list.map { if (it.id == there.id) it.copy(folders = all.folders, files = all.files) else it }
                }
                (there?.name ?: clean) to all
            }
        }
    }

    /** Moves or copies the selected files and folders themselves into [directory] on the drive. */
    fun mergeIntoOriginal(directory: String, move: Boolean) {
        val picked = mergeSelection()
        if (transfer(picked.folders.map { Triple(it, true, move) } + picked.files.map { Triple(it, false, move) }, directory)) clearSelection()
    }

    /** Whether a folder that holds [had] can hold [all]; false with a notice. A Virtual and a Custom folder hold as many. */
    private fun fits(name: String, had: FolderMembers, all: FolderMembers): Boolean {
        if (all.withinLimits(had) == all) return true
        notice = "$name can hold up to $MAX_FOLDERS folders and $MAX_FILES single videos, so nothing was added. Select the folder the videos are in instead."
        return false
    }

    /**
     * Puts what is ticked into a folder and files it under [group], as one change. [into] gets what is ticked (with
     * [singles] its videos one by one) and gives the folder's name and what it holds now, or null when it can't.
     */
    private fun merge(
        group: String?,
        singles: Boolean = false,
        onDone: suspend () -> Unit = {},
        into: suspend (FolderMembers) -> Pair<String, FolderMembers>?,
    ) {
        val picked = mergeSelection()
        val merged = services.folders.later {
            // The videos a name folder gets, the selected folders' own included: the ones the library knows.
            val filed = if (group == null) emptyList() else {
                (indexedVideos(picked.files).keys + picked.folders.flatMap { stateDao.under(it) }.map { it.relativePath }).distinct()
            }
            if (group != null && filed.isEmpty()) {
                notice = "No videos are known in there yet. Refresh the library, then try again."
                return@later null
            }
            services.folders.change {
                into(if (singles) FolderMembers(emptyList(), filed) else picked)?.also { if (group != null) services.folders.file(filed, group) }
            }?.let { (name, all) -> Triple(name, all, filed.size) }
        }
        viewModelScope.launch {
            val (name, all, filed) = saved(merged) ?: return@launch
            clearSelection()
            // A video is filed under one name, wherever it is shown.
            notice = "Added ${countLabel(picked)} to $name" + if (group == null) "." else " › $group. Your other folders file ${if (filed == 1) "it" else "them"} under $group too."
            onDone()
            scanMembersIfNeeded(all)
        }
    }

    /** The name folders inside a Virtual folder, as its page shows them. */
    suspend fun virtualNameFolders(set: VirtualSet): List<String> {
        val videos = virtualSetVideos(set).first()
        val rules = virtualGrouping
        return withContext(Dispatchers.Default) { VirtualGroups.sorted(VirtualGroups.build(set, videos, rules), "NAME", false).map { it.title } }
    }

    /** The name folders inside a Custom folder: of its single videos, when its page groups them. */
    suspend fun customNameFolders(folder: OwnFolder): List<String> {
        if (!folder.grouped) return emptyList()
        val videos = ownFolderFiles(folder)
        val rules = customGrouping
        return withContext(Dispatchers.Default) { groupByNames(videos, rules).keys.map(::groupTitle) }
    }

    var clipboardBatch by mutableStateOf<List<Triple<String, Boolean, Boolean>>>(emptyList())
        private set
    fun stageGroup(group: String, cut: Boolean) {
        viewModelScope.launch {
            val rows =
                withContext(Dispatchers.IO) { stateDao.videoList(LibraryQueries.videos(LibraryScope(namespace.value, group = group))) }
            clipboardBatch = rows.map { Triple(it.relativePath, false, cut) }
            explorerClipboard = clipboardBatch.firstOrNull()
            notice = "${rows.size} videos ${if (cut) "cut" else "copied"}. Choose Paste to select a destination."
        }
    }
    fun deleteGroupFiles(group: String) {
        if (!fileActionsAllowed()) return
        viewModelScope.launch(Dispatchers.IO) {
            stateDao.videoList(LibraryQueries.videos(LibraryScope(namespace.value, group = group))).forEach {
                TransferWorker.enqueue(getApplication(), "DELETE", it.relativePath, "", false, namespace.value, services.libraryId)
            }
        }
    }
    fun clearClipboard() {
        explorerClipboard = null
        clipboardBatch = emptyList()
    }
    val transfers = WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(TransferWorker.name(services.libraryId)).state(emptyList())
    fun pasteInto(directory: String) {
        if (transfer(clipboardBatch.ifEmpty { listOfNotNull(explorerClipboard) }, directory)) clearClipboard()
    }

    /** Queues [entries] (path, whether it is a folder, whether it moves) into [directory]; false, with a notice, when they can't go there. */
    private fun transfer(entries: List<Triple<String, Boolean, Boolean>>, directory: String): Boolean {
        if (entries.isEmpty()) return false
        if (!fileActionsAllowed()) return false
        val names = entries.map { it.first.substringAfterLast('/') }
        if (names.map { it.lowercase(java.util.Locale.ROOT) }.distinct().size != names.size) {
            notice = "Several selected files have the same filename. Move or copy them one at a time to avoid overwriting."
            return false
        }
        if (entries.any { it.second && isWithinFolder(directory, it.first) }) {
            notice = "A folder can't go inside itself. Choose another folder."
            return false
        }
        if (entries.any { listOf(directory, it.first.substringAfterLast('/')).filter(String::isNotBlank).joinToString("/") == it.first }) {
            notice = "Choose another destination folder."
            return false
        }
        entries.forEach { clip ->
            val dest = listOf(directory, clip.first.substringAfterLast('/')).filter(String::isNotBlank).joinToString("/")
            TransferWorker.enqueue(getApplication(), if (clip.third) "MOVE" else "COPY", clip.first, dest, clip.second, namespace.value, services.libraryId)
        }
        notice = "${entries.size} file operation(s) queued. You can keep using the app."
        return true
    }
    fun cancelTransfer(id: java.util.UUID) {
        WorkManager.getInstance(getApplication()).cancelWorkById(id)
    }

    var organizerError by mutableStateOf<String?>(null)
        private set
    var assignCandidates by mutableStateOf<List<VideoEntity>>(emptyList())
        private set

    fun createFolder(name: String) = organize {
        val clean = cleanFolderName(name) ?: return@organize
        dao.createFolder(CustomFolderEntity(clean))
    }

    private suspend fun moveVisibleGroupAssignments(from: String, target: String) {
        val paths = stateDao.videoList(LibraryQueries.videos(LibraryScope(namespace.value, group = from))).map { it.relativePath }
        services.folders.change {
            dao.createFolder(CustomFolderEntity(target))
            services.folders.file(paths, target)
            dao.deleteFolderRow(from)
        }
        coverRevision++
    }
    fun renameFolder(from: String, to: String) = organize {
        val clean = cleanFolderName(to) ?: return@organize
        if (from.equals(clean, ignoreCase = true)) return@organize
        moveVisibleGroupAssignments(from, clean)
        // The folder's chosen cover follows the new name.
        services.artwork.ensureLoaded()
        services.artwork.move(com.deepak.videolibrary.artwork.ArtworkKeys.virtualFolder(from), com.deepak.videolibrary.artwork.ArtworkKeys.virtualFolder(clean))
        queueNameMove(com.deepak.videolibrary.artwork.ArtworkKeys.virtualFolder(from), clean)
    }
    fun mergeFolders(from: String, into: String) = organize {
        if (from == into) return@organize
        val target = cleanFolderName(into) ?: return@organize
        moveVisibleGroupAssignments(from, target)
        // The merged-away folder no longer exists; the destination keeps its own cover.
        services.artwork.ensureLoaded()
        services.artwork.clear(listOf(com.deepak.videolibrary.artwork.ArtworkKeys.virtualFolder(from)))
    }

    fun assignVideo(id: Long, folder: String) = organize {
        val target = cleanFolderName(folder) ?: return@organize
        services.folders.change {
            val video = dao.findVideoById(id) ?: return@change
            dao.createFolder(CustomFolderEntity(target))
            services.folders.file(listOf(video.relativePath), target)
        }
    }

    fun findVideosToAdd(folder: String, query: String) {
        viewModelScope.launch { assignCandidates = dao.findAssignableVideos(folder, query) }
    }

    private fun cleanFolderName(name: String): String? = name
        .trim()
        .takeIf {
            it.isNotEmpty() && it.length <= 100 && !it.contains('/') && !it.contains('\\')
        }.also { if (it == null) organizerError = "Enter a folder name without slashes (max 100 characters)." }

    private fun organize(action: suspend () -> Unit) {
        organizerError = null
        viewModelScope.launch {
            try {
                action()
            } catch (e: Exception) {
                organizerError = e.message ?: "Unable to update folder"
            }
        }
    }

    // ---- Covers of folders you delete are kept under the folder's name and given back if you make it again ----
    private fun savedCoverKey(kind: String, name: String) = services.folderCovers.savedKey(kind, name)
    private suspend fun keepCover(key: String, saved: String) = services.folderCovers.keep(key, saved)
    private suspend fun restoreCover(saved: String, key: String) {
        if (services.folderCovers.giveBack(saved, key)) coverRevision++
    }

    /** Custom folders added again (by name) get back the covers they had. */
    private suspend fun restoreSavedMatchCovers() {
        services.artwork.ensureLoaded()
        val folders = withContext(Dispatchers.IO) { stateDao.savedCollections(namespace.value) }
        folders.forEach { folder ->
            val key = com.deepak.videolibrary.artwork.ArtworkKeys.matchFolder(folder.id)
            if (!services.artwork.hasStoredData(key)) restoreCover(savedCoverKey("match", folder.name), key)
        }
    }

    // ---- Own custom folders (named by the user, filled with chosen drive folders and files) ----
    private val shownOwn = MutableStateFlow(emptyList<OwnFolder>())
    val ownFolders: StateFlow<List<OwnFolder>> = shownOwn
    private val shownVirtual = MutableStateFlow(emptyList<VirtualSet>())

    /** False until both lists were read once: a page doesn't say that there is nothing before that. */
    var foldersRead by mutableStateOf(false)
        private set
    init {
        // Kept up to date from the start, whichever page is open. Another list means other covers.
        viewModelScope.launch {
            combine(services.folders.virtual, services.folders.custom) { virtual, custom -> virtual to custom }.retryWhen { cause, _ ->
                // Tried again until it can be read; meanwhile no page says that there is nothing. The class only: no names.
                android.util.Log.w("LibraryViewModel", "The folder lists could not be read: ${cause.javaClass.simpleName}")
                delay(1_000)
                true
            }.collect { (virtual, custom) ->
                shownVirtual.value = virtual.sortedBy { it.name.lowercase(java.util.Locale.ROOT) }
                shownOwn.value = custom.sortedBy { it.name.lowercase(java.util.Locale.ROOT) }
                if (foldersRead) coverRevision++
                foldersRead = true
            }
        }
    }

    /** The own folder whose page is open in Custom folders, or null for the list. */
    var openOwnFolderId by mutableStateOf<String?>(null)

    private fun editOwn(change: (List<OwnFolder>) -> List<OwnFolder>) = tellIfLost(services.folders.later { services.folders.changeCustom(change) })

    /** What [change] gave, or null with a notice when it could not be saved (no room on the device, say). */
    private suspend fun <T> saved(change: Deferred<T>): T? = try {
        change.await()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        notice = "Could not save the change."
        null
    }
    private fun tellIfLost(change: Deferred<Unit>) {
        viewModelScope.launch { saved(change) }
    }

    /**
     * Single videos ticked in "Add drive folders" stay with the folder they are in: videos from Folder 1 make (or
     * join) a "Folder 1" card. Nothing is grouped across folders, so no video shows up twice. A card already made
     * this way for the same drive folder is reused.
     */
    fun addFilesAsOwnFolders(paths: Collection<String>) {
        if (paths.isEmpty()) return
        val byFolder = paths.map { it.trim('/') }.filter { it.isNotEmpty() }.distinct().groupBy { it.substringBeforeLast('/', "") }
        editOwn { list ->
            var result = list
            byFolder.forEach { (parent, files) ->
                // Reuse a card that holds only single videos from this same drive folder.
                val existing = result.firstOrNull { own ->
                    own.folders.isEmpty() && own.files.isNotEmpty() && own.files.all { it.substringBeforeLast('/', "") == parent }
                }
                result = if (existing != null) {
                    result.map { if (it.id == existing.id) it.copy(files = (it.files + files).distinct()) else it }
                } else {
                    val label = if (parent.isEmpty()) settings.share.ifBlank { "Share root" } else originalDisplayName(parent)
                    val clean = cleanFolderName(label) ?: return@forEach
                    result + OwnFolder(java.util.UUID.randomUUID().toString(), clean, files = files)
                }
            }
            result
        }
        scanMembersIfNeeded(FolderMembers(emptyList(), byFolder.values.flatten()))
        notice = "${paths.size} ${if (paths.size == 1) "video" else "videos"} added to Custom folders."
    }

    /** Creates an empty own folder (inside [parentId] when given) and returns its id, or null when the name is not usable. */
    fun createOwnFolder(name: String, parentId: String? = null): String? {
        val clean = cleanFolderName(name) ?: return null
        val id = java.util.UUID.randomUUID().toString()
        editOwn { it + OwnFolder(id, clean, parentId = parentId) }
        // A folder made again with an earlier name gets back the cover it had.
        viewModelScope.launch { restoreCover(savedCoverKey("own", clean), ownFolderKey(id)) }
        return id
    }

    fun renameOwnFolder(id: String, name: String) {
        val clean = cleanFolderName(name) ?: return
        editOwn { list -> list.map { if (it.id == id) it.copy(name = clean) else it } }
        queueNameMove(ownFolderKey(id), clean)
    }

    fun deleteOwnFolder(id: String) {
        // Folders inside it go with it.
        val gone = ownFolders.value.withInside(id, OwnFolder::id, OwnFolder::parentId)
        if (gone.any { it.id == openOwnFolderId }) openOwnFolderId = gone.first().parentId
        editOwn { list -> list.filterNot { it.id == id } }
        // The covers are kept, so a folder made again with this name gets its own back.
        viewModelScope.launch { gone.forEach { keepCover(ownFolderKey(it.id), savedCoverKey("own", it.name)) } }
    }

    /** The folder [id] and all folders inside it, the outer ones first. */
    private fun <T> List<T>.withInside(id: String, idOf: (T) -> String, parentOf: (T) -> String?): List<T> {
        val found = filterTo(ArrayList()) { idOf(it) == id }
        var next = 0
        while (next < found.size) found += filter { parentOf(it) == idOf(found[next]) }.also { next++ }
        return found
    }

    /**
     * Changes what an own folder shows from [was] to [now]; [was] is what a list of ticks showed when it opened, so what
     * another device put in or took out meanwhile stays as it is (Phase 6C, D-204). Folders include everything inside them.
     */
    fun setOwnFolderMembers(id: String, was: FolderMembers, now: FolderMembers) = setMembers(was, now) { fitted ->
        services.folders.changeCustom { list ->
            list.map { folder -> if (folder.id == id) fitted(folder.members(), was).let { folder.copy(folders = it.folders, files = it.files) } else folder }
        }
    }

    /** [change] gets what makes a folder's new members out of its own and the ticked ones at the start; tells when the limits left some out. */
    private fun setMembers(was: FolderMembers, now: FolderMembers, change: suspend ((FolderMembers, FolderMembers) -> FolderMembers) -> Unit) {
        val ticked = FolderMembers(now.folders.map { it.trim('/') }, now.files.map { it.trim('/') }.filter { it.isNotEmpty() })
        val changed = services.folders.later {
            var leftOut = false
            change { has, opened ->
                val wanted = has.changed(opened, ticked)
                wanted.withinLimits(has).also { leftOut = it != wanted }
            }
            leftOut
        }
        viewModelScope.launch {
            if (saved(changed) ?: return@launch) notice = "A folder can hold up to $MAX_FOLDERS drive folders and $MAX_FILES single videos; the rest were left out."
            // Only for what was added: a film that is gone from the drive must not start a scan at every change.
            scanMembersIfNeeded(FolderMembers(ticked.folders - was.folders.toSet(), ticked.files - was.files.toSet()))
        }
    }

    fun ownFolderKey(id: String) = "own:$id"

    /** Whether an own folder shows its single videos grouped into virtual folders (on by default) or one by one. */
    fun setOwnFolderGroupsFiles(id: String, grouped: Boolean) {
        editOwn { list -> list.map { if (it.id == id) it.copy(grouped = grouped) else it } }
    }

    private fun ownFolderVideos(folder: OwnFolder) = LibraryScope(namespace.value, members = folder.members(), sort = videoSort.name, descending = sortDescending)

    /** For a cover and "Play all": of a folder too long for one query, the first part. */
    fun ownFolderScope(folder: OwnFolder) = ownFolderVideos(folder).copy(members = folder.members().parts().first())

    fun ownFolderCount(folder: OwnFolder): Flow<Int> = stateDao.countIn(ownFolderVideos(folder))

    suspend fun ownFolderCover(folder: OwnFolder, key: String): File? = artwork.cover(ownFolderKey(folder.id), key, ownFolderScope(folder))

    /** Count of indexed videos in a drive folder (with sub-folders). */
    fun driveFolderCount(path: String): Flow<Int> = stateDao.count(LibraryQueries.count(LibraryScope(namespace.value, directory = path, subtree = true)))

    /** Indexed videos for the single files of an own folder. */
    suspend fun ownFolderFiles(folder: OwnFolder): List<VideoEntity> = indexedVideos(folder.files).values.sortedBy { it.name.lowercase(java.util.Locale.ROOT) }

    /** Opens a drive folder of an own folder as a list of its videos (with sub-folders). */
    fun openDriveFolder(path: String) {
        groupFilter.value = null
        query.value = ""
        matchFolderFilter.value = MatchFolderEntity(
            id = 0,
            connectionKey = namespace.value,
            name = originalDisplayName(path),
            term = "",
            sourcePath = path,
            includeSubfolders = true,
            // No folder of its own, so the same drive folder opened twice is the same.
            sharedId = "",
        )
    }

    /** Drive contents for the pickers: folders, and files when [withFiles] (hidden and system names left out). */
    suspend fun driveEntries(path: String, withFiles: Boolean): List<SmbEntry> = folderCollections.entries(path, withFiles)
        .filterNot { com.deepak.videolibrary.files.ExplorerHiding.shouldHide(listOf(path, it.name).filter(String::isNotBlank).joinToString("/"), it.name, true, emptySet()) }

    /**
     * Custom folders from the drive picker. Each chosen folder shows its sub-folders as separate cards (each with
     * everything inside it); a folder without sub-folders is one card, and videos lying directly in a chosen folder
     * get a card of their own. [remove] are custom folders the user unticked; nothing on the drive changes.
     */
    fun applyDriveSelection(chosen: Set<String>, remove: List<MatchFolderEntity>, onDone: () -> Unit) {
        organizerError = null
        viewModelScope.launch {
            try {
                val roots = chosen.map { it.trim('/') }.filter { path -> chosen.none { other -> other != path && isWithinFolder(path, other.trim('/')) } }
                val recursive = LinkedHashSet<String>()
                val direct = LinkedHashSet<String>()
                for (root in roots) {
                    val children = folderCollections.children(root)
                        .filterNot { com.deepak.videolibrary.files.ExplorerHiding.isSystemName(it.name) }
                        .map { listOf(root, it.name).filter(String::isNotBlank).joinToString("/") }
                    if (children.isEmpty()) {
                        recursive += root
                    } else {
                        recursive += children
                        val ownVideos = withContext(Dispatchers.IO) {
                            stateDao.count(LibraryQueries.count(LibraryScope(namespace.value, sourcePath = root, includeSubfolders = false))).first()
                        }
                        if (ownVideos > 0) direct += root
                    }
                }
                services.folders.change {
                    remove.forEach { stateDao.deleteMatch(it.id) }
                    if (recursive.isNotEmpty()) folderCollections.add(recursive, true, namespace.value)
                    if (direct.isNotEmpty()) folderCollections.add(direct, false, namespace.value)
                }
                remove.forEach { folder -> keepCover(com.deepak.videolibrary.artwork.ArtworkKeys.matchFolder(folder.id), savedCoverKey("match", folder.name)) }
                restoreSavedMatchCovers()
                onDone()
                // Only scan when a chosen folder has nothing indexed yet. A refresh rewrites the library while the
                // new folder is being browsed, which made its page jump about for a few seconds.
                val unindexed = withContext(Dispatchers.IO) {
                    roots.any { root -> stateDao.count(LibraryQueries.count(LibraryScope(namespace.value, sourcePath = root, includeSubfolders = true))).first() == 0 }
                }
                if (unindexed) {
                    refreshAfterChange()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                organizerError = "Could not update custom folders. Check the connection and try again."
            }
        }
    }

    // ---- Auto grouping: how file names become folders, separately for Virtual and Custom folders ----
    var virtualGrouping by mutableStateOf(com.deepak.videolibrary.scan.GroupingPrefs.load(app, com.deepak.videolibrary.scan.GroupingPrefs.VIRTUAL))
        private set
    var customGrouping by mutableStateOf(com.deepak.videolibrary.scan.GroupingPrefs.load(app, com.deepak.videolibrary.scan.GroupingPrefs.CUSTOM))
        private set

    // ---- Virtual folders: folders you make and name, filled with chosen drive folders; the subfolders are generated ----
    val virtualSets: StateFlow<List<VirtualSet>> = shownVirtual

    /** The Virtual folder whose page is open, or null for the list. */
    var openVirtualSetId by mutableStateOf<String?>(null)

    /** Where each Virtual folder page was (open subfolder, scroll), so coming back from the player returns there. */
    val virtualOpenGroup = HashMap<String, String>()
    val virtualScroll = HashMap<String, Pair<Int, Int>>()

    private fun editVirtual(change: (List<VirtualSet>) -> List<VirtualSet>) = tellIfLost(services.folders.later { services.folders.changeVirtual(change) })

    /** Creates an empty Virtual folder (inside [parentId] when given) and returns its id, or null when the name is not usable. */
    fun createVirtualSet(name: String, parentId: String? = null): String? {
        val clean = cleanFolderName(name) ?: return null
        val id = java.util.UUID.randomUUID().toString()
        editVirtual { it + VirtualSet(id, clean, parentId = parentId) }
        // A folder made again with an earlier name gets back its cover and its subfolders' covers.
        viewModelScope.launch { restoreCover(savedCoverKey("vset", clean), virtualSetKey(id)) }
        return id
    }

    fun renameVirtualSet(id: String, name: String) {
        val clean = cleanFolderName(name) ?: return
        editVirtual { list -> list.map { if (it.id == id) it.copy(name = clean) else it } }
    }

    /** Removes the folder from the app only. Nothing on the drive is touched. */
    fun deleteVirtualSet(id: String) {
        // Folders inside it go with it (their covers are kept the same way).
        val gone = virtualSets.value.withInside(id, VirtualSet::id, VirtualSet::parentId)
        if (gone.any { it.id == openVirtualSetId }) openVirtualSetId = gone.first().parentId
        editVirtual { list -> list.filterNot { it.id == id } }
        // Covers are kept, so a folder made again with this name gets them back.
        viewModelScope.launch {
            gone.forEach { keepCover(virtualSetKey(it.id), savedCoverKey("vset", it.name)) }
            coverRevision++
        }
    }

    /**
     * Changes the drive folders and single videos a Virtual folder reads, as [setOwnFolderMembers] does. Anything not
     * indexed yet is scanned straight away; the subfolders are generated from what the scan finds.
     */
    fun setVirtualSetMembers(id: String, was: FolderMembers, now: FolderMembers) = setMembers(was, now) { fitted ->
        services.folders.changeVirtual { list ->
            list.map { set -> if (set.id == id) fitted(set.members(), was).let { set.copy(folders = it.folders, files = it.files) } else set }
        }
    }

    /** A manual refresh of the folders this Virtual folder reads (it scans the whole library like Refresh library). */
    fun rescanVirtual() {
        startScan(ScanMode.REFRESH)
        notice = "Scanning your Virtual folders…"
    }

    /** What a folder shows has to be in the library: a scan (or a sync) when some of it isn't yet. */
    private fun scanMembersIfNeeded(members: FolderMembers) {
        val (folders, files) = members
        if (folders.isEmpty() && files.isEmpty()) return
        viewModelScope.launch {
            val unindexed = withContext(Dispatchers.IO) {
                folders.any { root ->
                    stateDao.count(LibraryQueries.count(LibraryScope(namespace.value, sourcePath = root, includeSubfolders = true))).first() == 0
                } || (files.isNotEmpty() && indexedVideos(files).size < files.size)
            }
            if (unindexed) refreshAfterChange()
        }
    }

    /**
     * After folders, Virtual folder members or Original roots change: a drive scan, or while attached the sync job (the
     * library's scope changed, so it resyncs the new folders from the server, D-081).
     */
    private fun refreshAfterChange() {
        if (services.server != null) {
            ServerSyncWorker.enqueue(getApplication(), services.libraryId)
        } else {
            ScanWorker.enqueue(getApplication(), ScanMode.REFRESH, afterCurrent = true, libraryId = services.libraryId, manual = true)
        }
    }

    fun renameVirtualSubfolder(setId: String, identity: String, name: String) {
        val clean = cleanFolderName(name)?.let(com.deepak.videolibrary.scan.VirtualNames::display) ?: return
        val names = com.deepak.videolibrary.scan.VirtualNames
        editVirtual { list ->
            list.map { set ->
                if (set.id != setId) {
                    set
                } else {
                    // A folder already renamed keeps its original name as the key, so rename every entry that points at it.
                    val had = set.renames.any { names.identity(it.value) == identity }
                    val next = if (had) set.renames.mapValues { (_, v) -> if (names.identity(v) == identity) clean else v } else set.renames + (identity to clean)
                    set.copy(renames = next.filterNot { (k, v) -> k == names.identity(v) })
                }
            }
        }
        // The cover chosen for the folder follows its new name.
        viewModelScope.launch {
            services.artwork.ensureLoaded()
            services.artwork.move(virtualSubKey(setId, identity), virtualSubKey(setId, names.identity(clean)))
            coverRevision++
        }
        queueNameMove(virtualSubKey(setId, identity), clean)
    }

    /**
     * While attached, a renamed Virtual or Custom folder's name moves on the server too, with its choices (Phase 3B,
     * D-109); sent before the next names report. A Virtual folder you named yourself is not a server name.
     */
    private fun queueNameMove(appKey: String, label: String) {
        val server = services.server ?: return
        server.names.queueMove(appKey, label, System.currentTimeMillis())
        com.deepak.videolibrary.server.ServerSyncWorker.enqueue(getApplication(), services.libraryId)
    }

    /** Takes a generated subfolder out of this Virtual folder (the videos stay in the library and in other subfolders). */
    fun hideVirtualSubfolders(setId: String, identities: Collection<String>) {
        editVirtual { list -> list.map { if (it.id == setId) it.copy(hidden = it.hidden + identities) else it } }
        coverRevision++
    }

    /** Brings back every subfolder taken out of this Virtual folder. */
    fun restoreVirtualSubfolders(setId: String) {
        editVirtual { list -> list.map { if (it.id == setId) it.copy(hidden = emptySet()) else it } }
        coverRevision++
    }

    fun virtualSetKey(id: String) = com.deepak.videolibrary.artwork.ArtworkKeys.virtualSet(id)
    fun virtualSubKey(setId: String, identity: String) = com.deepak.videolibrary.artwork.ArtworkKeys.virtualSub(setId, identity)

    private fun virtualSetVideoScope(set: VirtualSet) = LibraryScope(namespace.value, members = set.members(), sort = "NAME")

    /** For a cover: of a folder too long for one query, the first part. */
    fun virtualSetScope(set: VirtualSet) = virtualSetVideoScope(set).copy(members = set.members().parts().first())

    /** Every indexed video inside the drive folders of [set], kept up to date as scans find more. */
    fun virtualSetVideos(set: VirtualSet): Flow<List<VideoEntity>> =
        if (set.isEmpty) flowOf(emptyList()) else stateDao.watchVideosIn(virtualSetVideoScope(set))

    // The last page shown for each Virtual folder, so reopening it is instant (refreshed in the background).
    private val virtualContentCache = HashMap<String, Pair<VirtualSet, VirtualContent>>()
    fun cachedVirtualContent(set: VirtualSet): VirtualContent =
        virtualContentCache[set.id]?.takeIf { it.first == set }?.second ?: VirtualContent(emptyList(), emptyList(), loaded = false)
    fun rememberVirtualContent(set: VirtualSet, content: VirtualContent) { virtualContentCache[set.id] = set to content }

    fun virtualSetCount(set: VirtualSet): Flow<Int> =
        if (set.isEmpty) flowOf(0) else stateDao.countIn(virtualSetVideoScope(set))

    suspend fun virtualSetCover(set: VirtualSet, key: String): File? =
        artwork.cover(virtualSetKey(set.id), key, virtualSetScope(set))

    suspend fun virtualSubCover(setId: String, identity: String, videos: List<VideoEntity>, key: String): File? =
        artwork.cover(
            virtualSubKey(setId, identity), key,
            LibraryScope(namespace.value, members = FolderMembers(emptyList(), videos.map { it.relativePath }.take(COVER_SAMPLE)), sort = "NAME"),
        )

    /** Cuts or copies the videos of a generated subfolder; Paste then asks for a destination on the drive. */
    fun stageVideos(videos: List<VideoEntity>, cut: Boolean) {
        clipboardBatch = videos.map { Triple(it.relativePath, false, cut) }
        explorerClipboard = clipboardBatch.firstOrNull()
        notice = "${videos.size} videos ${if (cut) "cut" else "copied"}. Choose Paste to select a destination."
    }

    /** Saves every video of a Virtual folder to this device, in a folder of its name. */
    fun downloadVirtualSet(set: VirtualSet) {
        viewModelScope.launch {
            val rows = withContext(Dispatchers.IO) { stateDao.videosIn(virtualSetVideoScope(set)) }
            queueDownloads(
                rows.map { downloadItem(it.relativePath, com.deepak.videolibrary.downloads.DownloadPaths.cleanFolder(set.name), it.size) },
                set.name,
            )
        }
    }

    /** Saves every video of the chosen subfolders (or of the whole Virtual folder) to this device, in a folder of its name. */
    fun downloadVirtualGroup(title: String, videos: List<VideoEntity>) {
        viewModelScope.launch {
            queueDownloads(
                videos.map { downloadItem(it.relativePath, com.deepak.videolibrary.downloads.DownloadPaths.cleanFolder(title), it.size) },
                title,
            )
        }
    }

    // ---- Display names of original folders (only in this app; the drive keeps its names) ----
    private val folderNames = FolderNameStore(app)

    /** Names of the three Folders tabs (Custom, Virtual, Original); the user can rename them by holding the tab. */
    fun sectionName(index: Int): String = folderNames.get(namespace.value, SECTION_KEYS[index]) ?: SECTION_DEFAULTS[index]

    fun renameSection(index: Int, name: String) {
        val clean = name.trim().takeIf { it.isNotEmpty() && it != SECTION_DEFAULTS[index] }
        folderNames.set(namespace.value, SECTION_KEYS[index], clean)
    }

    fun originalDisplayName(path: String): String = folderNames.get(namespace.value, path) ?: originalFolderLabel(path)

    /** Sets (or with a blank name, removes) the name shown for an original folder. */
    fun renameOriginalDisplay(path: String, name: String) {
        val clean = name.trim().takeIf { it.isNotEmpty() && it.length <= 100 }
        folderNames.set(namespace.value, path, clean)
    }

    // ---- thumbnails ----

    val thumbsDone: StateFlow<Int> = dao.observeThumbCount("DONE").state(0)
    val thumbsPending: StateFlow<Int> = dao.observeThumbCount("PENDING").state(0)
    val thumbsFailed: StateFlow<Int> = dao.observeThumbCount("FAILED").state(0)

    val thumbsActive: StateFlow<Boolean> =
        WorkManager
            .getInstance(app)
            .getWorkInfosForUniqueWorkFlow(ThumbnailWorker.name(services.libraryId))
            .map { infos ->
                infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
            }.state(false)

    private val artwork = com.deepak.videolibrary.thumbs.ArtworkController(services)
    var coverRevision: Int
        get() = artwork.revision
        private set(value) { artwork.revision = value }
    // ---- Custom thumbnails ----
    init {
        // Load the custom-thumbnail index off the main thread. Choices of videos that left the library are kept
        // (and given back if the same file returns); only ones that can never come back are removed.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { com.deepak.videolibrary.thumbs.KeptArtwork.reconcile(getApplication(), services) }
        }
    }

    /** The SMB connection details, for components that open their own short-lived connection. */
    fun smbProfile() = settingsStore.toProfile(settings)

    fun hasCustomThumbnail(video: VideoEntity) = com.deepak.videolibrary.thumbs.CustomThumbs.has(services.artworkContext, video.id)

    /** Saves [frame] as the video's custom thumbnail and refreshes thumbnails and folder covers. */
    suspend fun saveCustomThumbnail(video: VideoEntity, frame: android.graphics.Bitmap) {
        val key = com.deepak.videolibrary.artwork.ArtworkKeys.video(video.id)
        // A hand-chosen cover picture would hide the frame: the frame replaces it (device check, 2026-12-14).
        val coverGoes = com.deepak.videolibrary.artwork.chosenFrameIsHidden(services.artwork.row(key))
        val server = services.server
        val itemId = video.serverId
        if (server != null && itemId != null) {
            // While attached, the frame goes to the server (Phase 3B, D-097).
            server.choiceWriter.frame(itemId, frame)
            if (coverGoes) {
                server.choiceWriter.reset(com.deepak.videolibrary.server.ServerOwner("item", itemId))
                coverRevision++
            }
            artwork.invalidate()
            notice = "Thumbnail updated."
            return
        }
        withContext(Dispatchers.IO) { com.deepak.videolibrary.thumbs.CustomThumbs.save(services.artworkContext, video.id, frame) }
        if (coverGoes) {
            services.artwork.clear(listOf(key))
            coverRevision++
        }
        artwork.invalidate()
        notice = "Thumbnail updated."
    }

    /** Removes the custom thumbnail so the automatic one is used again. */
    fun resetCustomThumbnail(video: VideoEntity) {
        val server = services.server
        val itemId = video.serverId
        if (server != null && itemId != null) {
            viewModelScope.launch {
                server.choiceWriter.resetFrame(itemId)
                artwork.invalidate()
                notice = "Thumbnail reset to automatic."
            }
            return
        }
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) {
                com.deepak.videolibrary.thumbs.CustomThumbs.reset(services.artworkContext, video.id)
            }
            if (removed) {
                artwork.invalidate()
                notice = "Thumbnail reset to automatic."
            }
        }
    }

    // ---- Artwork management (optional covers, performer portraits, overrides) ----
    val artworkSettings: kotlinx.coroutines.flow.StateFlow<com.deepak.videolibrary.artwork.ArtworkSettings> get() = services.artwork.settings
    val artworkRevision: kotlinx.coroutines.flow.StateFlow<Int> get() = services.artwork.revision
    /** Bumps when a provider key is saved or removed, so settings screens refresh their "key saved" state. */
    val providerKeyRevision = MutableStateFlow(0)

    init {
        viewModelScope.launch {
            services.artwork.ensureLoaded()
            // The "Enable existing artwork overrides" switch was removed (4 Nov 2026): cover rules are always on.
            // Internet portraits still need their own permission (adultConsent), so nothing new goes online.
            // Never while attached: that would write the server's shared settings (Phase 3B, D-107).
            if (com.deepak.videolibrary.server.startUpSwitchesArtworkOn(services.server != null, services.artwork.settings.value.enabled)) {
                updateArtwork { it.copy(enabled = true) }
            }
            // Rebuild folder covers whenever settings or stored artwork change.
            // Only folders whose artwork changed get a new cover; the rest keep theirs (no flashing during lookups).
            services.artwork.revision.collect { artwork.refresh() }
        }
    }

    /** The picture to show for a video under the current artwork settings (null = neutral placeholder). */
    val metadataSettings: StateFlow<com.deepak.videolibrary.metadata.SceneMetadataSettings>
        get() = services.sceneMetadataPreferences.settings

    private val folderLister: suspend () -> List<com.deepak.videolibrary.server.AppNameFolder> = { nameFolders() }

    init {
        // The sync job reports these folders' names while attached (Phase 3B, D-109).
        services.nameFolders = folderLister
    }

    override fun onCleared() {
        if (services.nameFolders === folderLister) services.nameFolders = null
        super.onCleared()
    }

    init {
        viewModelScope.launch { services.sceneMetadataPreferences.settings.collect { artwork.refresh() } }
        viewModelScope.launch { services.scenePosters.revision.collect { artwork.refresh() } }
    }

    val metadataPosterRevision: StateFlow<Int> get() = services.scenePosters.revision

    /** Goes up each time a video's online match is saved or changed (the Videos banner reads its titles again). */
    val metadataRevision: StateFlow<Int> get() = services.sceneMetadataStore.revision

    /** The approved thumbnail before automatic scene posters. Manual artwork and None still win. */
    internal fun bannerThumbnail(video: VideoEntity): File? = services.artwork.videoFile(video)

    fun videoArtwork(video: VideoEntity, insideVirtualGeneratedFolder: Boolean = false): File? {
        val existing = services.artwork.videoFile(video)
        val options = services.sceneMetadataPreferences.settings.value
        if (!options.enabled || options.posterMode == com.deepak.videolibrary.metadata.PosterMode.DISABLED ||
            !(options.videoPosters || (insideVirtualGeneratedFolder && options.virtualGeneratedVideoScenes))) return existing
        // Hand-picked video images or frames always override automatic scene posters.
        if (com.deepak.videolibrary.thumbs.CustomThumbs.has(services.artworkContext, video.id) ||
            services.artwork.row(com.deepak.videolibrary.artwork.ArtworkKeys.video(video.id))?.manual == true
        ) return existing
        return services.scenePosters.fileFor(video) ?: existing
    }

    /** How the server answers, for what asks it again once it does; always null for a library without one. */
    internal val serverConnection: StateFlow<com.skywing.client.connect.ConnectionState?>
        get() = services.server?.hub?.state ?: noServer
    private val noServer = MutableStateFlow<com.skywing.client.connect.ConnectionState?>(null)

    /** The server's large version of [shown], a picture on the Videos banner; null: there is none, so it stays. */
    internal suspend fun largePicture(shown: File): File? = services.server?.largePictures?.of(shown) {
        // The owner's two switches for artwork downloads: as they come, nothing over mobile data.
        com.deepak.videolibrary.artwork.online.NetworkPolicy.allowed(getApplication(), artworkSettings.value)
    }

    fun updateArtwork(change: (com.deepak.videolibrary.artwork.ArtworkSettings) -> com.deepak.videolibrary.artwork.ArtworkSettings) {
        services.artwork.preferences.update(change)
        services.artwork.settingsChanged()
    }

    fun providerHasKey(providerId: String) = services.providerKeys.has(providerId)

    /** What the last background portrait lookup did, for Settings. */
    fun artworkBackgroundNote(): String? = services.artwork.preferences.lastBackgroundNote

    fun saveProviderKey(providerId: String, key: String): Boolean {
        val saved = services.providerKeys.save(providerId, key)
        providerKeyRevision.value++
        if (!saved) notice = "Could not save that key securely. Check it has no spaces and try again."
        return saved
    }

    fun clearProviderKey(providerId: String) {
        services.providerKeys.clear(providerId)
        providerKeyRevision.value++
    }

    /** The search term for this item, following the naming switches in Settings > Artwork. */
    fun artworkSearchTerm(key: String, label: String) = artworkSettings.value.searchTerm(com.deepak.videolibrary.artwork.ArtworkKeys.scopeOf(key), label)

    /** Searches one selected performer provider in Change Cover, rather than mixing both result lists. */
    suspend fun searchPerformersFrom(
        providerId: String,
        query: String,
        page: Int = 1,
        allowOnce: Boolean = false,
    ): com.deepak.videolibrary.artwork.online.SearchOutcome {
        services.server?.let { return it.search.performers(providerId, query, page, allowOnce) }
        val settings = artworkSettings.value
        if (!com.deepak.videolibrary.artwork.online.NetworkPolicy.allowed(getApplication(), settings))
            return com.deepak.videolibrary.artwork.online.SearchOutcome.Failed(
                com.deepak.videolibrary.artwork.online.ProviderFailure.BLOCKED_BY_SETTINGS,
            )
        val provider = services.performerSearch.configured(settings).firstOrNull { it.id == providerId }
            ?: return com.deepak.videolibrary.artwork.online.SearchOutcome.Failed(
                com.deepak.videolibrary.artwork.online.ProviderFailure.NO_KEY,
            )
        return try {
            val results = provider.search(
                query, services.providerKeys.get(providerId) ?: return com.deepak.videolibrary.artwork.online.SearchOutcome.Failed(
                    com.deepak.videolibrary.artwork.online.ProviderFailure.NO_KEY,
                ), settings.customEndpoints[providerId], page,
            )
            com.deepak.videolibrary.artwork.online.SearchOutcome.Found(results, emptyList())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: com.deepak.videolibrary.artwork.online.ProviderException) {
            com.deepak.videolibrary.artwork.online.SearchOutcome.Failed(e.failure)
        }
    }

    suspend fun searchPerformers(query: String, page: Int = 1): com.deepak.videolibrary.artwork.online.SearchOutcome {
        val settings = artworkSettings.value
        if (!com.deepak.videolibrary.artwork.online.NetworkPolicy.allowed(getApplication(), settings)) {
            return com.deepak.videolibrary.artwork.online.SearchOutcome.Failed(com.deepak.videolibrary.artwork.online.ProviderFailure.BLOCKED_BY_SETTINGS)
        }
        return services.performerSearch.search(query, settings, page)
    }

    /** Downloads a candidate picture (bounded, HTTPS only). Throws ProviderException with a readable reason. */
    suspend fun downloadPortrait(url: String, maxWidth: Int = 1280): android.graphics.Bitmap {
        // A server candidate's picture comes from SkyWing Server, never from the provider (Phase 3B, D-110).
        com.deepak.videolibrary.server.candidateRefOf(url)?.let { ref ->
            return services.server?.search?.candidatePicture(ref.id, ref.n, maxWidth)
                ?: throw com.deepak.videolibrary.artwork.online.ProviderException(
                    com.deepak.videolibrary.artwork.online.ProviderFailure.NETWORK,
                    text = "SkyWing Server couldn't send this picture. Try again.",
                )
        }
        val settings = artworkSettings.value
        if (!com.deepak.videolibrary.artwork.online.NetworkPolicy.allowed(getApplication(), settings)) {
            throw com.deepak.videolibrary.artwork.online.ProviderException(com.deepak.videolibrary.artwork.online.ProviderFailure.BLOCKED_BY_SETTINGS)
        }
        return com.deepak.videolibrary.artwork.online.ArtworkHttp.downloadImage(
            url, maxWidth, com.deepak.videolibrary.artwork.online.EndpointPolicy.hostsOf(settings.customEndpoints.values),
        )
    }

    /**
     * A picture chosen on a web page (Google Images tab): an https address, or a picture embedded in the page
     * (data:image/...). Bounded in size; throws ProviderException with a readable reason.
     */
    suspend fun pictureFromWeb(address: String): android.graphics.Bitmap {
        val text = address.trim()
        if (text.startsWith("data:image/", ignoreCase = true)) {
            val encoded = text.substringAfter("base64,", "")
            if (encoded.isEmpty() || encoded.length > 12_000_000) {
                throw com.deepak.videolibrary.artwork.online.ProviderException(com.deepak.videolibrary.artwork.online.ProviderFailure.BAD_RESPONSE)
            }
            return withContext(Dispatchers.Default) {
                val bytes = try {
                    android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
                } catch (e: IllegalArgumentException) {
                    throw com.deepak.videolibrary.artwork.online.ProviderException(com.deepak.videolibrary.artwork.online.ProviderFailure.BAD_RESPONSE, e)
                }
                com.deepak.videolibrary.artwork.online.ArtworkHttp.decode(bytes, 1280)
                    ?: throw com.deepak.videolibrary.artwork.online.ProviderException(com.deepak.videolibrary.artwork.online.ProviderFailure.BAD_RESPONSE)
            }
        }
        return downloadPortrait(text)
    }

    /**
     * The bytes of a picture from the web (an https address or an embedded data: picture), so an animated GIF can
     * be kept moving. Throws ProviderException when it can't be used.
     */
    suspend fun pictureBytesFromWeb(address: String): ByteArray {
        val text = address.trim()
        val settings = artworkSettings.value
        if (!com.deepak.videolibrary.artwork.online.NetworkPolicy.allowed(getApplication(), settings) && !text.startsWith("data:", ignoreCase = true)) {
            throw com.deepak.videolibrary.artwork.online.ProviderException(com.deepak.videolibrary.artwork.online.ProviderFailure.BLOCKED_BY_SETTINGS)
        }
        if (text.startsWith("data:image/", ignoreCase = true)) {
            val encoded = text.substringAfter("base64,", "")
            if (encoded.isEmpty() || encoded.length > 12_000_000) {
                throw com.deepak.videolibrary.artwork.online.ProviderException(com.deepak.videolibrary.artwork.online.ProviderFailure.BAD_RESPONSE)
            }
            return withContext(Dispatchers.Default) {
                try {
                    android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
                } catch (e: IllegalArgumentException) {
                    throw com.deepak.videolibrary.artwork.online.ProviderException(com.deepak.videolibrary.artwork.online.ProviderFailure.BAD_RESPONSE, e)
                }
            }
        }
        return com.deepak.videolibrary.artwork.online.ArtworkHttp.downloadBytes(
            text,
            com.deepak.videolibrary.artwork.online.EndpointPolicy.hostsOf(settings.customEndpoints.values),
        )
    }

    /** Saves a GIF (from the phone or the web) as the moving cover of [key]. */
    suspend fun applyAnimatedCover(key: String, bytes: ByteArray) {
        val target = serverTarget(key)
        if (target != null) target.first.moving(target.second, bytes) else services.artwork.saveAnimated(key, bytes, "gif")
        coverRevision++
        notice = "Moving cover saved."
    }

    /**
     * Makes a short moving cover from a video: eight frames spread over it, played one after another on the card.
     * For a folder, the first video in it is used. Returns false when no frames could be read.
     */
    suspend fun makeMovingCover(key: String, video: VideoEntity?): Boolean {
        val source = video ?: videosForCoverKey(key).firstOrNull() ?: return false
        val grabber = frameSourceFor(source)
        try {
            val info = grabber.open()
            val length = info.durationMs.takeIf { it > 0 } ?: 60_000L
            val frames = com.deepak.videolibrary.server.movingFrameTimes(length).mapNotNull { at ->
                try {
                    grabber.frame(at, exact = false, maxWidth = 480)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            if (frames.size < 2) return false
            // While attached, a moving strip goes to the server only with all 8 frames (Phase 3B, D-108).
            val target = serverTarget(key, video)
            if (target != null && !com.deepak.videolibrary.server.stripSendable(frames.size)) {
                frames.forEach { it.recycle() }
                return false
            }
            val bytes = withContext(Dispatchers.Default) {
                val w = frames.first().width
                val h = frames.first().height
                val strip = android.graphics.Bitmap.createBitmap(w, h * frames.size, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(strip)
                frames.forEachIndexed { i, frame ->
                    canvas.drawBitmap(frame, null, android.graphics.Rect(0, i * h, w, (i + 1) * h), null)
                    frame.recycle()
                }
                java.io.ByteArrayOutputStream().also { out ->
                    strip.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
                    strip.recycle()
                }.toByteArray()
            }
            if (target != null) target.first.moving(target.second, bytes) else services.artwork.saveAnimated(key, bytes, "strip${frames.size}.jpg")
            coverRevision++
            notice = "Moving cover saved."
            return true
        } finally {
            grabber.close()
        }
    }

    /** While attached: the still at a moment, for the seek bar, once the server has stills for [video] (Phase 3B, D-108). */
    fun stillsFor(video: VideoEntity): (suspend (Long) -> android.graphics.Bitmap?)? {
        val server = services.server ?: return null
        return com.deepak.videolibrary.server.stillsSource(video.serverId, { server.artwork.stillsVersion(video.id) }, server.stills::stillAt)
    }

    /** A video's frames: from SkyWing Server while attached and it has the film, else from the drive (Phase 3B, D-110). */
    fun frameSourceFor(video: VideoEntity): com.deepak.videolibrary.thumbs.FrameSource {
        val server = services.server
        val itemId = video.serverId
        return if (server != null && itemId != null) {
            server.frames(itemId, video.serverDurationMs ?: 0L)
        } else {
            com.deepak.videolibrary.thumbs.FrameGrabber(smbProfile(), video.relativePath, video.size)
        }
    }

    /**
     * The videos a cover belongs to, for choosing which ones a collage uses: a drive folder, a Virtual folder or
     * subfolder, a Custom folder, or a group of single videos. At most [COLLAGE_CHOICES].
     */
    suspend fun videosForCoverKey(key: String): List<VideoEntity> = withContext(Dispatchers.IO) {
        val ns = namespace.value
        val list: List<VideoEntity> = when {
            key.startsWith("original:") ->
                stateDao.videoList(LibraryQueries.videos(LibraryScope(ns, directory = key.removePrefix("original:"), subtree = true)))
            key.startsWith("vset:") -> {
                val rest = key.removePrefix("vset:")
                val set = services.folders.virtualNow().firstOrNull { rest == it.id || rest.startsWith(it.id + ":") }
                if (set == null || set.isEmpty) {
                    emptyList()
                } else {
                    val all = stateDao.videosIn(virtualSetVideoScope(set))
                    val identity = rest.removePrefix(set.id).removePrefix(":")
                    if (identity.isEmpty()) all else VirtualGroups.build(set, all, virtualGrouping).firstOrNull { it.identity == identity }?.videos.orEmpty()
                }
            }
            key.startsWith("own:") ->
                services.folders.customNow().firstOrNull { ownFolderKey(it.id) == key }?.let { stateDao.videosIn(ownFolderVideos(it)) }.orEmpty()
            key.startsWith("match:") ->
                stateDao.savedCollections(ns).firstOrNull { com.deepak.videolibrary.artwork.ArtworkKeys.matchFolder(it.id) == key }?.let { folder ->
                    stateDao.videoList(
                        LibraryQueries.videos(
                            LibraryScope(ns, match = folder.takeIf { it.sourcePath == null }?.term, sourcePath = folder.sourcePath, includeSubfolders = folder.includeSubfolders),
                        ),
                    )
                }.orEmpty()
            key.startsWith("virtual:") -> {
                // A group of single videos in a Custom folder (or an older Virtual folder).
                val identity = key.removePrefix("virtual:")
                val legacy = stateDao.videoList(LibraryQueries.videos(LibraryScope(ns, group = identity)))
                legacy.ifEmpty {
                    services.folders.customNow().flatMap { own -> groupByNames(indexedVideos(own.files).values.toList(), customGrouping)[identity].orEmpty() }
                        .distinctBy { it.relativePath }
                }
            }
            else -> emptyList()
        }
        list.take(COLLAGE_CHOICES)
    }

    /**
     * Every Custom folder and generated Virtual subfolder with its films, as the names report sends them (Phase 3B,
     * D-109); the sync job reads them through [ServiceLocator.nameFolders]. Older single-video groups are not shared.
     */
    internal suspend fun nameFolders(): List<com.deepak.videolibrary.server.AppNameFolder> = withContext(Dispatchers.IO) {
        val ns = namespace.value
        val out = ArrayList<com.deepak.videolibrary.server.AppNameFolder>()
        for (own in services.folders.customNow()) {
            // The films straight from the folder at hand: videosForCoverKey would read all folders again for each one.
            out += com.deepak.videolibrary.server.AppNameFolder(ownFolderKey(own.id), own.name, stateDao.videosIn(ownFolderVideos(own)).take(COLLAGE_CHOICES))
        }
        for (folder in stateDao.savedCollections(ns)) {
            val key = com.deepak.videolibrary.artwork.ArtworkKeys.matchFolder(folder.id)
            out += com.deepak.videolibrary.server.AppNameFolder(key, folder.name, videosForCoverKey(key))
        }
        for (set in services.folders.virtualNow().filterNot { it.isEmpty }) {
            val all = stateDao.videosIn(virtualSetVideoScope(set))
            for (group in VirtualGroups.build(set, all, virtualGrouping)) {
                out += com.deepak.videolibrary.server.AppNameFolder(virtualSubKey(set.id, group.identity), group.title, group.videos)
            }
        }
        out.filter { it.videos.isNotEmpty() }
    }

    /** A picture of a video to put into a collage: its automatic thumbnail (never a moving cover). */
    fun stillOf(video: VideoEntity): File? =
        when (val server = com.deepak.videolibrary.server.ServerArtwork.active()?.thumb(video.id)) {
            // While attached, the server's thumbnail for the videos it has (Phase 3B, D-106).
            null, com.deepak.videolibrary.server.SlotAnswer.UseLocal -> ThumbStore.thumbFile(services.artworkContext, video.id).takeIf { it.isFile }
            is com.deepak.videolibrary.server.SlotAnswer.Picture -> server.file
            else -> null
        } ?: com.deepak.videolibrary.thumbs.CustomThumbs.fileFor(services.artworkContext, video.id)

    /** A collage of the videos you picked, saved as this folder's cover. */
    suspend fun applyChosenCollage(key: String, videos: List<VideoEntity>): Boolean {
        val ids = videos.map { it.id }
        if (ids.isEmpty()) return false
        val file = services.covers.buildStyled(
            "chosen:$key:${ids.hashCode()}", ids, com.deepak.videolibrary.artwork.ArtworkMode.COLLAGE, ids.size.coerceIn(2, 6),
        ) ?: return false
        val bitmap = withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(file.path) } ?: return false
        try {
            val target = serverTarget(key)
            if (target != null) {
                sendPicture(target, bitmap, focusX = 0.5f, focusY = 0.5f, zoom = 1f)
            } else {
                services.artwork.saveImage(key, com.deepak.videolibrary.artwork.ArtworkMode.CUSTOM, bitmap, manual = true, focusX = 0.5f, focusY = 0.5f)
            }
        } finally {
            bitmap.recycle()
        }
        coverRevision++
        notice = "Cover updated."
        return true
    }

    /**
     * Scene-cover choices are independent of automatic-poster mode.
     * A user can manually pick any scene image from confirmed scene metadata,
     * including images belonging to a video inside a multi-video folder.
     */
    internal suspend fun sceneCoverCandidates(key: String, video: VideoEntity?): List<SceneCoverOption> {
        val videos = if (video != null) listOf(video) else videosForCoverKey(key)
        services.server?.let { server ->
            // While attached, "Confirmed matches" shows each film's scene poster from the server (Phase 3B, D-110).
            return videos.take(100).mapNotNull { item ->
                (server.artwork.scenePoster(item.id) as? com.deepak.videolibrary.server.SlotAnswer.Picture)?.let { poster ->
                    SceneCoverOption(item.name, item.name, "SkyWing Server", null, poster.file)
                }
            }.take(45)
        }
        return withContext(Dispatchers.IO) {
            videos.take(100).flatMap { item ->
                val match = services.sceneMetadataStore.get(item.relativePath)
                if (match?.status != "CONFIRMED") return@flatMap emptyList()
                val json = runCatching { org.json.JSONObject(match.result ?: "") }.getOrNull()
                    ?: return@flatMap emptyList()
                val scene = json.optJSONObject("scene") ?: return@flatMap emptyList()
                val provider = when (json.optString("provider")) {
                    com.deepak.videolibrary.metadata.SceneMetadataSettings.TPDB -> "ThePornDB"
                    else -> "StashDB"
                }
                val title = scene.optString("title").ifBlank { item.name }
                val images = scene.optJSONArray("images")
                val urls = (0 until (images?.length() ?: 0)).mapNotNull { i ->
                    images?.optJSONObject(i)?.optString("url")?.takeIf {
                        com.deepak.videolibrary.artwork.online.ImageUrlPolicy.isAllowed(it)
                    }
                }.distinct().take(8)
                val cached = services.scenePosters.fileFor(item)
                if (urls.isEmpty() && cached == null) emptyList()
                else (if (urls.isEmpty()) listOf<String?>(null) else urls.map { it }).mapIndexed { i, url ->
                    SceneCoverOption(
                        title = title,
                        videoName = item.name,
                        providerName = provider,
                        imageUrl = url,
                        localFile = if (i == 0) cached else null,
                    )
                }
            }.take(45)
        }
    }

    /** While attached: the choice writer and [key]'s server owner; null means this device's own stores (Phase 3B). */
    private fun serverTarget(key: String, video: VideoEntity? = null): Pair<com.deepak.videolibrary.server.ServerChoiceWriter, com.deepak.videolibrary.server.ServerOwner>? {
        val server = services.server ?: return null
        val owner = server.artwork.ownerOf(key, video?.id) ?: return null
        return server.choiceWriter to owner
    }

    /** [image] cut to both card shapes around the same focus, as the device's own covers are, then queued for the server. */
    private suspend fun sendPicture(
        target: Pair<com.deepak.videolibrary.server.ServerChoiceWriter, com.deepak.videolibrary.server.ServerOwner>,
        image: android.graphics.Bitmap,
        focusX: Float,
        focusY: Float,
        zoom: Float,
    ) {
        val crop = com.deepak.videolibrary.artwork.CoverCrop
        val (wide, tall) = withContext(Dispatchers.Default) {
            crop.apply(image, crop.CARD_ASPECT, focusX, focusY, 640, zoom) to crop.apply(image, crop.TALL_ASPECT, focusX, focusY, 480, zoom)
        }
        try {
            target.first.picture(target.second, wide, tall)
        } finally {
            if (wide !== image) wide.recycle()
            if (tall !== image) tall.recycle()
        }
        coverRevision++
    }

    suspend fun applyCoverImage(
        key: String,
        mode: com.deepak.videolibrary.artwork.ArtworkMode,
        image: android.graphics.Bitmap,
        focusY: Float,
        candidate: com.deepak.videolibrary.artwork.online.PerformerCandidate? = null,
        focusX: Float = 0.5f,
        zoom: Float = 1f,
    ) {
        // Manual choices must remain visible even when legacy artwork was disabled
        // while the automatic scene-metadata subsystem was active.
        if (services.server == null && !services.artwork.settings.value.enabled) {
            updateArtwork { it.copy(enabled = true) }
        }
        serverTarget(key)?.let { target ->
            val ref = candidate?.imageUrl?.let { com.deepak.videolibrary.server.candidateRefOf(it) }
            val settings = services.server?.savedServerSettings()?.settings
            if (ref != null && com.deepak.videolibrary.server.goesByCandidate(portrait = true, server = settings, allowedOnce = ref.once)) {
                // The server fetches the candidate's picture itself and cuts it as the device showed it (D-110).
                val wire = com.deepak.videolibrary.server.coverModeFor(target.second, "portrait")
                target.first.candidate(target.second, ref.id, ref.n, focusX.toDouble(), focusY.toDouble(), zoom.toDouble(), wire)
                coverRevision++
                notice = "Cover updated."
                return
            }
            // The device's own crop goes as a picture, which the server takes only as a custom cover (final review C1).
            sendPicture(target, image, focusX, focusY, zoom)
            notice = "Cover updated."
            return
        }
        services.artwork.saveImage(
            key = key, mode = mode, image = image, manual = true,
            providerId = candidate?.providerId, performerId = candidate?.performerId, performerName = candidate?.name,
            focusX = focusX, focusY = focusY, zoom = zoom,
        )
        notice = "Cover updated."
    }

    fun setCoverMode(key: String, mode: com.deepak.videolibrary.artwork.ArtworkMode) {
        viewModelScope.launch {
            val target = serverTarget(key)
            if (target != null) {
                val wire = com.deepak.videolibrary.server.wireMode(mode, fromProvider = mode == com.deepak.videolibrary.artwork.ArtworkMode.PORTRAIT)
                target.first.mode(target.second, com.deepak.videolibrary.server.coverModeFor(target.second, wire))
            } else {
                services.artwork.setMode(key, mode)
            }
            notice = "Cover updated."
        }
    }

    /** Back to the inherited default: removes the stored cover (and a hand-picked frame for a video). */
    fun resetCover(key: String, video: VideoEntity? = null) {
        serverTarget(key, video)?.let { (writer, owner) ->
            viewModelScope.launch {
                writer.reset(owner)
                video?.serverId?.let { writer.resetFrame(it) }
                artwork.invalidate()
                notice = "Cover reset to the default."
            }
            return
        }
        viewModelScope.launch {
            val removed = services.artwork.clear(listOf(key))
            if (video != null) {
                withContext(Dispatchers.IO) { com.deepak.videolibrary.thumbs.CustomThumbs.reset(services.artworkContext, video.id) }
                artwork.invalidate()
            }
            notice = if (removed > 0 || video != null) "Cover reset to the default." else notice
        }
    }

    /** Progress of a running artwork lookup as (done, total), or null when none is running. */
    val portraitProgress: StateFlow<Pair<Int, Int>?> = WorkManager.getInstance(app)
        .getWorkInfosForUniqueWorkFlow(com.deepak.videolibrary.artwork.PortraitFetchWorker.workName(services.libraryId))
        .map { infos ->
            infos.firstOrNull { it.state == WorkInfo.State.RUNNING }?.let { info ->
                val total = info.progress.getInt(com.deepak.videolibrary.artwork.PortraitFetchWorker.PROGRESS_TOTAL, 0)
                info.progress.getInt(com.deepak.videolibrary.artwork.PortraitFetchWorker.PROGRESS_DONE, 0) to total
            }
        }.state(null)

    fun fetchPortraitsNow() {
        val settings = artworkSettings.value
        if (!settings.enabled || !settings.adultConsent || !(settings.portraitsOnFolders || settings.portraitsOnVideos)) {
            notice = "Turn on internet portraits first."
            return
        }
        if (!settings.portraitLookupWanted(com.deepak.videolibrary.artwork.ArtworkScope.SMB_FOLDER) &&
            !settings.portraitLookupWanted(com.deepak.videolibrary.artwork.ArtworkScope.VIRTUAL_FOLDER)
        ) {
            notice = "Nothing to look up: set a default cover to Internet performer portrait, and choose Automatic or Manual instead of Custom."
            return
        }
        com.deepak.videolibrary.artwork.PortraitFetchWorker.enqueue(getApplication(), services.libraryId, force = true)
        notice = "Looking up portraits in the background."
    }

    /** Folders with portrait suggestions waiting for the user. */
    val portraitReview: StateFlow<List<com.deepak.videolibrary.artwork.ArtworkOverride>> = services.artwork.reviewQueue.state(emptyList())

    suspend fun portraitSuggestions(key: String): List<com.deepak.videolibrary.artwork.online.PerformerCandidate> {
        serverTarget(key)?.let { (_, owner) -> return services.server?.search?.portraitSuggestions(owner).orEmpty() }
        return services.artwork.suggestions(key)
    }

    /** Readable names for review entries: custom folders are stored by number, so look their names up. */
    suspend fun artworkLabels(keys: List<String>): Map<String, String> {
        val custom = withContext(Dispatchers.IO) { dao.allMatchFolders() }.associate { com.deepak.videolibrary.artwork.ArtworkKeys.matchFolder(it.id) to it.name }
        return keys.associateWith { key ->
            custom[key] ?: when {
                // "vset:<set id>:<name>": the name only, never the set's id.
                key.startsWith("vset:") -> com.deepak.videolibrary.scan.VirtualNames.display(key.substringAfterLast(':'))
                key.startsWith("original:") -> originalFolderLabel(com.deepak.videolibrary.artwork.ArtworkKeys.labelOf(key))
                else -> com.deepak.videolibrary.artwork.ArtworkKeys.labelOf(key)
            }
        }
    }

    /**
     * A video to play before answering a review row from SkyWing Server (owner, 2026-12-15: "so i can be sure is it
     * this person"): the row's own film, or the first video of the folder the row is about. Null when this device has
     * none for it.
     */
    internal suspend fun reviewFolderVideo(row: ReviewRow): VideoEntity? {
        row.video?.let { return it }
        val keys = services.server?.artwork?.appKeysOf(com.deepak.videolibrary.server.ServerOwner(row.ownerKind, row.ownerId)).orEmpty()
        // One folder at a time, and no further than the first that has a video.
        for (key in keys) portraitSources(listOf(key))[key]?.files?.firstOrNull()?.let { return it }
        return null
    }

    /** Where a folder's suggestions come from: a name for it and some of its files (full name and path). */
    internal class PortraitSource(val title: String?, val files: List<VideoEntity>, val total: Int)

    internal suspend fun portraitSources(keys: List<String>): Map<String, PortraitSource> = withContext(Dispatchers.IO) {
        val state = services.db.libraryState()
        val saved = services.settings.load()
        val serverKey = saved.host.trim().lowercase(java.util.Locale.ROOT) + "/" + saved.share.trim().lowercase(java.util.Locale.ROOT)
        val matches = dao.allMatchFolders().associateBy { com.deepak.videolibrary.artwork.ArtworkKeys.matchFolder(it.id) }
        val sets = if (keys.any { it.startsWith("vset:") }) services.folders.virtualNow().associateBy { it.id } else emptyMap()
        val rules by lazy { com.deepak.videolibrary.scan.GroupingPrefs.load(services.artworkContext, com.deepak.videolibrary.scan.GroupingPrefs.VIRTUAL) }
        val groups = HashMap<String, List<com.deepak.videolibrary.data.VirtualGroup>>()
        val out = HashMap<String, PortraitSource>()
        for (key in keys) {
            try {
                val found: Pair<String?, List<VideoEntity>>? = when {
                    key.startsWith("original:") -> null to state.videoList(
                        com.deepak.videolibrary.data.LibraryQueries.videos(
                            com.deepak.videolibrary.data.LibraryScope(namespace.value, directory = key.removePrefix("original:"), subtree = true),
                        ),
                    )
                    key.startsWith("match:") -> matches[key]?.let { folder ->
                        folder.name to state.videoList(
                            com.deepak.videolibrary.data.LibraryQueries.videos(
                                com.deepak.videolibrary.data.LibraryScope(
                                    namespace.value, match = folder.takeIf { it.sourcePath == null }?.term,
                                    sourcePath = folder.sourcePath, includeSubfolders = folder.includeSubfolders,
                                ),
                            ),
                        )
                    }
                    key.startsWith("vset:") && key.removePrefix("vset:").contains(':') -> {
                        val setId = key.removePrefix("vset:").substringBefore(':')
                        val identity = key.removePrefix("vset:").substringAfter(':')
                        val set = sets[setId]
                        val built = set?.let { s ->
                            groups.getOrPut(setId) {
                                com.deepak.videolibrary.data.VirtualGroups.build(
                                    s,
                                    state.videosIn(com.deepak.videolibrary.data.LibraryScope(serverKey, members = s.members())),
                                    rules,
                                )
                            }
                        }
                        built?.firstOrNull { it.identity == identity }?.let { it.title to it.videos }
                    }
                    key.startsWith("virtual:") -> null to state.videoList(
                        com.deepak.videolibrary.data.LibraryQueries.videos(
                            com.deepak.videolibrary.data.LibraryScope(namespace.value, group = key.removePrefix("virtual:")),
                        ),
                    )
                    else -> null
                }
                if (found != null && found.second.isNotEmpty()) out[key] = PortraitSource(found.first, found.second.take(3), found.second.size)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Shows the name only.
            }
        }
        out
    }

    /** Uses a suggestion as the folder's cover. Returns an error message, or null when it worked. */
    suspend fun choosePortrait(key: String, candidate: com.deepak.videolibrary.artwork.online.PerformerCandidate): String? {
        val url = candidate.imageUrl ?: return "This suggestion has no picture."
        return try {
            val bitmap = downloadPortrait(url)
            try {
                val target = serverTarget(key)
                if (target != null) {
                    sendPicture(target, bitmap, focusX = 0.5f, focusY = 0.25f, zoom = 1f)
                    return null
                }
                services.artwork.saveImage(
                    key = key, mode = com.deepak.videolibrary.artwork.ArtworkMode.PORTRAIT, image = bitmap, manual = true,
                    providerId = candidate.providerId, performerId = candidate.performerId, performerName = candidate.name, focusY = 0.25f,
                )
            } finally {
                bitmap.recycle()
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: com.deepak.videolibrary.artwork.online.ProviderException) {
            e.failure.message
        } catch (e: Exception) {
            "Couldn't save the picture. Check free space and try again."
        }
    }

    fun skipPortrait(key: String) {
        viewModelScope.launch { services.artwork.skipSuggestions(key) }
    }

    /** Removes every cover, crop and portrait (kept ones too); thumbnails picked for videos stay. */
    fun resetAllArtwork() {
        viewModelScope.launch {
            services.artwork.ensureLoaded()
            val n = services.artwork.clearAll()
            artwork.invalidate()
            coverRevision++
            notice = if (n > 0) "Artwork reset ($n removed)." else "No artwork to reset."
        }
    }

    /** Removes every thumbnail picked for a video, so the automatic ones show again; covers stay. */
    fun resetAllCustomThumbnails() {
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) { com.deepak.videolibrary.thumbs.CustomThumbs.forgetAll(services.artworkContext) }
            artwork.invalidate()
            coverRevision++
            notice = if (n > 0) "$n thumbnails reset." else "No thumbnails to reset."
        }
    }

    fun clearFetchedPortraits() {
        viewModelScope.launch {
            val n = services.artwork.clearFetchedPortraits()
            notice = if (n > 0) "Removed $n fetched portraits." else "No fetched portraits to remove."
        }
    }

    // Bulk actions on the selected videos.
    private suspend fun selectedVideos(paths: Collection<String>): List<VideoEntity> =
        withContext(Dispatchers.IO) { paths.toList().chunked(500).flatMap { dao.videosByPaths(it) } }

    /** Regenerates the automatic frames of the selected videos. */
    fun bulkGenerateFrames(paths: Collection<String>) {
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) { paths.toList().chunked(500).sumOf { dao.resetThumbsForPaths(it) } }
            artwork.invalidate()
            startThumbnails()
            notice = "Regenerating $n frames."
        }
    }

    /** Removes every cover override of the selected videos so they follow the default again (hand-picked frames stay). */
    fun bulkApplyDefault(paths: Collection<String>) {
        viewModelScope.launch {
            val videos = selectedVideos(paths)
            val n = services.artwork.clear(videos.map { com.deepak.videolibrary.artwork.ArtworkKeys.video(it.id) })
            notice = "Default applied to ${videos.size} videos ($n overrides removed)."
        }
    }

    /** Removes overrides and hand-picked frames of the selected videos. */
    fun bulkResetOverrides(paths: Collection<String>) {
        viewModelScope.launch {
            val videos = selectedVideos(paths)
            services.artwork.clear(videos.map { com.deepak.videolibrary.artwork.ArtworkKeys.video(it.id) })
            withContext(Dispatchers.IO) { com.deepak.videolibrary.thumbs.CustomThumbs.forget(services.artworkContext, videos.map { it.id }) }
            artwork.invalidate()
            notice = "Reset ${videos.size} videos."
        }
    }

    // ---- Downloads to this device ----
    private val downloadDao = com.deepak.videolibrary.downloads.DownloadStore.dao(app)

    /** Recent downloads, newest first, with live progress. */
    val downloads: StateFlow<List<com.deepak.videolibrary.downloads.DownloadItem>> = downloadDao.observeRecent().state(emptyList())

    /** The saved server this screen works with; downloads of other servers wait until it is selected again. */
    val currentLibraryId: String get() = services.libraryId

    private fun queueDownloads(items: List<com.deepak.videolibrary.downloads.DownloadItem>, what: String) {
        if (items.isEmpty()) {
            notice = "Nothing to download in $what."
            return
        }
        viewModelScope.launch {
            val pending = withContext(Dispatchers.IO) {
                val resolver = getApplication<android.app.Application>().contentResolver
                items.filter { item ->
                    val previous = downloadDao.completedAt(item.libraryId, item.sourcePath, item.targetFolder)
                    val accessible = previous?.uri?.let { saved ->
                        runCatching { resolver.openFileDescriptor(android.net.Uri.parse(saved), "r")?.use { descriptor ->
                            descriptor.statSize >= 0 && descriptor.statSize == previous?.size && (item.size <= 0 || item.size == previous?.size)
                        } == true }.getOrDefault(false)
                    } ?: false
                    !accessible
                }.also { remaining -> remaining.chunked(500).forEach { downloadDao.insertAll(it) } }
            }
            if (pending.isNotEmpty()) com.deepak.videolibrary.downloads.DownloadWorker.enqueue(getApplication())
            if (pending.isEmpty()) {
                notice = "These files are already downloaded. Existing files stay in their original location."
                return@launch
            }
            notice = com.deepak.videolibrary.downloads.DownloadWords.queued(
                pending.size, com.deepak.videolibrary.downloads.DownloadPaths.ROOT,
                com.deepak.videolibrary.downloads.DownloadPrefs.mayDownload(getApplication()),
            )
        }
    }

    private fun downloadItem(path: String, targetFolder: String, size: Long = 0) = com.deepak.videolibrary.downloads.DownloadItem(
        libraryId = services.libraryId,
        sourcePath = path.trim('/'),
        name = path.trim('/').substringAfterLast('/'),
        targetFolder = targetFolder,
        size = size,
    )

    /** Single files or a selection of files (videos or File Explorer files). */
    fun downloadFiles(paths: Collection<String>) {
        viewModelScope.launch {
            val known = withContext(Dispatchers.IO) { paths.toList().chunked(500).flatMap { dao.videosByPaths(it) } }.associateBy { it.relativePath }
            queueDownloads(paths.distinct().map { downloadItem(it, "", known[it]?.size ?: 0L) }, "the selection")
        }
    }

    /** A whole folder on the server, with everything inside it and its sub-folders. */
    fun downloadDirectory(path: String) {
        // A server-only library (Phase 4C) has no drive settings: its folders are listed from the library.
        if (settingsStore.loadProfile() == null && !serverOnlyLibrary()) {
            notice = "Enter the server address and share name in Settings first."
            return
        }
        notice = "Preparing download of ${path.substringAfterLast('/')}…"
        viewModelScope.launch {
            try {
                val files = drive.filesBeneath(path, MAX_DOWNLOAD_FILES)
                queueDownloads(
                    files.map { (file, size) -> downloadItem(file, com.deepak.videolibrary.downloads.DownloadPaths.folderTarget(path, file), size) },
                    path.substringAfterLast('/').ifEmpty { "this folder" },
                )
                if (files.size >= MAX_DOWNLOAD_FILES) notice = "Only the first $MAX_DOWNLOAD_FILES files were added. Download sub-folders separately for the rest."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = "Could not read the folder: ${SmbErrors.describe(e)}"
            }
        }
    }

    /** A virtual folder: its videos, saved into a device folder with the same name. */
    fun downloadVirtualFolder(name: String) {
        viewModelScope.launch {
            val rows = stateDao.videoList(LibraryQueries.videos(LibraryScope(namespace.value, group = name)))
            queueDownloads(rows.map { downloadItem(it.relativePath, com.deepak.videolibrary.downloads.DownloadPaths.cleanFolder(name), it.size) }, name)
        }
    }

    /** A custom (matching) folder: its videos, saved into a device folder with the same name. */
    fun downloadMatchingFolder(folder: MatchFolderEntity) {
        viewModelScope.launch {
            val rows = stateDao.videoList(LibraryQueries.videos(LibraryScope(namespace.value, match = folder.takeIf { it.sourcePath == null }?.term, sourcePath = folder.sourcePath, includeSubfolders = folder.includeSubfolders)))
            queueDownloads(rows.map { downloadItem(it.relativePath, com.deepak.videolibrary.downloads.DownloadPaths.cleanFolder(folder.name), it.size) }, folder.name)
        }
    }

    /** An own custom folder: every video in its folders and its single files, saved into a folder of its name. */
    fun downloadOwnFolder(folder: OwnFolder) {
        viewModelScope.launch {
            val rows = stateDao.videosIn(ownFolderVideos(folder))
            queueDownloads(rows.map { downloadItem(it.relativePath, com.deepak.videolibrary.downloads.DownloadPaths.cleanFolder(folder.name), it.size) }, folder.name)
        }
    }

    private val downloadQueue = com.deepak.videolibrary.downloads.DownloadQueue(downloadDao, app.contentResolver)

    fun cancelDownload(id: Long) { viewModelScope.launch { downloadQueue.cancel(id) } }
    fun cancelAllDownloads() { viewModelScope.launch { downloadQueue.cancelAll() } }
    fun retryDownload(id: Long) {
        viewModelScope.launch {
            if (downloadQueue.retry(id)) com.deepak.videolibrary.downloads.DownloadWorker.enqueue(getApplication())
        }
    }
    fun removeDownload(id: Long) { viewModelScope.launch { downloadQueue.remove(id) } }
    fun clearCompletedDownloads() { viewModelScope.launch { downloadDao.clearCompleted() } }

    /** The Downloads page is open (kept for the session, so leaving and coming back returns to it). */
    var downloadsOpen by mutableStateOf(false)
    fun openDownloads() { downloadsOpen = true }

    /** Files downloaded at the same time (1 to 4). */
    var downloadParallel by mutableIntStateOf(com.deepak.videolibrary.downloads.DownloadPrefs.parallel(app))
        private set

    fun updateDownloadParallel(value: Int) {
        val clean = value.coerceIn(com.deepak.videolibrary.downloads.DownloadPrefs.MIN_PARALLEL, com.deepak.videolibrary.downloads.DownloadPrefs.MAX_PARALLEL)
        downloadParallel = clean
        com.deepak.videolibrary.downloads.DownloadPrefs.setParallel(getApplication(), clean)
    }

    /** "Download films only over Wi-Fi" (D-214). */
    var downloadsOnlyOverWifi by mutableStateOf(com.deepak.videolibrary.downloads.DownloadPrefs.onlyOverWifi(app))
        private set

    fun updateDownloadsOnlyOverWifi(on: Boolean) {
        downloadsOnlyOverWifi = on
        com.deepak.videolibrary.downloads.DownloadPrefs.setOnlyOverWifi(getApplication(), on)
        com.deepak.videolibrary.downloads.DownloadWorker.restart(getApplication())
    }

    /** Starts the queue again (after switching back to a server, or when it stopped on a network problem). */
    fun resumeDownloads() = com.deepak.videolibrary.downloads.DownloadWorker.enqueue(getApplication())

    fun coverKey(name: String, count: Int, done: Int, modified: Long = 0) = artwork.key(name,count,done,modified)
    fun cachedCover(key: String): File? = artwork.cached(key)

    /**
     * Extra cover sleeves for a visible Sugar Pop collection. Respect folder overrides and use only
     * existing, visible library entries. The limited query applies the same hidden-item filters as
     * the normal grid. A virtual subgroup may already have the matching rows in memory.
     */
    internal suspend fun folderSleeves(
        identity: String,
        scope: LibraryScope? = null,
        rows: List<VideoEntity> = emptyList(),
    ): List<File> = withContext(Dispatchers.IO) {
        val art = services.artwork
        if (art.effectiveRow(identity)?.manual == true ||
            art.decideFolder(identity).source != com.deepak.videolibrary.artwork.ArtworkSource.LEGACY ||
            services.sceneMetadataPreferences.settings.value.folderChoice(identity) !=
                com.deepak.videolibrary.metadata.FolderCoverChoice.ORIGINAL
        ) return@withContext emptyList()
        val videos = if (scope == null) rows.take(4) else stateDao.videoList(LibraryQueries.batch(scope, limit = 4))
        videos.asSequence().mapNotNull { videoArtwork(it) }
            .filter { it.isFile && !it.name.endsWith(".gif", ignoreCase = true) && !it.name.contains(".strip") }
            .distinct().take(3).toList() // The pocket drops the main image before picking two.
    }

    suspend fun coverFor(group: String, key: String): File? = artwork.cover("virtual:$group",key,LibraryScope(namespace.value,group=group))
    suspend fun originalCover(path: String, key: String): File? = artwork.cover("original:$path",key,LibraryScope(namespace.value,directory=path,subtree=true))

    fun startThumbnails() {
        // Phase 4C (D-132): a server-only library's pictures come from the server; there is no drive to make them from.
        if (serverOnlyLibrary()) {
            notice = "Pictures come from SkyWing Server."
            return
        }
        if (settingsStore.loadProfile() == null) {
            notice = "Enter the server address and share name in Settings first."
            return
        }
        ThumbnailWorker.enqueue(getApplication(), services.libraryId, manual = true)
    }

    fun retryFailedThumbnails() {
        updateDismissedFailures { emptySet() }
        viewModelScope.launch {
            com.deepak.videolibrary.thumbs.ThumbnailRetries(getApplication()).clearAll()
            dao.resetFailedThumbs()
            startThumbnails()
        }
    }

    /** Deletes cached thumbnails and covers only. Nothing on the SMB drive is touched. */
    var artworkMaintenance by mutableStateOf(false)
        private set
    fun clearThumbnailCache() {
        if(artworkMaintenance) return
        artworkMaintenance = true
        viewModelScope.launch {
            try {
            ThumbnailWorker.cancel(getApplication())
            artwork.clear()
            notice = "Artwork cache cleared. Make missing thumbnails when ready."
            } catch(e: CancellationException) { throw e } catch(_: Exception) { notice = "Could not clear artwork. Check free space and try again." }
            finally { artworkMaintenance = false }
        }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val old = app.getSharedPreferences("player_prefs", Application.MODE_PRIVATE)
            try {
                if (!old.getBoolean("database_history_imported_v3", false)) {
                    val rows = stateDao.legacyVideos().associateBy { it.id }
                    val paths = old.all.keys
                        .filter { it.startsWith("resume_path_") }
                        .map { it.removePrefix("resume_path_") }
                        .toMutableSet()
                    paths.addAll(rows.values.filter { old.contains("resume_${it.id}") }.map { it.relativePath })
                    val byPath = rows.values.associateBy { it.relativePath }
                    stateDao.importProgress(
                        paths.map { path ->
                            PlaybackStateEntity(
                                namespace.value,
                                path,
                                old.getLong("resume_path_$path", old.getLong("resume_${byPath[path]?.id ?: 0}", 0)),
                                old.getLong("duration_path_$path", 0),
                                old.getBoolean("hide_continue_$path", false),
                                0,
                            )
                        },
                    )
                    val editor = old.edit().putBoolean("database_history_imported_v3", true)
                    old.all.keys
                        .filter {
                            it.startsWith("resume_") || it.startsWith("duration_path_") || it.startsWith("hide_continue_")
                        }.forEach { editor.remove(it) }
                    editor.apply()
                }
            } catch (
                e: CancellationException,
            ) {
                throw e
            } catch (
                e: Exception,
            ) {
                AppDiagnostics.record(app, "migration", "history_import_failed_${e.javaClass.simpleName}")
                notice =
                    "Playback history import failed. Old history was retained; try restarting the app."
            } finally {
                storageReady.value = true
            }
        }
        // Pick up any thumbnails still waiting from an earlier session.
        viewModelScope.launch {
            if (settingsStore.loadProfile() != null && dao.countThumbs("PENDING") > 0) {
                ThumbnailWorker.enqueue(getApplication(), services.libraryId)
            }
        }
    }

    // ---- scanning ----

    val session: StateFlow<ScanSessionEntity?> = dao.observeLatestSession().state(null)
    val pendingDirs: StateFlow<Int> = dao.observePendingCount().state(0)

    val errors: StateFlow<List<ScanErrorEntity>> =
        session
            .flatMapLatest { s -> if (s == null) flowOf(emptyList()) else dao.observeErrors(s.id) }
            .state(emptyList())

    val scanActive: StateFlow<Boolean> =
        WorkManager
            .getInstance(app)
            .getWorkInfosForUniqueWorkFlow(ScanWorker.name(services.libraryId))
            .map { infos ->
                infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
            }.state(false)

    init {
        // After every scan, videos that came back get their chosen thumbnails and covers again.
        viewModelScope.launch {
            var wasActive = false
            scanActive.collect { active ->
                if (wasActive && !active) {
                    withContext(Dispatchers.IO) { runCatching { com.deepak.videolibrary.thumbs.KeptArtwork.reconcile(getApplication(), services) } }
                    coverRevision++
                }
                wasActive = active
            }
        }
    }

    var notice by mutableStateOf<String?>(null)
        private set

    /** How much of this device's watch history the first sync with the server sent, until it was shown (Phase 4B). */
    val historyNotice: StateFlow<String?> get() = services.serverAttachment.historyNotice

    /** Shows it as a notice, once; the app's frame asks for that when nothing covers the notices. */
    fun showHistoryNotice() {
        historyNotice.value?.let { notice = it }
        services.serverAttachment.historyNoticeSeen()
    }

    /** What to say about the folders all devices share (Phase 6C), until it was read. */
    val foldersNotice: StateFlow<String?> get() = services.serverAttachment.foldersNotice
    fun closeFoldersNotice() = services.serverAttachment.foldersNoticeSeen()

    /** A saved password that this phone can no longer read (see [SettingsStore.savedPasswordUnreadable]). */
    val savedPasswordUnreadable: Boolean get() = settingsStore.savedPasswordUnreadable

    init {
        if (settingsStore.savedPasswordUnreadable) {
            notice = "Your saved password couldn't be read on this phone (this can happen after a restore or a lock screen change). Enter it again in Settings > Network drive."
        }
    }

    /** While attached, the review list of [group] (`scene`, `portrait`, `movie`) comes from the server (Phase 3B); else null. */
    internal fun reviewSource(group: String): ReviewSource? = services.server?.review(group)

    /** While attached, the review pop-up counts what the artwork feed said waits on the server (Phase 3B); else null. */
    fun serverReviewCounts(): com.skywing.api.ReviewCounts? = services.server?.attachment?.reviewCounts()

    /** The server's review counts as each sync brings them; null while not attached (device check, 2026-12-14). */
    fun serverReviewCountsFlow(): StateFlow<com.skywing.api.ReviewCounts>? = services.server?.attachment?.reviewCountsFlow

    /** "Choose cover image from my phone" in the scene review while attached: the film's frame; null when it worked. */
    internal suspend fun chooseReviewFrame(row: ReviewRow, picture: android.graphics.Bitmap): String? {
        val server = services.server ?: return "This library is not using SkyWing Server."
        val itemId = row.video?.serverId ?: return "This file is not on SkyWing Server yet."
        server.choiceWriter.frame(itemId, picture)
        artwork.invalidate()
        return null
    }

    /**
     * While attached and [key] is a server folder or name: whether it is marked organized (its covers stay as they
     * are); null when the menu item is not shown (Phase 3B, D-110).
     */
    fun organizedState(key: String): Boolean? {
        val art = services.server?.artwork ?: return null
        art.ownerOf(key, null) ?: return null
        return art.organized(key) ?: false
    }

    /** "Mark as organized" / "Mark as not organized" on a folder or name, at the server. */
    fun setOrganized(key: String, on: Boolean) {
        val server = services.server ?: return
        val owner = server.artwork.ownerOf(key, null) ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { server.artworkApi.setOrganized(owner.kind, owner.id, on, System.currentTimeMillis()) }
            notice = when (result) {
                is com.skywing.client.connect.ApiResult.Ok -> {
                    com.deepak.videolibrary.server.ServerSyncWorker.enqueue(getApplication(), services.libraryId)
                    if (on) "Marked as organized." else "Marked as not organized."
                }
                com.skywing.client.connect.ApiResult.Unreachable -> com.deepak.videolibrary.server.NEEDS_SERVER
                else -> com.deepak.videolibrary.server.adminProblem(result) ?: com.deepak.videolibrary.server.NEEDS_SERVER
            }
        }
    }

    /** Raised each time a server scan is asked for, so the Sync screen follows it again. */
    var serverScanRequests by mutableIntStateOf(0)
        private set

    fun startScan(mode: ScanMode) {
        val server = services.server
        if (server != null) {
            // Attached: the server scans (doc 06 section 4); resume, retry and the empty-drive check are the server's.
            if (mode != ScanMode.INITIAL && mode != ScanMode.REFRESH) return
            viewModelScope.launch {
                val result = withContext(Dispatchers.IO) { server.library.scan() }
                notice = if (result is com.skywing.client.connect.ApiResult.Ok) null else com.deepak.videolibrary.server.scanNotStarted(result)
                serverScanRequests++
            }
            return
        }
        if (settingsStore.loadProfile() == null) {
            notice = "Enter the server address and share name in Settings first."
            return
        }
        viewModelScope.launch {
            val reason = withContext(Dispatchers.IO) {
                when {
                    mode == ScanMode.RESUME && (dao.latestResumableSession() == null || dao.pendingCountNow() == 0) -> "There is no interrupted scan to resume. Use Scan now instead."
                    mode == ScanMode.RETRY &&
                        (
                            dao.latestSession()?.let {
                                dao.errorDirPaths(it.id).isNotEmpty()
                            } != true
                        ) -> "There are no failed folders to retry."
                    else -> null
                }
            }
            notice = reason
            if (reason == null) ScanWorker.enqueue(getApplication(), mode, libraryId = services.libraryId, manual = true)
        }
    }

    fun confirmEmptyLibrary(sessionId: Long) {
        viewModelScope.launch {
            val cleared=services.scanRepository.confirmEmpty(sessionId)
            if(cleared)artwork.invalidate()
            notice=if(cleared) "Missing entries removed from the index. Files on your drive were kept." else "The scan changed. Check its current results before clearing entries."
        }
    }
    fun stopScan() {
        ScanWorker.cancel(getApplication())
        ThumbnailWorker.cancel(getApplication())
    }

    var groupingRule by mutableStateOf(settingsStore.groupingRule(settings))
        private set
    fun updateGrouping(rule: com.deepak.videolibrary.scan.GroupingRule) {
        settingsStore.saveGrouping(settings, rule)
        groupingRule = rule
        // Attached: the naming rule is part of the library's scope, so the sync job resyncs with it (D-081).
        if (services.server != null) ServerSyncWorker.enqueue(getApplication(), services.libraryId) else startScan(ScanMode.REFRESH)
    }
    private fun backup() = LibraryBackup(services.db, services.libraryId, namespace.value, services.folders)

    /** Runs [restore]; the folders it makes get the covers kept under their names, and what they show is scanned. */
    private suspend fun restoreFolders(restore: suspend () -> Int): Int {
        val before = (services.folders.virtualNow().map { it.id } + services.folders.customNow().map { it.id }).toSet()
        val skipped = restore()
        val virtual = services.folders.virtualNow()
        val custom = services.folders.customNow()
        virtual.filter { it.id !in before }.forEach { restoreCover(savedCoverKey("vset", it.name), virtualSetKey(it.id)) }
        custom.filter { it.id !in before }.forEach { restoreCover(savedCoverKey("own", it.name), ownFolderKey(it.id)) }
        restoreSavedMatchCovers()
        val members = virtual.map { it.members() } + custom.map { it.members() }
        scanMembersIfNeeded(FolderMembers(members.flatMap { it.folders }.distinct(), members.flatMap { it.files }.distinct()))
        return skipped
    }

    fun exportLibrary(uri: android.net.Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val text = backup().export()
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(text) }
                }
                notice = "Library organization and history exported. Passwords are excluded."
            } catch(e: CancellationException) { throw e } catch (_: Exception) { notice = "Could not export the library." }
        }
    }
    fun importLibrary(uri: android.net.Uri) {
        viewModelScope.launch {
            try {
                val skipped = withContext(Dispatchers.IO) {
                    val bytes = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { input ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while(true) { val n=input.read(buffer); if(n<0)break; require(output.size()+n <= 10*1024*1024); output.write(buffer,0,n) }
                        output.toByteArray()
                    }
                    restoreFolders { backup().restore(bytes.toString(Charsets.UTF_8)) }.also {
                        // Attached: the restored file and folder hides (D-082) and positions (Phase 4B) go up to the server too.
                        services.server?.let { server ->
                            server.hideWriter.queueAllHides()
                            ServerSyncWorker.enqueue(getApplication(), services.libraryId)
                        }
                    }
                }
                artwork.invalidate()
                notice = if(skipped==0) "Library restored." else "Library restored. $skipped assignments need their videos scanned before restoring again."
            } catch(e: CancellationException) { throw e } catch (_: Exception) { notice = "Could not restore. Use a valid backup for this server, account and starting folder." }
        }
    }

    /** When the folders were put aside before all devices shared them (Phase 6C), the first time first. */
    fun foldersCopiesMadeAt(): List<Long> = services.foldersCopy.madeAt()

    /** Whether the library's folders are other devices' too. */
    val foldersShared: Boolean get() = services.server != null

    /** Brings the folders back as they were then; nothing that is there now goes. */
    fun putFoldersBack(madeAt: Long) {
        viewModelScope.launch {
            notice = try {
                withContext(Dispatchers.IO) { restoreFolders { backup().restore(services.foldersCopy.text(madeAt), foldersOnly = true) } }
                artwork.invalidate()
                "The folders from before sharing are back."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Could not bring the folders back."
            }
        }
    }
    fun dismissNotice() {
        notice = null
    }

    var discoveredHosts by mutableStateOf<List<String>>(emptyList())
        private set
    var discoveryRunning by mutableStateOf(false)
        private set

    var discoveryMessage by mutableStateOf("Connect to Wi-Fi, then search for SMB servers.")
        private set

    fun discoverHosts() {
        if (discoveryRunning) return
        discoveryRunning = true
        viewModelScope.launch {
            try {
                val result = com.deepak.videolibrary.smb.LanDiscovery
                    .find(getApplication(), settings.host)
                discoveredHosts = result.hosts
                discoveryMessage = result.description
            } catch (e: Exception) {
                discoveredHosts = emptyList()
                discoveryMessage = "Discovery failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                discoveryRunning = false
            }
        }
    }

    // ---- Read/write SMB explorer (paths are relative to share root) ----
    private val explorer = ExplorerController(viewModelScope, drive)
    val explorerPath get() = explorer.explorerPath
    val explorerEntries get() = explorer.explorerEntries
    /** The explorer shows the saved library's folders and videos, not the drive itself. */
    val explorerSaved get() = explorer.explorerSaved
    val explorerBusy get() = explorer.explorerBusy
    var explorerMessage: String?
        get() = explorer.explorerMessage
        private set(value) { explorer.explorerMessage = value }
    var explorerClipboard by mutableStateOf<Triple<String, Boolean, Boolean>?>(null)
        private set
    var explorerQuery: String
        get() = explorer.explorerQuery
        set(value) { explorer.explorerQuery = value }
    val explorerHits get() = explorer.explorerHits
    val explorerSearching get() = explorer.explorerSearching
    val explorerSearchMessage get() = explorer.explorerSearchMessage
    val explorerFocusPath get() = explorer.explorerFocusPath
    fun stopExplorerSearch() = explorer.stopExplorerSearch()
    fun searchExplorer(query: String, path: String) = explorer.searchExplorer(query,path)
    fun browse(path: String = explorerPath, focus: String? = null) = explorer.browse(path,focus)

    /** Read-only display string. No credentials are included. */
    fun originalVideoLocation(relativePath: String): String {
        val profile = settingsStore.loadProfile() ?: return relativePath
        val parts = listOf(profile.host, profile.share, relativePath)
            .filter { it.isNotBlank() }
        return "\\\\" + parts.joinToString("\\") { it.trim('/', '\\').replace('/', '\\') }
    }

    fun stageExplorer(path: String, directory: Boolean, cut: Boolean) {
        clipboardBatch = emptyList()
        explorerClipboard = Triple(path, directory, cut)
        notice = if (cut) "Cut: ${path.substringAfterLast('/')}" else "Copied: ${path.substringAfterLast('/')}"
        explorerMessage = if (cut) "Ready to move: $path" else "Ready to copy: $path"
    }

    fun pasteExplorer() = pasteInto(explorerPath)

    fun renameOriginal(path: String, newName: String, directory: Boolean = false) {
        if (!fileActionsAllowed()) return
        val clean = newName.trim()
        if (clean.isBlank() || clean == "." || clean == ".." || '/' in clean || '\\' in clean) {
            notice = "Invalid file name"
            return
        }
        val dest = listOf(path.substringBeforeLast('/', ""), clean).filter(String::isNotBlank).joinToString("/")
        TransferWorker.enqueue(getApplication(), "MOVE", path, dest, directory, namespace.value, services.libraryId)
        notice = "Rename queued. Existing artwork and playback history will follow the file."
    }
    fun deleteOriginal(path: String, directory: Boolean) {
        if (!fileActionsAllowed()) return
        TransferWorker.enqueue(getApplication(), "DELETE", path, "", directory, namespace.value, services.libraryId)
        notice = "Delete queued."
    }

    // ---- settings ----

    var testState by mutableStateOf<TestState>(TestState.Idle)
        private set

    fun saveSettings(s: SmbSettings) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { settingsStore.save(s) }
            } catch (
                e: CancellationException,
            ) {
                throw e
            } catch (
                _: Exception,
            ) {
                notice = "Could not save connection securely. Existing settings were kept. Please try again."
                return@launch
            }
            if (com.deepak.videolibrary.settings.LibraryIdentity.of(s) != services.libraryId) {
                clearClipboard(); clearSelection()
                com.deepak.videolibrary.settings.SettingsStore.revision.value++
                return@launch
            }
            settings = settingsStore.load().let { saved ->
                // Keep what was typed in the form even if the password is not persisted.
                saved.copy(password = s.password)
            }
            namespace.value = connectionKey(settings)
            originalPath = settings.rootPath.trim('/')
            notice = "Connection saved."
            if (com.deepak.videolibrary.settings.LibraryIdentity.of(settings) != services.libraryId) {
                com.deepak.videolibrary.settings.SettingsStore.revision.value++
            }
        }
    }

    fun testConnection(s: SmbSettings) {
        if (s.host.isBlank() || s.share.isBlank()) {
            testState = TestState.Failure("Enter the server address and share name first.")
            return
        }
        testState = TestState.Running
        viewModelScope.launch {
            testState = try {
                val count = withContext(Dispatchers.IO) {
                    SmbConnection(settingsStore.toProfile(s)).use { conn ->
                        conn.open()
                        conn.list(SettingsStore.normalizeRoot(s.rootPath)).size
                    }
                }
                TestState.Success("Connected. Found $count items in the starting folder.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TestState.Failure(SmbErrors.describe(e))
            }
        }
    }
}

/** How long a save on the server's side waits for the one-time import of an old version's history. */
private const val STORAGE_WAIT_MS = 10_000L

/** A cover is built from a few thumbnails, so a long subfolder is sampled to stay within SQLite's parameter limit. */
private const val COVER_SAMPLE = 300

/** Frames in a moving cover made from a video, and how many videos a collage can be chosen from. */
private const val COLLAGE_CHOICES = 300

/** A single folder download adds at most this many files, so a mistaken tap on the share root stays manageable. */
private const val MAX_DOWNLOAD_FILES = 5000

/** Stored-name keys of the Folders tabs (never valid drive paths) and their default names. */
private val SECTION_KEYS = listOf("::section:custom", "::section:virtual", "::section:original")
internal val SECTION_DEFAULTS = listOf("Custom folders", "Virtual folders", "Original folders")
