package com.deepak.videolibrary.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        VideoEntity::class,
        ScanSessionEntity::class,
        ScanErrorEntity::class,
        PendingDirEntity::class,
        CustomFolderEntity::class,
        HiddenItem::class,
        PlaybackStateEntity::class,
        MatchFolderEntity::class,
        TransferJournal::class,
        com.deepak.videolibrary.server.ServerFolderEntity::class,
        com.deepak.videolibrary.server.ServerSyncEntity::class,
        com.deepak.videolibrary.server.PendingHideEntity::class,
        com.deepak.videolibrary.server.ServerArtOwnerEntity::class,
        com.deepak.videolibrary.server.ServerArtFileEntity::class,
        com.deepak.videolibrary.server.ServerNameEntity::class,
        com.deepak.videolibrary.server.PendingChoiceEntity::class,
        UserFolderEntity::class,
        UserFolderEntryEntity::class,
        SharedQueueEntity::class,
        WaitingFilingEntity::class,
        SharedStateEntity::class,
    ],
    version = 9,
    exportSchema = true,
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao
    abstract fun libraryState(): LibraryStateDao
    /** The Virtual folders and the Custom folders filled by hand; [FolderLists] is the only one to use it. */
    internal abstract fun userFolders(): UserFolderDao
    /** Only used while the library is attached to a SkyWing Server. */
    abstract fun serverDao(): com.deepak.videolibrary.server.ServerDao
    /** The server picture cache and the choice queue (Phase 3B, D-106); only used while attached. */
    abstract fun serverArtDao(): com.deepak.videolibrary.server.ServerArtDao
}

/**
 * Phase 6C (D-203): the folders you make live here, no longer in the preferences ([FolderLists] moves them), with what
 * waits for the server. A Custom folder made of a name or of a drive folder gets the id all devices have, and two may
 * have the same name now, as two devices can each make one.
 */
val MIGRATION_8_9 = object : androidx.room.migration.Migration(8, 9) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS user_folders (place INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, person TEXT NOT NULL, kind TEXT NOT NULL, " +
                "id TEXT NOT NULL, sharedId TEXT NOT NULL, parentSharedId TEXT, name TEXT NOT NULL, grouped INTEGER NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_user_folders_person_kind_id ON user_folders (person, kind, id)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_user_folders_person_sharedId ON user_folders (person, sharedId)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS user_folder_entries (place INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, folder INTEGER NOT NULL, " +
                "what TEXT NOT NULL, value TEXT NOT NULL, title TEXT)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_user_folder_entries_folder_what_value ON user_folder_entries (folder, what, value)")
        db.execSQL("CREATE TABLE IF NOT EXISTS shared_queue (number INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, person TEXT NOT NULL, edits TEXT NOT NULL)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS waiting_filings (person TEXT NOT NULL, fromServer INTEGER NOT NULL, film TEXT NOT NULL, name TEXT, " +
                "at INTEGER NOT NULL, PRIMARY KEY (person, fromServer, film))",
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS shared_state (person TEXT NOT NULL PRIMARY KEY, cursor TEXT)")
        db.execSQL("DROP INDEX IF EXISTS index_match_folders_connectionKey_name")
        db.execSQL("ALTER TABLE match_folders ADD COLUMN sharedId TEXT NOT NULL DEFAULT ''")
        db.execSQL("UPDATE match_folders SET sharedId=lower(hex(randomblob(16)))")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_match_folders_sharedId ON match_folders (sharedId)")
    }
}

/** Phase 4B (D-124): what the server has not taken of a film's position and its removal from Continue watching. */
val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        for (column in listOf("removedAt", "saveUnsent", "removalUnsent")) {
            db.execSQL("ALTER TABLE playback_state ADD COLUMN $column INTEGER NOT NULL DEFAULT 0")
        }
    }
}

/** Phase 3B (D-106): the server picture cache, the reported names and the queue of hand choices. New tables only. */
val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS server_art_owners (ownerKind TEXT NOT NULL, ownerId TEXT NOT NULL, entry TEXT NOT NULL, " +
                "changeSeq INTEGER NOT NULL, mark INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (ownerKind, ownerId))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS server_art_files (ownerKind TEXT NOT NULL, ownerId TEXT NOT NULL, slot TEXT NOT NULL, " +
                "tall INTEGER NOT NULL, version INTEGER NOT NULL, file TEXT NOT NULL, PRIMARY KEY (ownerKind, ownerId, slot, tall))",
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS server_names (appKey TEXT NOT NULL PRIMARY KEY, nameId TEXT NOT NULL, section TEXT NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_server_names_nameId ON server_names (nameId)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS pending_choices (ownerKind TEXT NOT NULL, ownerId TEXT NOT NULL, slot TEXT NOT NULL, " +
                "updatedAt INTEGER NOT NULL, cover TEXT, wide TEXT, tall TEXT, moving TEXT, frame TEXT, queuedAt INTEGER NOT NULL, " +
                "sent INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (ownerKind, ownerId, slot))",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_pending_choices_queuedAt ON pending_choices (queuedAt)")
    }
}

/** SkyWing Server attachment (D-080): the server's item id on videos, server folders, the feeds' state, pending hides. */
val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE videos ADD COLUMN serverId TEXT")
        db.execSQL("ALTER TABLE videos ADD COLUMN serverDurationMs INTEGER")
        db.execSQL("ALTER TABLE videos ADD COLUMN serverMark INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_videos_serverId ON videos (serverId)")
        db.execSQL("ALTER TABLE hidden_items ADD COLUMN syncMark INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE IF NOT EXISTS server_folders (id TEXT NOT NULL PRIMARY KEY, appPath TEXT NOT NULL, serverMark INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_server_folders_appPath ON server_folders (appPath)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS server_sync (feed TEXT NOT NULL PRIMARY KEY, cursor TEXT, resyncing INTEGER NOT NULL, " +
                "keepLocalHides INTEGER NOT NULL, generation INTEGER NOT NULL, scopeKey TEXT)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS pending_hides (kind TEXT NOT NULL, targetId TEXT NOT NULL, hidden INTEGER NOT NULL, " +
                "updatedAt INTEGER NOT NULL, queuedAt INTEGER NOT NULL, PRIMARY KEY (kind, targetId))",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_pending_hides_queuedAt ON pending_hides (queuedAt)")
    }
}

val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        val hasThumbError = db.query("PRAGMA table_info(videos)").use { cursor ->
            val column = cursor.getColumnIndexOrThrow("name")
            var found = false
            while (cursor.moveToNext()) if (cursor.getString(column) == "thumbError") found = true
            found
        }
        if (!hasThumbError) db.execSQL("ALTER TABLE videos ADD COLUMN thumbError TEXT DEFAULT NULL")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS match_folders (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, connectionKey TEXT NOT NULL, name TEXT NOT NULL, term TEXT NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_match_folders_connectionKey_name ON match_folders(connectionKey,name)")
    }
}

val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE videos ADD COLUMN customGroup TEXT DEFAULT NULL")
        db.execSQL("CREATE TABLE IF NOT EXISTS custom_folders (name TEXT NOT NULL PRIMARY KEY)")
    }
}

val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE videos ADD COLUMN thumbError TEXT DEFAULT NULL")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS hidden_items (connectionKey TEXT NOT NULL, kind TEXT NOT NULL, target TEXT NOT NULL, label TEXT NOT NULL, PRIMARY KEY(connectionKey, kind, target))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS playback_state (connectionKey TEXT NOT NULL, path TEXT NOT NULL, positionMs INTEGER NOT NULL, durationMs INTEGER NOT NULL, hidden INTEGER NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(connectionKey, path))",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_playback_state_connectionKey_updatedAt ON playback_state(connectionKey, updatedAt)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_videos_thumbStatus_id ON videos(thumbStatus, id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_videos_lastSeenSession ON videos(lastSeenSession)")
    }
}

val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE match_folders ADD COLUMN sourcePath TEXT DEFAULT NULL")
        db.execSQL("ALTER TABLE match_folders ADD COLUMN includeSubfolders INTEGER NOT NULL DEFAULT 1")
        db.execSQL("CREATE TABLE IF NOT EXISTS transfer_journal (operationId TEXT NOT NULL PRIMARY KEY, operation TEXT NOT NULL, source TEXT NOT NULL, destination TEXT NOT NULL, directory INTEGER NOT NULL, phase TEXT NOT NULL, remoteIdentity INTEGER NOT NULL)")
    }
}
