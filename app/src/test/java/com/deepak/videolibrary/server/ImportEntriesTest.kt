package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkMode
import com.deepak.videolibrary.artwork.ArtworkOverride
import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.metadata.SceneMetadataRecord
import com.skywing.api.ImportEntry
import com.skywing.api.ImportTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The device's artwork history as the kit's import entries (Phase 3B, D-098). */
class ImportEntriesTest {
    private val video = VideoEntity(
        id = 7, relativePath = "Films/Set/a.mkv", name = "a.mkv", parentDir = "Films/Set", size = 123, modified = 1, groupKey = "a",
        lastSeenSession = 1, addedAt = 1,
    )
    private val item = ImportTarget("item", sharePath = "Films/Set/a.mkv", size = 123)

    /** A file's path as this machine writes it (the entries name pictures by their path). */
    private fun p(path: String) = File(path).path

    @Test fun targetsCarryTheAppsPaths() {
        assertEquals(item, itemTarget(video))
        assertEquals(ImportTarget("folder", sharePath = "Films/Set"), folderTarget("original:Films/Set", "Set"))
        assertEquals(ImportTarget("name", name = "Sample"), folderTarget("vset:s1:Sample", "Sample"))
        assertEquals(ImportTarget("name", name = "Mine"), folderTarget("own:3", "Mine"))
        assertNull("a Virtual folder you named yourself is not shared", folderTarget("vset:s1", "My set"))
    }

    @Test fun customThumbnailBecomesAFrameEntry() {
        val file = File("/data/custom_thumbs/7_1700000000000.jpg")
        assertEquals(ImportEntry(item, "frame", 1_700_000_000_000, manual = true, frame = file.path), frameEntry(video, file))
    }

    @Test fun automaticThumbnailsAreNotImported() {
        assertNull(frameEntry(video, File("/data/thumbs/7.jpg")))
    }

    @Test fun chosenCollageIsAPicture() {
        val row = ArtworkOverride("original:Films/Set", ArtworkMode.COLLAGE, manual = true, imageName = "c.jpg", updatedAt = 50)
        val target = folderTarget(row.key, "Set")!!
        assertEquals(
            listOf(ImportEntry(target, "cover", 50, manual = true, wide = p("/img/c.jpg"), tall = p("/img/c_t.jpg"))),
            artworkRowEntries(row, target, File("/img/c.jpg"), File("/img/c_t.jpg"), rejected = false, fileTime = 9),
        )
    }

    @Test fun aModeWithoutPictureIsAModeEntry() {
        val row = ArtworkOverride("own:3", ArtworkMode.NONE, manual = true, updatedAt = 0)
        val target = folderTarget(row.key, "Mine")!!
        assertEquals(listOf(ImportEntry(target, "mode", 0, manual = true, mode = "none")), artworkRowEntries(row, target, null, null, false, 0))
    }

    @Test fun movingCoversGoAsMoving() {
        val row = ArtworkOverride("own:3", ArtworkMode.CUSTOM, manual = true, imageName = "m.gif", updatedAt = 4)
        val target = folderTarget(row.key, "Mine")!!
        assertEquals(listOf(ImportEntry(target, "cover", 4, manual = true, moving = p("/img/m.gif"))), artworkRowEntries(row, target, File("/img/m.gif"), null, false, 0))
    }

    @Test fun portraitsKeepTheirProviderAndRejectionsGoToo() {
        val row = ArtworkOverride(
            "virtual:Group", ArtworkMode.PORTRAIT, manual = false, imageName = "p.jpg", providerId = "stashbox_tpdb",
            performerId = "perf-1", performerName = "Sample performer", updatedAt = 8,
        )
        val target = folderTarget(row.key, "Group")!!
        assertEquals(
            listOf(
                ImportEntry(target, "portrait", 8, wide = p("/img/p.jpg"), provider = "tpdb", remoteId = "perf-1", title = "Sample performer"),
                ImportEntry(target, "portraitRejected", 8),
            ),
            artworkRowEntries(row, target, File("/img/p.jpg"), null, rejected = true, fileTime = 0),
        )
    }

    @Test fun updatedAtComesFromTheStore() {
        val row = ArtworkOverride("own:3", ArtworkMode.CUSTOM, manual = true, imageName = "x.jpg", updatedAt = 0)
        val target = folderTarget(row.key, "Mine")!!
        assertEquals(77L, artworkRowEntries(row, target, File("/img/x.jpg"), null, false, fileTime = 77).single().updatedAt)
    }

    @Test fun rejectedScenesKeepTheirProvider() {
        val confirmed = SceneMetadataRecord(
            "Films/Set/a.mkv", 123, 1, "CONFIRMED",
            """{"provider":"stashbox_tpdb","method":"phash","scene":{"id":"sc-1","title":"Sample scene"}}""", null, 40,
        )
        assertEquals(
            listOf(
                ImportEntry(item, "sceneConfirmed", 40, manual = true, provider = "tpdb", remoteId = "sc-1", title = "Sample scene", method = "phash"),
                ImportEntry(item, "sceneRejected", 40, provider = "tpdb", remoteId = "sc-9"),
            ),
            sceneEntries(item, confirmed, setOf("stashbox_tpdb" to "sc-9")),
        )
        val dismissed = confirmed.copy(status = "DISMISSED", result = null)
        assertEquals(listOf(ImportEntry(item, "sceneRejectAll", 40)), sceneEntries(item, dismissed, emptySet()))
        assertTrue(sceneEntries(item, confirmed.copy(status = "NO_MATCH", result = null), emptySet()).isEmpty())
    }

    @Test fun moviePostersAndTheirRejections() {
        val target = folderTarget("original:Films/Set", "Set")!!
        assertEquals(
            listOf(ImportEntry(target, "moviePoster", 5, wide = p("/p/m.jpg"), title = "Sample movie"), ImportEntry(target, "movieRejected", 5)),
            moviePosterEntries(target, File("/p/m.jpg"), "Sample movie", rejected = true, at = 5),
        )
    }

    @Test fun aShortStripGoesAsAStill() {
        assertEquals(4, stripFrames("cover.strip4.jpg"))
        assertEquals(8, stripFrames("cover.strip8.jpg"))
        assertNull(stripFrames("cover.jpg"))
        assertTrue(needsStill("cover.strip4.jpg"))
        assertTrue(!needsStill("cover.strip8.jpg") && !needsStill("cover.gif") && !needsStill("cover.jpg"))
    }

    @Test fun theNoticeSaysWhatWasCopied() {
        assertEquals("Covers and matches from this device were copied to SkyWing Server.", artworkImportNotice(0))
        assertEquals("Covers and matches from this device were copied to SkyWing Server. 3 could not be matched.", artworkImportNotice(3))
    }
}
