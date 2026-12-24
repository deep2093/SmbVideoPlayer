package com.deepak.videolibrary.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** One indexed video. relativePath is the path inside the share, with forward slashes. */
@Entity(
    tableName = "videos",
    indices = [
        Index(value = ["relativePath"], unique = true),
        Index(value = ["groupKey"]),
        Index(value = ["parentDir"]),
        Index(value = ["thumbStatus", "id"]),
        Index(value = ["lastSeenSession"]),
        Index(value = ["serverId"], unique = true),
    ],
)
data class VideoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val relativePath: String,
    val name: String,
    val parentDir: String,
    val size: Long,
    val modified: Long,
    val groupKey: String,
    val customGroup: String? = null,
    val thumbStatus: String = "PENDING",
    val thumbError: String? = null,
    val lastSeenSession: Long,
    val addedAt: Long,
    /** The SkyWing Server's item id while this library is attached and the server has this file; else null. */
    val serverId: String? = null,
    /** The film's length as the server measured it (the away note's bit rate). */
    val serverDurationMs: Long? = null,
    /** The library feed's resync generation that last saw this row. */
    @androidx.room.ColumnInfo(defaultValue = "0") val serverMark: Long = 0,
)

@Entity(tableName = "scan_sessions")
data class ScanSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mode: String,
    val status: String,
    val startedAt: Long,
    val finishedAt: Long? = null,
    val dirsScanned: Int = 0,
    val videosFound: Int = 0,
    val errorCount: Int = 0,
    val currentDir: String = "",
)

@Entity(tableName = "scan_errors", indices = [Index(value = ["sessionId"])])
data class ScanErrorEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val path: String,
    val message: String,
    val isDirectory: Boolean,
    val time: Long,
)

/** Directories still waiting to be listed. This table is what makes a scan resumable. */
@Entity(tableName = "pending_dirs")
data class PendingDirEntity(
    @PrimaryKey val path: String,
)

data class GroupRow(
    val groupKey: String,
    val customGroup: String? = null,
    val count: Int,
    val thumbsDone: Int,
)

/** Explicit virtual folders exist even when temporarily empty. */
@Entity(tableName = "custom_folders")
data class CustomFolderEntity(
    @PrimaryKey val name: String,
)

@Entity(tableName = "hidden_items", primaryKeys = ["connectionKey", "kind", "target"])
data class HiddenItem(
    val connectionKey: String,
    val kind: String,
    val target: String,
    val label: String,
    /** The user-data feed's resync generation that last saw this hide (attached libraries only). */
    @androidx.room.ColumnInfo(defaultValue = "0") val syncMark: Long = 0,
)

@Entity(tableName = "playback_state", primaryKeys = ["connectionKey", "path"], indices = [Index(value = ["connectionKey", "updatedAt"])])
data class PlaybackStateEntity(
    val connectionKey: String,
    val path: String,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val hidden: Boolean = false,
    val updatedAt: Long = 0,
    /** When the film was removed from Continue watching while attached (Phase 4B); 0 otherwise. */
    @androidx.room.ColumnInfo(defaultValue = "0") val removedAt: Long = 0,
    /** The server has not taken this position yet (D-124): the row is its own queue entry. */
    @androidx.room.ColumnInfo(defaultValue = "0") val saveUnsent: Boolean = false,
    /** The server has not taken this removal from Continue watching yet (D-124). */
    @androidx.room.ColumnInfo(defaultValue = "0") val removalUnsent: Boolean = false,
)

/** A video's id and its path inside the share. */
data class VideoIdPath(val id: Long, val relativePath: String)

data class FolderSummary(val groupKey: String, val count: Int, val thumbsDone: Int, val totalSize: Long, val lastModified: Long)
data class DirectorySummary(val path: String, val count: Int, val thumbsDone: Int)

/** An overlapping, automatic collection; membership never rewrites video assignments. */
@Entity(tableName = "match_folders", indices = [Index(value = ["sharedId"], unique = true)])
data class MatchFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val connectionKey: String,
    val name: String,
    val term: String,
    @androidx.room.ColumnInfo(defaultValue = "NULL") val sourcePath: String? = null,
    @androidx.room.ColumnInfo(defaultValue = "1") val includeSubfolders: Boolean = true,
    /** The id all the person's devices have for it (Phase 6C, D-203); [id] is this device's own. */
    @androidx.room.ColumnInfo(defaultValue = "") val sharedId: String = java.util.UUID.randomUUID().toString(),
)
data class MatchFolderRow(
    @androidx.room.Embedded val folder: MatchFolderEntity,
    val count: Int,
    val thumbsDone: Int,
    val lastModified: Long,
)

@Entity(tableName = "transfer_journal")
data class TransferJournal(
    @PrimaryKey val operationId: String,
    val operation: String,
    val source: String,
    val destination: String,
    val directory: Boolean,
    val phase: String,
    val remoteIdentity: Long = 0,
)
