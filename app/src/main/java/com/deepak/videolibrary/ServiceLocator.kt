package com.deepak.videolibrary

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import com.deepak.videolibrary.data.*
import com.deepak.videolibrary.scan.ScanRepository
import com.deepak.videolibrary.settings.*
import com.deepak.videolibrary.thumbs.*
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
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build()
    val virtualSets = VirtualSetStore(context)
    /** Custom folders of videos a scan removed, given back when the file returns (renamed, moved back, re-cased). */
    val keptAssignments = KeptAssignments(File(artworkContext.filesDir, "kept-assignments.json"))
    val scanRepository = ScanRepository(
        db,
        context.getSharedPreferences("scan-owners-$libraryId", Context.MODE_PRIVATE),
        { key -> virtualSets.load(key).flatMap { set -> set.folders + set.files.map { it.substringBeforeLast('/', "") } }.distinct() },
        keptAssignments,
    )
    val thumbnails = ThumbnailGenerator(artworkContext, db)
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
    val performerSearch = com.deepak.videolibrary.artwork.online.PerformerSearch.default(providerKeys, sceneMetadataPreferences)
    val portraitFetcher = com.deepak.videolibrary.artwork.PortraitFetcher(context, artwork, performerSearch, sceneMetadataPreferences)

    companion object {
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
            return instances.getOrPut(id) { ServiceLocator(app, id, settings) }
        }
    }
}
