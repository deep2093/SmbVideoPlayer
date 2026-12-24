package com.deepak.videolibrary

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule val helper = MigrationTestHelper(instrumentation, LibraryDatabase::class.java)
    @get:Rule val earlyHelper = MigrationTestHelper(instrumentation, "com.deepak.videolibrary.history.v3early.LibraryDatabase", FrameworkSQLiteOpenHelperFactory())
    private val migrations = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)

    @Test fun everySupportedVersionPreservesLibrary() {
        for (version in 1..5) {
            val name = "upgrade-$version-9"
            helper.createDatabase(name, version).use { old ->
                old.execSQL("INSERT INTO videos(id,relativePath,name,parentDir,size,modified,groupKey,lastSeenSession,addedAt,thumbStatus) VALUES (42,'Movies/A.mp4','A.mp4','Movies',100,1,'A',1,1,'DONE')")
                if (version >= 2) {
                    old.execSQL("INSERT INTO custom_folders(name) VALUES ('Favourites')")
                    old.execSQL("UPDATE videos SET customGroup='Favourites' WHERE id=42")
                }
                if (version >= 3) {
                    old.execSQL("INSERT INTO playback_state VALUES ('nas/share','Movies/A.mp4',30000,120000,0,1)")
                    old.execSQL("INSERT INTO hidden_items VALUES ('nas/share','FILE','Movies/Hidden.mp4','Hidden')")
                }
                if (version >= 4) old.execSQL("INSERT INTO match_folders(connectionKey,name,term) VALUES ('nas/share','Actor','Actor')")
            }
            helper.runMigrationsAndValidate(name, 9, true, *migrations).use { migrated ->
                migrated.query("SELECT id,thumbStatus,customGroup FROM videos").use { c ->
                    assertTrue(c.moveToFirst()); assertEquals(42L,c.getLong(0)); assertEquals("DONE",c.getString(1))
                    if (version >= 2) assertEquals("Favourites", c.getString(2))
                }
                if (version >= 3) migrated.query("SELECT positionMs FROM playback_state").use { c -> assertTrue(c.moveToFirst()); assertEquals(30000L,c.getLong(0)) }
                if (version >= 4) migrated.query("SELECT term,sourcePath,includeSubfolders FROM match_folders").use { c ->
                    assertTrue(c.moveToFirst()); assertEquals("Actor",c.getString(0)); assertTrue(c.isNull(1)); assertEquals(1,c.getInt(2))
                }
            }
            val production = Room.databaseBuilder(instrumentation.targetContext, LibraryDatabase::class.java, name).addMigrations(*migrations).build()
            try { assertEquals(9,production.openHelper.writableDatabase.version) } finally { production.close() }
        }
    }

    @Test fun earlyVersion3WithoutThumbnailErrorAlsoUpgrades() {
        val name = "early-v3-upgrade"
        earlyHelper.createDatabase(name, 3).use { old ->
            old.execSQL("INSERT INTO videos(id,relativePath,name,parentDir,size,modified,groupKey,lastSeenSession,addedAt,thumbStatus) VALUES (42,'A.mp4','A.mp4','',1,1,'A',1,1,'DONE')")
        }
        helper.runMigrationsAndValidate(name,9,true,*migrations).use { db ->
            db.query("SELECT id,thumbError FROM videos").use { c -> assertTrue(c.moveToFirst()); assertEquals(42L,c.getLong(0)); assertTrue(c.isNull(1)) }
        }
    }

    @Test fun freshProductionDatabaseOpens() {
        val name = "fresh-v9"
        instrumentation.targetContext.deleteDatabase(name)
        val production = Room.databaseBuilder(instrumentation.targetContext,LibraryDatabase::class.java,name).build()
        try { assertEquals(9,production.openHelper.writableDatabase.version) } finally { production.close() }
    }

    @Test fun version5MigratesToSixKeepingEverything() {
        val name = "upgrade-5-6-server"
        helper.createDatabase(name, 5).use { old ->
            old.execSQL("INSERT INTO videos(id,relativePath,name,parentDir,size,modified,groupKey,lastSeenSession,addedAt,thumbStatus,customGroup) VALUES (7,'Films/B.mkv','B.mkv','Films',200,2,'B',1,5,'DONE','Mine')")
            old.execSQL("INSERT INTO hidden_items VALUES ('nas/share','FILE','Films/B.mkv','B.mkv')")
            old.execSQL("INSERT INTO playback_state VALUES ('nas/share','Films/B.mkv',1000,9000,0,3)")
            old.execSQL("INSERT INTO match_folders(connectionKey,name,term,sourcePath,includeSubfolders) VALUES ('nas/share','Set','Set','Films',0)")
        }
        helper.runMigrationsAndValidate(name, 6, true, *migrations).use { db ->
            db.query("SELECT relativePath,customGroup,addedAt,serverId,serverDurationMs,serverMark FROM videos").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Films/B.mkv", c.getString(0)); assertEquals("Mine", c.getString(1)); assertEquals(5L, c.getLong(2))
                assertTrue(c.isNull(3)); assertTrue(c.isNull(4)); assertEquals(0L, c.getLong(5))
            }
            db.query("SELECT target,label,syncMark FROM hidden_items").use { c ->
                assertTrue(c.moveToFirst()); assertEquals("Films/B.mkv", c.getString(0)); assertEquals(0L, c.getLong(2))
            }
            db.query("SELECT positionMs FROM playback_state").use { c -> assertTrue(c.moveToFirst()); assertEquals(1000L, c.getLong(0)) }
            db.query("SELECT sourcePath,includeSubfolders FROM match_folders").use { c ->
                assertTrue(c.moveToFirst()); assertEquals("Films", c.getString(0)); assertEquals(0, c.getInt(1))
            }
            for (table in listOf("server_folders", "server_sync", "pending_hides")) {
                db.query("SELECT COUNT(*) FROM $table").use { c -> assertTrue(c.moveToFirst()); assertEquals(table, 0, c.getInt(0)) }
            }
        }
    }

    @Test fun twoUnmatchedRowsMayBothHaveNoServerId() {
        val name = "unmatched-rows-v6"
        helper.createDatabase(name, 5).close()
        helper.runMigrationsAndValidate(name, 6, true, *migrations).use { db ->
            db.execSQL("INSERT INTO videos(relativePath,name,parentDir,size,modified,groupKey,lastSeenSession,addedAt,thumbStatus) VALUES ('a.mkv','a.mkv','',1,1,'a',1,1,'DONE')")
            db.execSQL("INSERT INTO videos(relativePath,name,parentDir,size,modified,groupKey,lastSeenSession,addedAt,thumbStatus) VALUES ('b.mkv','b.mkv','',1,1,'b',1,1,'DONE')")
            db.query("SELECT COUNT(*) FROM videos WHERE serverId IS NULL").use { c -> assertTrue(c.moveToFirst()); assertEquals(2, c.getInt(0)) }
        }
    }

    /** Phase 3B (D-106): the server picture cache and the choice queue are new tables; nothing of version 6 changes. */
    @Test fun version6MigratesToSevenKeepingEverything() {
        val name = "upgrade-6-7-artwork"
        helper.createDatabase(name, 6).use { old ->
            old.execSQL("INSERT INTO videos(id,relativePath,name,parentDir,size,modified,groupKey,lastSeenSession,addedAt,thumbStatus,serverId,serverDurationMs,serverMark) VALUES (7,'Films/B.mkv','B.mkv','Films',200,2,'B',1,5,'DONE','itm_1',9000,3)")
            old.execSQL("INSERT INTO hidden_items(connectionKey,kind,target,label,syncMark) VALUES ('nas/share','FILE','Films/B.mkv','B.mkv',2)")
            old.execSQL("INSERT INTO server_folders(id,appPath,serverMark) VALUES ('fld_1','Films',3)")
            old.execSQL("INSERT INTO server_sync(feed,cursor,resyncing,keepLocalHides,generation,scopeKey) VALUES ('library','c1',0,0,3,'k')")
        }
        helper.runMigrationsAndValidate(name, 7, true, *migrations).use { db ->
            db.query("SELECT serverId,serverDurationMs,serverMark,thumbStatus FROM videos").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("itm_1", c.getString(0)); assertEquals(9000L, c.getLong(1)); assertEquals(3L, c.getLong(2)); assertEquals("DONE", c.getString(3))
            }
            db.query("SELECT target,syncMark FROM hidden_items").use { c ->
                assertTrue(c.moveToFirst()); assertEquals("Films/B.mkv", c.getString(0)); assertEquals(2L, c.getLong(1))
            }
            db.query("SELECT appPath,serverMark FROM server_folders").use { c ->
                assertTrue(c.moveToFirst()); assertEquals("Films", c.getString(0)); assertEquals(3L, c.getLong(1))
            }
            db.query("SELECT cursor,generation FROM server_sync WHERE feed='library'").use { c ->
                assertTrue(c.moveToFirst()); assertEquals("c1", c.getString(0)); assertEquals(3L, c.getLong(1))
            }
            for (table in listOf("server_art_owners", "server_art_files", "server_names", "pending_choices")) {
                db.query("SELECT COUNT(*) FROM $table").use { c -> assertTrue(c.moveToFirst()); assertEquals(table, 0, c.getInt(0)) }
            }
        }
    }

    /** Phase 4B (D-124): the positions stay as they are, with nothing waiting for the server. */
    @Test fun migration7To8KeepsThePositions() {
        val name = "upgrade-7-8-progress"
        helper.createDatabase(name, 7).use { old ->
            old.execSQL(
                "INSERT INTO playback_state(connectionKey,path,positionMs,durationMs,hidden,updatedAt) " +
                    "VALUES ('nas/share','Films/B.mkv',90000,5400000,1,1700000000000)",
            )
        }
        helper.runMigrationsAndValidate(name, 8, true, *migrations).use { db ->
            db.query("SELECT path,positionMs,durationMs,hidden,updatedAt,removedAt,saveUnsent,removalUnsent FROM playback_state").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Films/B.mkv", c.getString(0)); assertEquals(90_000L, c.getLong(1)); assertEquals(5_400_000L, c.getLong(2))
                assertEquals(1, c.getInt(3)); assertEquals(1_700_000_000_000L, c.getLong(4))
                assertEquals(0L, c.getLong(5)); assertEquals(0, c.getInt(6)); assertEquals(0, c.getInt(7))
            }
        }
    }

    /** Phase 6C (D-203): the folders get their tables, and a Custom folder made of a rule the id all devices have. */
    @Test fun version8MigratesToNineKeepingEverything() {
        val name = "upgrade-8-9-folders"
        helper.createDatabase(name, 8).use { old ->
            old.execSQL("INSERT INTO videos(id,relativePath,name,parentDir,size,modified,groupKey,lastSeenSession,addedAt,thumbStatus,customGroup) VALUES (7,'Films/B.mkv','B.mkv','Films',200,2,'B',1,5,'DONE','Mine')")
            for (kind in listOf("FILE", "DIRECTORY", "GROUP", "MATCH")) old.execSQL("INSERT INTO hidden_items(connectionKey,kind,target,label,syncMark) VALUES ('nas/share','$kind','t-$kind','l-$kind',2)")
            old.execSQL("INSERT INTO playback_state(connectionKey,path,positionMs,durationMs,hidden,updatedAt) VALUES ('nas/share','Films/B.mkv',1000,9000,0,3)")
            old.execSQL("INSERT INTO match_folders(id,connectionKey,name,term) VALUES (3,'nas/share','Sample','Sample')")
            old.execSQL("INSERT INTO match_folders(id,connectionKey,name,term,sourcePath,includeSubfolders) VALUES (5,'nas/share','Drive','','Films',0)")
        }
        helper.runMigrationsAndValidate(name, 9, true, *migrations).use { db ->
            fun rows(sql: String) = db.query(sql).use { c -> buildList { while (c.moveToNext()) add((0 until c.columnCount).map { c.getString(it) }) } }
            assertEquals(listOf(listOf("Films/B.mkv", "Mine")), rows("SELECT relativePath,customGroup FROM videos"))
            assertEquals(4, rows("SELECT * FROM hidden_items WHERE target='t-'||kind AND label='l-'||kind AND syncMark=2").size)
            assertEquals(listOf(listOf("1000")), rows("SELECT positionMs FROM playback_state"))
            assertEquals(
                listOf(listOf("3", "Sample", "Sample", null, "1"), listOf("5", "Drive", "", "Films", "0")),
                rows("SELECT id,name,term,sourcePath,includeSubfolders FROM match_folders ORDER BY id"),
            )
            val ids = rows("SELECT sharedId FROM match_folders").map { it.single()!! }
            assertTrue(ids.toString(), ids.all { it.matches(Regex("[0-9a-f]{32}")) } && ids.distinct().size == 2)
            // Two devices can each make one of the same name.
            db.execSQL("INSERT INTO match_folders(connectionKey,name,term,sharedId) VALUES ('nas/share','Sample','Sample','another')")
            for (table in listOf("user_folders", "user_folder_entries", "shared_queue", "waiting_filings", "shared_state")) assertEquals(table, "0", rows("SELECT COUNT(*) FROM $table").single().single())
        }
    }
}
