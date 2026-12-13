package com.deepak.videolibrary.server

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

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

/** The library database's server artwork tables (D-106). Tasks 4 to 10 add the queries they need. */
@Dao
abstract class ServerArtDao
