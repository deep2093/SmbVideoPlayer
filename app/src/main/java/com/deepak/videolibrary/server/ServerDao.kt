package com.deepak.videolibrary.server

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.data.VideoIdPath

/** A SkyWing Server folder this library covers: the server's folder id and the folder's path in the app. */
@Entity(tableName = "server_folders", indices = [Index(value = ["appPath"])])
data class ServerFolderEntity(
    @PrimaryKey val id: String,
    val appPath: String,
    @ColumnInfo(defaultValue = "0") val serverMark: Long = 0,
)

/** Where one server feed ([FEED_LIBRARY] or [FEED_USER_DATA]) stands for this library. */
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
}
