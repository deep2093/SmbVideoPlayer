package com.deepak.videolibrary.server

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.skywing.api.ArtworkEntry
import kotlinx.serialization.json.Json

/**
 * One owner the server's artwork feed names (D-106): the feed's `ArtworkEntry` stored exactly as the server sent it
 * (JSON), its change number, and the resync generation that last saw it (as 2B's `serverMark`).
 */
@Entity(tableName = "server_art_owners", primaryKeys = ["ownerKind", "ownerId"])
data class ServerArtOwnerEntity(
    val ownerKind: String,
    val ownerId: String,
    val entry: String,
    val changeSeq: Long,
    @ColumnInfo(defaultValue = "0") val mark: Long = 0,
)

/**
 * A server picture this device holds (D-108): the owner, the slot (`thumb`, `frame`, `cover`, `poster`, `portrait`),
 * the shape, the version downloaded and the file's name under `server-art/`.
 */
@Entity(tableName = "server_art_files", primaryKeys = ["ownerKind", "ownerId", "slot", "tall"])
data class ServerArtFileEntity(
    val ownerKind: String,
    val ownerId: String,
    val slot: String,
    val tall: Boolean,
    val version: Long,
    val file: String,
)

/** A folder of the app reported to the server as a name (D-109): the app's key, the server's name id, its section. */
@Entity(tableName = "server_names", indices = [Index(value = ["nameId"])])
data class ServerNameEntity(
    @PrimaryKey val appKey: String,
    val nameId: String,
    val section: String,
)

/**
 * A hand choice waiting to be sent (the kit's `PendingChoice`, D-097): one row per owner and slot. [cover] is the
 * `CoverChoice` as JSON; [wide], [tall], [moving] and [frame] are file names under `server-art/pending/`. A [sent] row
 * was handed over and still shows until the feed confirms it (D-106).
 */
@Entity(
    tableName = "pending_choices",
    primaryKeys = ["ownerKind", "ownerId", "slot"],
    indices = [Index(value = ["queuedAt"])],
)
data class PendingChoiceEntity(
    val ownerKind: String,
    val ownerId: String,
    val slot: String,
    val updatedAt: Long,
    val cover: String?,
    val wide: String?,
    val tall: String?,
    val moving: String?,
    val frame: String?,
    val queuedAt: Long,
    @ColumnInfo(defaultValue = "0") val sent: Boolean = false,
)

/** The artwork feed's cursor is a `server_sync` row with this feed name (2B's table). */
const val FEED_ARTWORK = "artwork"

/** Feed entries and choices as stored: unknown fields are ignored, so a newer server's additions never break a read. */
internal val artJson: Json = Json { ignoreUnknownKeys = true }

/** The library database's server artwork tables (D-106). Each caller runs these inside its own transaction. */
@Dao
abstract class ServerArtDao {
    // The feed's owners (Task 4).

    @Query("SELECT * FROM server_art_owners WHERE ownerKind = :kind AND ownerId = :id")
    abstract suspend fun owner(kind: String, id: String): ServerArtOwnerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putOwner(row: ServerArtOwnerEntity)

    @Query("DELETE FROM server_art_owners WHERE ownerKind = :kind AND ownerId = :id")
    abstract suspend fun deleteOwner(kind: String, id: String)

    @Query("DELETE FROM server_art_owners WHERE mark != :generation")
    abstract suspend fun deleteOwnersNotMarked(generation: Long)

    @Query("SELECT * FROM server_art_owners")
    abstract suspend fun allOwners(): List<ServerArtOwnerEntity>

    /** A server thumbnail is on the device: the folder covers, counts and the collage picker count only `DONE` rows (D-106). */
    @Query("UPDATE videos SET thumbStatus = 'DONE' WHERE serverId = :serverId")
    abstract suspend fun markThumbDone(serverId: String)

    // The pictures on the device (Tasks 4 and 5).

    @Query("SELECT * FROM server_art_files WHERE ownerKind = :kind AND ownerId = :id")
    abstract suspend fun filesOf(kind: String, id: String): List<ServerArtFileEntity>

    @Query("SELECT * FROM server_art_files")
    abstract suspend fun allFiles(): List<ServerArtFileEntity>

    @Query("SELECT * FROM server_art_files WHERE ownerKind = :kind AND ownerId = :id AND slot = :slot AND tall = :tall")
    abstract suspend fun file(kind: String, id: String, slot: String, tall: Boolean): ServerArtFileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putFile(row: ServerArtFileEntity)

    @Query("DELETE FROM server_art_files WHERE ownerKind = :kind AND ownerId = :id")
    abstract suspend fun deleteFilesOf(kind: String, id: String)

    @Query(
        "DELETE FROM server_art_files WHERE NOT EXISTS (SELECT 1 FROM server_art_owners o " +
            "WHERE o.ownerKind = server_art_files.ownerKind AND o.ownerId = server_art_files.ownerId)",
    )
    abstract suspend fun deleteFilesWithoutOwner()

    // The queue of hand choices (Task 4).

    @Query("SELECT * FROM pending_choices WHERE sent = 0 ORDER BY queuedAt")
    abstract suspend fun waitingChoices(): List<PendingChoiceEntity>

    @Query("SELECT * FROM pending_choices WHERE sent = 1")
    abstract suspend fun sentChoices(): List<PendingChoiceEntity>

    @Query("SELECT COUNT(*) FROM pending_choices WHERE sent = 0")
    abstract suspend fun waitingChoiceCount(): Int

    @Query("SELECT * FROM pending_choices WHERE ownerKind = :kind AND ownerId = :id AND slot = :slot")
    abstract suspend fun pendingChoice(kind: String, id: String, slot: String): PendingChoiceEntity?

    @Query("SELECT MAX(queuedAt) FROM pending_choices")
    abstract suspend fun lastChoiceQueuedAt(): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putChoice(row: PendingChoiceEntity)

    @Query("UPDATE pending_choices SET sent = 1 WHERE ownerKind = :kind AND ownerId = :id AND slot = :slot")
    abstract suspend fun markChoiceSent(kind: String, id: String, slot: String)

    @Query("DELETE FROM pending_choices WHERE ownerKind = :kind AND ownerId = :id AND slot = :slot")
    abstract suspend fun deleteChoice(kind: String, id: String, slot: String)

    @Query("SELECT * FROM pending_choices")
    abstract suspend fun allChoices(): List<PendingChoiceEntity>

    // What links the server's owners to the app's targets (Task 6).

    @Query("SELECT * FROM videos")
    abstract suspend fun allVideos(): List<com.deepak.videolibrary.data.VideoEntity>

    // Detaching and the device's own thumbnail job while attached (Phase 3B, D-110).

    @Query("DELETE FROM server_art_owners")
    abstract suspend fun clearOwners()

    @Query("DELETE FROM server_art_files")
    abstract suspend fun clearFiles()

    @Query("DELETE FROM pending_choices")
    abstract suspend fun clearChoices()

    @Query("SELECT id FROM videos WHERE thumbStatus = 'DONE'")
    abstract suspend fun doneThumbIds(): List<Long>

    @Query("UPDATE videos SET thumbStatus = 'PENDING' WHERE id IN (:ids)")
    abstract suspend fun thumbsPending(ids: List<Long>)

    /** After "Clear cache" while attached: the videos whose server thumbnail is on the device are done again. */
    @Query(
        "UPDATE videos SET thumbStatus = 'DONE' WHERE serverId IN " +
            "(SELECT ownerId FROM server_art_files WHERE ownerKind = 'item' AND slot = 'thumb')",
    )
    abstract suspend fun markServerThumbsDone(): Int

    /** The SMB thumbnail job's next videos while attached: only those the server does not have. */
    @Query("SELECT * FROM videos WHERE thumbStatus = 'PENDING' AND serverId IS NULL ORDER BY id LIMIT :limit")
    abstract suspend fun pendingThumbsWithoutServer(limit: Int): List<com.deepak.videolibrary.data.VideoEntity>

    @Query("SELECT id, serverId FROM videos WHERE serverId IS NOT NULL")
    abstract suspend fun linkedVideos(): List<LinkedVideo>

    @Query("SELECT id, appPath FROM server_folders")
    abstract suspend fun folderPaths(): List<FolderPath>

    @Query("SELECT * FROM videos WHERE serverId IN (:serverIds)")
    abstract suspend fun videosWithServerIds(serverIds: List<String>): List<com.deepak.videolibrary.data.VideoEntity>

    @Query("SELECT id FROM server_folders WHERE appPath = :appPath LIMIT 1")
    abstract suspend fun folderIdOf(appPath: String): String?

    @Query("SELECT * FROM server_names")
    abstract suspend fun allNames(): List<ServerNameEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putName(row: ServerNameEntity)

    @Query("SELECT * FROM server_names WHERE appKey = :appKey")
    abstract suspend fun name(appKey: String): ServerNameEntity?

    @Query("DELETE FROM server_names")
    abstract suspend fun deleteAllNames()
}

/** A video row the server has: its id and the server's item id. */
data class LinkedVideo(val id: Long, val serverId: String)

/** A server folder and its path in the app. */
data class FolderPath(val id: String, val appPath: String)

/** The feed's entry of one owner as the server sent it, or null when the feed has not named it (or removed it). */
suspend fun ServerArtDao.ownerEntry(kind: String, id: String): ArtworkEntry? =
    owner(kind, id)?.let { artJson.decodeFromString(ArtworkEntry.serializer(), it.entry) }
