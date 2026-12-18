package com.deepak.videolibrary.server

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.skywing.client.connect.ServerProfile
import com.skywing.client.skywing.PathMapping
import com.skywing.client.skywing.ImportSummary
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File

class ServerStoresTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("server-stores-test", Context.MODE_PRIVATE)
    private val profile = ServerProfile("server-1", "192.168.1.10", 8097, "sample-name.example", 443, "CA", "device-1", "CERT")
    private val attachment = Attachment(PathMapping("USB", ""), 1_234L, importDone = false, deviceName = "Sample tablet")

    @Before fun clean() {
        prefs.edit().clear().commit()
    }

    @Test fun profileRoundTrips() {
        AttachmentStore(prefs).profiles.write(profile)
        assertEquals(profile, AttachmentStore(prefs).profiles.read())
    }

    @Test fun attachmentRoundTrips() {
        assertNull(AttachmentStore(prefs).read())
        AttachmentStore(prefs).write(attachment)
        assertEquals(attachment, AttachmentStore(prefs).read())
        AttachmentStore(prefs).write(attachment.copy(importDone = true))
        assertEquals(attachment.copy(importDone = true), AttachmentStore(prefs).read())
    }

    /** Phase 3B (Task 6): until the artwork import is done, the app's own stores answer (D-106). */
    @Test fun artworkImportDoneRoundTrips() {
        AttachmentStore(prefs).write(attachment)
        assertFalse(AttachmentStore(prefs).read()!!.artworkImportDone)
        AttachmentStore(prefs).write(attachment.copy(artworkImportDone = true))
        assertEquals(attachment.copy(artworkImportDone = true), AttachmentStore(prefs).read())
    }

    /** Phase 4C (Task 2): a server-only library is marked on its attachment; one saved before the mark reads as a drive library (D-131). */
    @Test fun serverOnlyRoundTrips() {
        AttachmentStore(prefs).write(attachment)
        assertFalse(AttachmentStore(prefs).read()!!.serverOnly)
        AttachmentStore(prefs).write(attachment.copy(serverOnly = true))
        assertEquals(attachment.copy(serverOnly = true), AttachmentStore(prefs).read())
        prefs.edit().remove("serverOnly").commit()
        assertFalse(AttachmentStore(prefs).read()!!.serverOnly)
    }

    /** Phase 3B (Task 4): the review pop-up shows the last counts the artwork feed sent, also while the server is away. */
    @Test fun reviewCountsAreKeptUntilCleared() {
        val store = AttachmentStore(prefs)
        assertEquals(com.skywing.api.ReviewCounts(), store.reviewCounts())
        store.saveReviewCounts(com.skywing.api.ReviewCounts(scenes = 3, portraits = 1, movies = 2))
        assertEquals(com.skywing.api.ReviewCounts(scenes = 3, portraits = 1, movies = 2), AttachmentStore(prefs).reviewCounts())
        store.clear()
        assertEquals(com.skywing.api.ReviewCounts(), AttachmentStore(prefs).reviewCounts())
    }

    @Test fun pairedButNotAttachedHasAProfileOnly() {
        AttachmentStore(prefs).profiles.write(profile)
        assertNull(AttachmentStore(prefs).read())
    }

    @Test fun clearForgetsBoth() {
        val store = AttachmentStore(prefs)
        store.profiles.write(profile)
        store.write(attachment)
        store.clear()
        assertNull(AttachmentStore(prefs).read())
        assertNull(AttachmentStore(prefs).profiles.read())
    }

    @Test fun byteStoreSurvivesARestart() {
        val file = File(context.filesDir, "server-stores-test/server-token.bin")
        file.parentFile?.deleteRecursively()
        val bytes = byteArrayOf(1, 2, 3, 4, 5)
        assertNull(FileByteStore(file).read())
        FileByteStore(file).write(bytes)
        assertArrayEquals(bytes, FileByteStore(file).read())
        FileByteStore(file).write(byteArrayOf(9))
        assertArrayEquals(byteArrayOf(9), FileByteStore(file).read())
        FileByteStore(file).clear()
        assertNull(FileByteStore(file).read())
    }

    @Test fun noOutsideNameInToString() {
        val store = AttachmentStore(prefs)
        store.profiles.write(profile)
        store.write(attachment)
        assertFalse(store.read().toString().contains("sample-name"))
        assertFalse(store.toString().contains("sample-name"))
        assertFalse(store.profiles.toString().contains("sample-name"))
    }

    // The phone's review button said nothing waited until the app restarted: saved counts are seen at once.
    @Test fun savedReviewCountsAreSeenAtOnce() {
        val store = AttachmentStore(prefs)
        val counts = store.reviewCountsFlow
        assertEquals(com.skywing.api.ReviewCounts(), counts.value)
        store.saveReviewCounts(com.skywing.api.ReviewCounts(scenes = 3, portraits = 2, movies = 1))
        assertEquals(com.skywing.api.ReviewCounts(scenes = 3, portraits = 2, movies = 1), counts.value)
    }

    // The import's notice was never shown (device check, 2026-12-14): its result is kept, and its notice shows once.
    @Test fun anImportResultIsKeptAndItsNoticeShowsOnce() {
        val store = AttachmentStore(prefs)
        assertEquals(null, store.artworkImportUnmatched())
        assertEquals(null, store.artworkImportNotice.value)
        store.saveArtworkImport(unmatched = 3)
        assertEquals(3, store.artworkImportNotice.value)
        assertEquals(3, AttachmentStore(prefs).artworkImportNotice.value)
        store.artworkNoticeSeen()
        assertEquals(null, store.artworkImportNotice.value)
        val later = AttachmentStore(prefs)
        assertEquals("seen stays seen after the app restarts", null, later.artworkImportNotice.value)
        assertEquals(3, later.artworkImportUnmatched())
        later.clear()
        assertEquals(null, later.artworkImportUnmatched())
    }

    /** Phase 4B: sent again after other folders, a restore or a film's new id; only the first time is news. */
    @Test fun theWatchHistoryNoticeShowsOnce() {
        val store = AttachmentStore(prefs)
        assertEquals(null, store.historyNotice.value)
        store.noteHistorySent(ImportSummary(214, 0, 0, emptyList()))
        val line = "Your watch history is on the server: 214 films."
        assertEquals(line, store.historyNotice.value)
        assertEquals("until it was seen, also after a restart", line, AttachmentStore(prefs).historyNotice.value)
        store.historyNoticeSeen()
        assertEquals(null, store.historyNotice.value)
        store.noteHistorySent(ImportSummary(215, 0, 0, emptyList()))
        assertEquals(null, store.historyNotice.value)
        assertEquals(null, AttachmentStore(prefs).historyNotice.value)
        store.clear()
        store.noteHistorySent(ImportSummary(2, 0, 0, emptyList()))
        assertEquals("attached anew", "Your watch history is on the server: 2 films.", store.historyNotice.value)
        store.clear()
        assertEquals(null, store.historyNotice.value)
    }

    @Test fun aFirstTimeWithoutAnyHistoryIsNoNewsLaterEither() {
        val store = AttachmentStore(prefs)
        store.noteHistorySent(ImportSummary(0, 0, 0, emptyList()))
        store.noteHistorySent(ImportSummary(1, 0, 0, emptyList()))
        assertEquals(null, store.historyNotice.value)
    }
}
