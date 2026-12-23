package com.deepak.videolibrary.metadata

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.deepak.videolibrary.data.VideoEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Independent, per-library preferences. Scene metadata never changes the artwork or virtual-folder tables. */
enum class PosterMode(val label: String) {
    AUTOMATIC("Automatic: verified matches"),
    REVIEW_FIRST("Review first"),
    DISABLED("Disabled"),
}

/**
 * One independently saved choice for each folder section.
 * ORIGINAL leaves the existing cover system alone; it does not clear hand-picked covers.
 */
enum class FolderCoverChoice(val label: String) {
    ORIGINAL("Original / existing cover"),
    PERFORMER("Performer portrait"),
    SCENE("Scene poster"),
    MOVIE("Full movie poster"),
}

data class SceneMetadataSettings(
    val enabled: Boolean = true,
    val primary: String = STASHDB,
    /**
     * Whose scene a film gets on the server when both services know it (Phase 6C, D-202): [TPDB] or [STASHDB]. Null while
     * no server says so; it is the server's alone and never saved on the device, whose own scenes come from ThePornDB.
     */
    val scenesFirst: String? = null,
    val automatic: Boolean = true,
    val phash: Boolean = false,
    /** Match by file name only: no part of any video is read from the drive, so it stays asleep. */
    val nameOnly: Boolean = false,
    val reviewUncertain: Boolean = true,
    val allowedOnlineLookup: Boolean = false,
    val posterMode: PosterMode = PosterMode.AUTOMATIC,
    val videoPosters: Boolean = true,
    /**
     * The folder sections ([SECTION_ORIGINAL], [SECTION_VIRTUAL], [SECTION_CUSTOM]) that get full movie posters, and
     * those that get performer portraits (4 Nov 2026). Empty for a new install; an update keeps what the app did
     * before (movie posters in Original folders, portraits in Virtual folders).
     */
    val movieSections: Set<String> = emptySet(),
    val portraitSections: Set<String> = emptySet(),
    val folderPosters: Boolean = false,
    val originalFolderCover: FolderCoverChoice = FolderCoverChoice.ORIGINAL,
    val customFolderCover: FolderCoverChoice = FolderCoverChoice.ORIGINAL,
    val virtualFolderCover: FolderCoverChoice = FolderCoverChoice.ORIGINAL,
    val generatedFolderCover: FolderCoverChoice = FolderCoverChoice.ORIGINAL,
    /** Virtual Set name-generated folder portraits are separate from other generated folders. */
    val virtualGeneratedFolderCover: FolderCoverChoice = FolderCoverChoice.PERFORMER,
    /** The videos inside only Virtual Set generated folders may show scene art independently. */
    val virtualGeneratedVideoScenes: Boolean = true,
) {
    companion object {
        const val STASHDB = "stashdb"
        // Separate from the removed artwork provider's legacy key, which is intentionally cleared.
        const val TPDB = "stashbox_tpdb"
        const val SECTION_ORIGINAL = "original"
        const val SECTION_VIRTUAL = "virtual"
        const val SECTION_CUSTOM = "custom"
    }

    /** Scenes, movie posters and scene matching use ThePornDB only. StashDB is kept for performer portraits. */
    fun sceneProviders(): List<String> = listOf(TPDB)

    /** Order for performer portraits (the provider you prefer first). */
    fun providers(): List<String> = if (primary == TPDB) listOf(TPDB, STASHDB) else listOf(STASHDB, TPDB)

    /** Movie posters are on for at least one section. */
    val moviePosters: Boolean get() = movieSections.isNotEmpty()

    /** Performer portraits are wanted in at least one section (they also need their own consent in Artwork). */
    val portraitsWanted: Boolean get() = portraitSections.isNotEmpty()

    fun moviesFor(identity: String) = sectionOf(identity)?.let { it in movieSections } == true
    fun portraitsFor(identity: String) = sectionOf(identity)?.let { it in portraitSections } == true

    /**
     * What a folder's automatic cover is, by the sections chosen in Settings > Artwork > Automatic artwork. A folder
     * whose section has both gets its movie poster when one is found, otherwise the portrait. Folders you named
     * yourself at the top of Virtual folders get nothing automatic. Scene posters belong to each video.
     */
    fun folderChoice(identity: String): FolderCoverChoice = when {
        moviesFor(identity) -> FolderCoverChoice.MOVIE
        portraitsFor(identity) -> FolderCoverChoice.PERFORMER
        else -> FolderCoverChoice.ORIGINAL
    }

    fun needsFolderScenePosters() = false

    fun needsMoviePosters() = moviePosters
}

/** Original, Virtual or Custom folders, by a folder's artwork key; null for keys that never get automatic covers. */
fun sectionOf(identity: String): String? = when {
    identity.startsWith("original:") -> SceneMetadataSettings.SECTION_ORIGINAL
    // A Virtual folder's generated subfolders ("vset:<id>:<name>"), not the folder you named yourself.
    identity.startsWith("vset:") -> if (identity.removePrefix("vset:").contains(':')) SceneMetadataSettings.SECTION_VIRTUAL else null
    identity.startsWith("own:") || identity.startsWith("match:") || identity.startsWith("virtual:") -> SceneMetadataSettings.SECTION_CUSTOM
    else -> null
}

class SceneMetadataPreferences(context: Context, libraryId: String) {
    private val prefs = context.applicationContext.getSharedPreferences("scene-metadata-$libraryId", Context.MODE_PRIVATE)

    /**
     * A new install (never updated): the automatic artwork choices start off. An app that was already installed keeps
     * what it did before. Decided once and saved, so a later update doesn't change it.
     */
    private val newInstall: Boolean = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.firstInstallTime == info.lastUpdateTime
    }.getOrDefault(false)
    private val state = MutableStateFlow(read())

    /** What the app uses: the device's own, or while attached the server's shared row over it (Phase 3B, D-107). */
    private val shown = MutableStateFlow(state.value)
    val settings: kotlinx.coroutines.flow.StateFlow<SceneMetadataSettings> = shown.asStateFlow()

    private fun read() = SceneMetadataSettings(
        enabled = prefs.getBoolean("enabled", true),
        primary = prefs.getString("primary", SceneMetadataSettings.STASHDB)
            ?.takeIf { it == SceneMetadataSettings.TPDB } ?: SceneMetadataSettings.STASHDB,
        automatic = true,
        phash = prefs.getBoolean("phash", false),
        nameOnly = prefs.getBoolean("name_only", false),
        reviewUncertain = prefs.getBoolean("review_uncertain", true),
        allowedOnlineLookup = prefs.getBoolean("online_consent", false),
        // Confirmed scene posters are always applied automatically; there is no approval step or off switch.
        posterMode = PosterMode.AUTOMATIC,
        videoPosters = if (prefs.contains("video_posters")) prefs.getBoolean("video_posters", true)
            else (!newInstall).also { prefs.edit().putBoolean("video_posters", it).apply() },
        movieSections = sections("movie_sections") {
            if (prefs.getBoolean("movie_posters", true)) setOf(SceneMetadataSettings.SECTION_ORIGINAL) else emptySet()
        },
        portraitSections = sections("portrait_sections") { setOf(SceneMetadataSettings.SECTION_VIRTUAL) },
        folderPosters = prefs.getBoolean("folder_posters", false),
        originalFolderCover = savedChoice("original_folder_cover"),
        customFolderCover = savedChoice("custom_folder_cover"),
        virtualFolderCover = savedChoice("virtual_folder_cover"),
        generatedFolderCover = savedChoice("generated_folder_cover"),
        virtualGeneratedFolderCover = savedChoice("virtual_generated_cover", FolderCoverChoice.PERFORMER),
        virtualGeneratedVideoScenes = prefs.getBoolean("virtual_generated_video_scenes", true),
    )

    /** A saved set of sections; the first time, [before] (what the app did until now), or nothing on a new install. */
    private fun sections(key: String, before: () -> Set<String>): Set<String> {
        prefs.getStringSet(key, null)?.let { return it.toSet() }
        val first = if (newInstall) emptySet() else before()
        prefs.edit().putStringSet(key, first).apply()
        return first
    }

    private fun savedChoice(key: String, default: FolderCoverChoice = FolderCoverChoice.ORIGINAL): FolderCoverChoice =
        runCatching { FolderCoverChoice.valueOf(prefs.getString(key, default.name)!!) }
            .getOrDefault(default)

    /** The device's own settings, also while attached ("Use this device's artwork settings"). */
    val deviceSettings: kotlinx.coroutines.flow.StateFlow<SceneMetadataSettings> = state.asStateFlow()

    /** While attached and the server's row is known: where [update] sends a change instead of saving it here. */
    @Volatile var attachedUpdate: ((SceneMetadataSettings) -> Unit)? = null

    /** Shows [server] (the server's row over the device's own), or the device's own when null. */
    fun showServer(server: SceneMetadataSettings?) {
        shown.value = server ?: state.value
    }

    fun update(change: (SceneMetadataSettings) -> SceneMetadataSettings) {
        attachedUpdate?.let { send ->
            send(change(shown.value))
            return
        }
        updateDevice(change)
    }

    /** Saves a change of the device's own settings (what [update] does while not attached). */
    @Synchronized
    fun updateDevice(change: (SceneMetadataSettings) -> SceneMetadataSettings) {
        val s = change(state.value)
        val next = s.copy(primary = if (s.primary == SceneMetadataSettings.TPDB) s.primary else SceneMetadataSettings.STASHDB)
        prefs.edit()
            .putBoolean("enabled", next.enabled)
            .putString("primary", next.primary)
            .putBoolean("automatic", next.automatic)
            .putBoolean("phash", next.phash)
            .putBoolean("name_only", next.nameOnly)
            .putBoolean("review_uncertain", next.reviewUncertain)
            .putBoolean("online_consent", next.allowedOnlineLookup)
            .putString("poster_mode", next.posterMode.name)
            .putBoolean("video_posters", next.videoPosters)
            .putBoolean("movie_posters", next.moviePosters)
            .putStringSet("movie_sections", next.movieSections)
            .putStringSet("portrait_sections", next.portraitSections)
            .putBoolean("folder_posters", next.folderPosters)
            .putString("original_folder_cover", next.originalFolderCover.name)
            .putString("custom_folder_cover", next.customFolderCover.name)
            .putString("virtual_folder_cover", next.virtualFolderCover.name)
            .putString("generated_folder_cover", next.generatedFolderCover.name)
            .putString("virtual_generated_cover", next.virtualGeneratedFolderCover.name)
            .putBoolean("virtual_generated_video_scenes", next.virtualGeneratedVideoScenes)
            .apply()
        val showingDevice = shown.value == state.value
        state.value = next
        if (showingDevice || attachedUpdate == null) shown.value = next
    }
}

data class SceneMetadataRecord(
    val path: String,
    val size: Long,
    val modified: Long,
    val status: String,
    val result: String?,
    val suggestions: String?,
    val checked: Long,
)

/** A new SQLite database, so no migration or modifications to existing Room library/artwork schemas. */
class SceneMetadataStore(context: Context, libraryId: String) :
    SQLiteOpenHelper(context.applicationContext, "scene-metadata-$libraryId.db", null, 2) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE scene_metadata(path TEXT PRIMARY KEY NOT NULL, size INTEGER NOT NULL, modified INTEGER NOT NULL, status TEXT NOT NULL, result TEXT, suggestions TEXT, checked INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX idx_scene_metadata_status ON scene_metadata(status, checked)")
        createRejected(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createRejected(db)
    }

    /**
     * Scenes you rejected for a file (version 2). They never come back for that file: not from a manual re-search, a
     * folder "Fetch scenes", a change of provider, or an automatic match. Kept until the file's matches are cleared.
     */
    private fun createRejected(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS scene_rejected(path TEXT NOT NULL, provider TEXT NOT NULL, scene TEXT NOT NULL, PRIMARY KEY(path, provider, scene))")
    }

    private fun rememberRejected(path: String, provider: String, sceneId: String) {
        if (sceneId.isEmpty()) return
        writableDatabase.insertWithOnConflict(
            "scene_rejected", null,
            ContentValues().apply { put("path", path); put("provider", provider); put("scene", sceneId) },
            SQLiteDatabase.CONFLICT_IGNORE,
        )
    }

    /** "provider:sceneId" of every scene rejected for [path]. */
    @Synchronized
    fun rejectedIds(path: String): Set<String> {
        val ids = HashSet<String>()
        readableDatabase.query("scene_rejected", arrayOf("provider", "scene"), "path=?", arrayOf(path), null, null, null).use { c ->
            while (c.moveToNext()) ids += c.getString(0) + ":" + c.getString(1)
        }
        return ids
    }

    /** [suggestions] (a JSON array of {provider, scene}) without the scenes rejected for [path]. */
    fun withoutRejected(path: String, suggestions: String): org.json.JSONArray {
        val rejected = rejectedIds(path)
        val all = runCatching { org.json.JSONArray(suggestions) }.getOrDefault(org.json.JSONArray())
        val kept = org.json.JSONArray()
        for (i in 0 until all.length()) {
            val item = all.optJSONObject(i) ?: continue
            val key = item.optString("provider") + ":" + item.optJSONObject("scene")?.optString("id").orEmpty()
            if (key !in rejected) kept.put(item)
        }
        return kept
    }

    private val changes = MutableStateFlow(0)

    /** Goes up each time a result is saved or changed, so the app can notice when matches are waiting for review. */
    val revision = changes.asStateFlow()

    /** How many videos have matches waiting for your decision. */
    @Synchronized
    fun reviewCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM scene_metadata WHERE status='REVIEW'", null)
        .use { if (it.moveToFirst()) it.getInt(0) else 0 }

    @Synchronized
    fun get(path: String): SceneMetadataRecord? {
        readableDatabase.query("scene_metadata", null, "path=?", arrayOf(path), null, null, null).use { c ->
            return if (c.moveToFirst()) SceneMetadataRecord(
                c.getString(c.getColumnIndexOrThrow("path")),
                c.getLong(c.getColumnIndexOrThrow("size")),
                c.getLong(c.getColumnIndexOrThrow("modified")),
                c.getString(c.getColumnIndexOrThrow("status")),
                c.getString(c.getColumnIndexOrThrow("result")),
                c.getString(c.getColumnIndexOrThrow("suggestions")),
                c.getLong(c.getColumnIndexOrThrow("checked")),
            ) else null
        }
    }

    fun needsLookup(video: VideoEntity): Boolean {
        val row = get(video.relativePath) ?: return true
        if (row.size != video.size || row.modified != video.modified) return true
        return row.status == "RETRY" && System.currentTimeMillis() - row.checked > 60 * 60 * 1000L
    }

    @Synchronized
    fun save(video: VideoEntity, status: String, result: String? = null, suggestions: String? = null) {
        val values = ContentValues().apply {
            put("path", video.relativePath)
            put("size", video.size)
            put("modified", video.modified)
            put("status", status)
            put("result", result)
            put("suggestions", suggestions)
            put("checked", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("scene_metadata", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        changes.value += 1
    }

    @Synchronized
    fun review(limit: Int = 100): List<SceneMetadataRecord> {
        val result = ArrayList<SceneMetadataRecord>()
        readableDatabase.query("scene_metadata", arrayOf("path"), "status=?", arrayOf("REVIEW"), null, null, "checked DESC", limit.coerceIn(1, 200).toString()).use { c ->
            while (c.moveToNext()) get(c.getString(0))?.let(result::add)
        }
        return result
    }

    /**
     * Applies the automatic decision to scenes already waiting for review (found by an older build or before a rule
     * was added): an exact file-hash match, or a title that clearly is the file's, is confirmed. Anything unclear stays.
     * Returns how many were confirmed.
     */
    fun autoApplyPending(providerOrder: List<String>): Int {
        val paths = ArrayList<String>()
        synchronized(this) {
            readableDatabase.query("scene_metadata", arrayOf("path"), "status=?", arrayOf("REVIEW"), null, null, null).use { c ->
                while (c.moveToNext()) paths += c.getString(0)
            }
        }
        var applied = 0
        for (path in paths) {
            val record = get(path)?.takeIf { it.status == "REVIEW" } ?: continue
            val list = runCatching { org.json.JSONArray(record.suggestions ?: "[]") }.getOrDefault(org.json.JSONArray())
            val matches = (0 until list.length()).mapNotNull { index ->
                val item = list.optJSONObject(index) ?: return@mapNotNull null
                val scene = item.optJSONObject("scene") ?: return@mapNotNull null
                SceneMatch(item.optString("provider"), scene, item.optString("method"))
            }
            val chosen = SceneAutoMatch.choose(matches, path.substringAfterLast('/'), providerOrder) ?: continue
            approve(path, chosen.encoded().toString())
            applied++
        }
        return applied
    }

    /** Already approved matches can gain a poster when artwork is enabled later. */
    @Synchronized
    fun confirmed(limit: Int = 4000): List<SceneMetadataRecord> {
        val records = ArrayList<SceneMetadataRecord>()
        readableDatabase.query(
            "scene_metadata", arrayOf("path"), "status=?", arrayOf("CONFIRMED"),
            null, null, "checked DESC", limit.coerceIn(1, 5000).toString(),
        ).use { rows -> while (rows.moveToNext()) get(rows.getString(0))?.let(records::add) }
        return records
    }

    /** Reject just one inaccurate candidate, keeping other provider suggestions for the same file. */
    @Synchronized
    fun reject(path: String, providerId: String, sceneId: String) {
        val old = get(path) ?: return
        if (old.status != "REVIEW") return
        val current = runCatching { org.json.JSONArray(old.suggestions ?: "[]") }.getOrDefault(org.json.JSONArray())
        val remaining = org.json.JSONArray()
        for (i in 0 until current.length()) {
            val item = current.optJSONObject(i) ?: continue
            if (item.optString("provider") != providerId || item.optJSONObject("scene")?.optString("id") != sceneId) remaining.put(item)
            else rememberRejected(path, providerId, sceneId)
        }
        writableDatabase.execSQL(
            "UPDATE scene_metadata SET status=?, suggestions=? WHERE path=? AND status='REVIEW'",
            arrayOf(if (remaining.length() == 0) "DISMISSED" else "REVIEW", remaining.toString(), path),
        )
    }

    /**
     * Apply user-requested search results, without scenes you rejected for this file. Previously confirmed matches are
     * not overwritten. Returns how many suggestions were offered (0 when every result had been rejected before).
     */
    @Synchronized
    fun offerAlternatives(path: String, suggestions: String): Int {
        val row = get(path) ?: return 0
        if (row.status == "CONFIRMED") return 0
        val kept = withoutRejected(path, suggestions)
        if (kept.length() == 0) return 0
        writableDatabase.execSQL(
            "UPDATE scene_metadata SET status='REVIEW', suggestions=? WHERE path=? AND status!='CONFIRMED'",
            arrayOf(kept.toString(), path),
        )
        return kept.length()
    }

    /** Forgets "no match" and "retry" results for videos under [folder] (a drive path without a trailing slash). */
    @Synchronized
    fun forgetMissesUnder(folder: String): Int =
        writableDatabase.delete("scene_metadata", "status IN ('NO_MATCH','RETRY') AND substr(path,1,?)=?", arrayOf((folder.length + 1).toString(), "$folder/"))
            .also { if (it > 0) changes.value += 1 }

    /** Forget "no match" and failed lookups so the next lookup tries them again. Confirmed and pending-review results stay. */
    @Synchronized
    fun forgetMisses(): Int = writableDatabase.delete("scene_metadata", "status IN ('NO_MATCH','RETRY')", null)

    /** Change of primary provider: retry only unresolved results, preserving confirmed and dismissed decisions. */
    @Synchronized
    fun retryUnresolved(): Int {
        return writableDatabase.delete(
            "scene_metadata", "status IN ('REVIEW','NO_MATCH','RETRY')", null,
        )
    }

    /** The user confirms a proposed provider scene. No artwork or file-path changes are made. */
    @Synchronized
    fun approve(path: String, selectedSceneJson: String) {
        val old = get(path) ?: return
        writableDatabase.execSQL(
            "UPDATE scene_metadata SET status='CONFIRMED', result=?, suggestions=NULL, checked=? WHERE path=? AND size=? AND modified=?",
            arrayOf(selectedSceneJson, System.currentTimeMillis(), old.path, old.size, old.modified),
        )
        changes.value += 1
    }

    @Synchronized
    fun dismiss(path: String) {
        // Dismissing a file rejects every scene it was offering.
        get(path)?.takeIf { it.status == "REVIEW" }?.suggestions?.let { text ->
            val list = runCatching { org.json.JSONArray(text) }.getOrDefault(org.json.JSONArray())
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                rememberRejected(path, item.optString("provider"), item.optJSONObject("scene")?.optString("id").orEmpty())
            }
        }
        writableDatabase.execSQL("UPDATE scene_metadata SET status='DISMISSED', suggestions=NULL WHERE path=? AND status='REVIEW'", arrayOf(path))
        changes.value += 1
    }

    @Synchronized
    fun retry(path: String) {
        writableDatabase.delete("scene_metadata", "path=?", arrayOf(path))
        changes.value += 1
    }

    /** Clear local scene results only. Does not touch SMB files or manual covers. */
    fun clearMatches(): Int = writableDatabase.delete("scene_metadata", null, null).also {
        writableDatabase.delete("scene_rejected", null, null)
        changes.value += 1
    }
}
