package com.deepak.videolibrary.server

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import com.deepak.videolibrary.data.HiddenItem
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.data.VideoIdPath

/** A SkyWing Server folder this library covers: the server's folder id and the folder's path in the app. */
@Entity(tableName = "server_folders", indices = [Index(value = ["appPath"])])
data class ServerFolderEntity(
    @PrimaryKey val id: String,
    val appPath: String,
    @ColumnInfo(defaultValue = "0") val serverMark: Long = 0,
)

/** Where one server feed ([FEED_LIBRARY], [FEED_USER_DATA] or [FEED_PROGRESS]) stands for this library. */
@Entity(tableName = "server_sync")
data class ServerSyncEntity(
    @PrimaryKey val feed: String,
    val cursor: String?,
    val resyncing: Boolean,
    val keepLocalHides: Boolean,
    val generation: Long,
    val scopeKey: String?,
)

/** A hide or unhide waiting to be sent to the server (the kit's PendingWrites); one row per target. */
@Entity(tableName = "pending_hides", primaryKeys = ["kind", "targetId"], indices = [Index(value = ["queuedAt"])])
data class PendingHideEntity(
    val kind: String,
    val targetId: String,
    val hidden: Boolean,
    val updatedAt: Long,
    val queuedAt: Long,
)

const val FEED_LIBRARY = "library"
const val FEED_USER_DATA = "userdata"

/** The positions' feed (Phase 4B): it uses `cursor`, `generation` and `scopeKey`. */
const val FEED_PROGRESS = "progress"

/** A position or a removal of a film the server knows, with the marks of what it has not taken (D-124). */
data class UnsentProgress(
    val itemId: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val removedAt: Long,
    val saveUnsent: Boolean,
    val removalUnsent: Boolean,
)

/** A position of a film in the library, with the film's size. */
data class FilmProgress(val path: String, val size: Long, val positionMs: Long, val durationMs: Long, val hidden: Boolean, val updatedAt: Long)

/** The library database's server tables (D-080). Each caller runs these inside its own transaction. */
@Dao
abstract class ServerDao {
    @Query("SELECT * FROM server_sync WHERE feed = :feed")
    abstract suspend fun syncState(feed: String): ServerSyncEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putSyncState(state: ServerSyncEntity)

    // The library sink (D-081).

    @Query("SELECT * FROM videos WHERE serverId = :id")
    abstract suspend fun videoByServerId(id: String): VideoEntity?

    @Query("SELECT id, relativePath FROM videos WHERE serverId IS NULL")
    abstract suspend fun unlinkedVideoPaths(): List<VideoIdPath>

    @Query("DELETE FROM videos WHERE id = :id")
    abstract suspend fun deleteVideo(id: Long)

    @Query("SELECT * FROM videos WHERE serverId IS NOT NULL AND serverMark != :generation")
    abstract suspend fun linkedVideosNotMarked(generation: Long): List<VideoEntity>

    @Query("SELECT * FROM server_folders WHERE id = :id")
    abstract suspend fun folder(id: String): ServerFolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putFolder(folder: ServerFolderEntity)

    @Query("DELETE FROM server_folders WHERE id = :id")
    abstract suspend fun deleteFolder(id: String)

    @Query("DELETE FROM server_folders WHERE serverMark != :generation")
    abstract suspend fun deleteFoldersNotMarked(generation: Long)

    /** One hide of exactly [target] (no folder contents), unlike `LibraryStateDao.moveHidden`. */
    @Query("SELECT COUNT(*) FROM hidden_items WHERE connectionKey = :key AND kind = :kind AND target = :target")
    abstract suspend fun hideCount(key: String, kind: String, target: String): Int

    @Query("DELETE FROM hidden_items WHERE connectionKey = :key AND kind = :kind AND target = :target")
    abstract suspend fun deleteHideAt(key: String, kind: String, target: String)

    @Query("UPDATE hidden_items SET target = :destination WHERE connectionKey = :key AND kind = :kind AND target = :source")
    abstract suspend fun renameHide(key: String, kind: String, source: String, destination: String)

    @Query("DELETE FROM playback_state WHERE connectionKey = :key AND path = :path")
    abstract suspend fun deleteProgressAt(key: String, path: String)

    // Positions (Phase 4B, D-124, D-129).

    @Query(
        "SELECT v.serverId AS itemId, p.positionMs, p.durationMs, p.updatedAt, p.removedAt, p.saveUnsent, p.removalUnsent " +
            "FROM playback_state p JOIN videos v ON v.relativePath = p.path " +
            "WHERE p.connectionKey = :key AND (p.saveUnsent = 1 OR p.removalUnsent = 1) AND v.serverId IS NOT NULL",
    )
    abstract suspend fun unsentProgress(key: String): List<UnsentProgress>

    @Query(
        "SELECT p.path, v.size, p.positionMs, p.durationMs, p.hidden, p.updatedAt " +
            "FROM playback_state p JOIN videos v ON v.relativePath = p.path " +
            "WHERE p.connectionKey = :key AND (p.positionMs > 0 OR p.updatedAt > 0 OR p.hidden = 1)",
    )
    abstract suspend fun filmProgress(key: String): List<FilmProgress>

    /**
     * The next positions sync sends every position of this device and takes everything. The new generation tells a sync
     * that is on its way not to save its cursor, so it can't undo this.
     */
    @Query("UPDATE server_sync SET cursor = NULL, generation = generation + 1 WHERE feed = '$FEED_PROGRESS'")
    abstract suspend fun forgetProgressCursor()

    @Query("UPDATE playback_state SET saveUnsent = 0, removalUnsent = 0")
    abstract suspend fun clearProgressMarks()

    // Hides (D-082).

    @Query("SELECT * FROM server_folders WHERE appPath = :appPath LIMIT 1")
    abstract suspend fun folderAt(appPath: String): ServerFolderEntity?

    @Query("SELECT * FROM hidden_items WHERE connectionKey = :key AND kind = :kind AND target = :target")
    abstract suspend fun hideAt(key: String, kind: String, target: String): HiddenItem?

    @Query("SELECT * FROM hidden_items WHERE connectionKey = :key AND kind IN ('FILE', 'DIRECTORY')")
    abstract suspend fun fileAndFolderHides(key: String): List<HiddenItem>

    @Query("SELECT * FROM hidden_items WHERE connectionKey = :key AND kind IN ('FILE', 'DIRECTORY') AND syncMark != :generation")
    abstract suspend fun fileAndFolderHidesNotMarked(key: String, generation: Long): List<HiddenItem>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putHide(item: HiddenItem)

    @Query("SELECT * FROM pending_hides ORDER BY queuedAt")
    abstract suspend fun pendingHides(): List<PendingHideEntity>

    @Query("SELECT * FROM pending_hides WHERE kind = :kind AND targetId = :targetId")
    abstract suspend fun pendingHide(kind: String, targetId: String): PendingHideEntity?

    @Query("SELECT MAX(queuedAt) FROM pending_hides")
    abstract suspend fun lastQueuedAt(): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putPendingHide(write: PendingHideEntity)

    @Query("DELETE FROM pending_hides WHERE kind = :kind AND targetId = :targetId AND hidden = :hidden AND updatedAt = :updatedAt")
    abstract suspend fun deletePendingHideIfSame(kind: String, targetId: String, hidden: Boolean, updatedAt: Long)

    @Query("SELECT COUNT(*) FROM pending_hides")
    abstract suspend fun pendingHideCount(): Int

    @Query("SELECT COUNT(*) FROM videos WHERE serverId IS NOT NULL")
    abstract suspend fun linkedVideoCount(): Int

    /** Drive videos the server doesn't have (no server id); files stored on the phone are not counted. */
    @Query("SELECT COUNT(*) FROM videos WHERE serverId IS NULL AND relativePath NOT LIKE 'content://%'")
    abstract suspend fun unmatchedVideoCount(): Int

    // Stop using SkyWing Server (doc 06 section 3.3).

    @Query("UPDATE videos SET serverId = NULL, serverDurationMs = NULL, serverMark = 0")
    abstract suspend fun unlinkVideos()

    @Query("UPDATE hidden_items SET syncMark = 0")
    abstract suspend fun clearHideMarks()

    @Query("DELETE FROM server_folders")
    abstract suspend fun clearFolders()

    @Query("DELETE FROM server_sync")
    abstract suspend fun clearSyncStates()

    @Query("DELETE FROM pending_hides")
    abstract suspend fun clearPendingHides()

    @Query("DELETE FROM shared_queue")
    abstract suspend fun clearSharedQueue()

    @Query("DELETE FROM waiting_filings")
    abstract suspend fun clearWaitingFilings()

    /** The row stays: it also says that the lists came over from the preferences. */
    @Query("UPDATE shared_state SET cursor = NULL")
    abstract suspend fun forgetSharedCursor()

    /** In one transaction: the server's links, marks, queues and tables go; rows, hides, positions and folders stay. */
    @Transaction
    open suspend fun clearServerData() {
        unlinkVideos()
        clearHideMarks()
        clearFolders()
        clearSyncStates()
        clearPendingHides()
        clearProgressMarks()
        clearSharedQueue()
        clearWaitingFilings()
        forgetSharedCursor()
    }
}
