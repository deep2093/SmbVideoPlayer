package com.deepak.videolibrary.server

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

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
}
