package com.skywing.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Actor pages: which videos were watched to the end is kept on this PC in watched.json. */
class WatchedStoreTest {
    private val folder: Path = Files.createTempDirectory("skywing-watched")

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    private fun store() = WindowsWatchedStore(folder.resolve("watched.json"))

    private fun video(name: String) = folder.resolve(name).toFile()

    private fun key(name: String) = ShareHosts.canonical(video(name).absolutePath).lowercase()

    @Test fun markedVideoIsReadBackByANewStore() {
        store().mark(video("Clip.mkv"))

        assertTrue(key("Clip.mkv") in store().load())
        assertEquals(key("Clip.mkv"), key("Clip.mkv").lowercase())
    }

    @Test fun unmarkRemovesTheMark() {
        val watched = store()
        watched.mark(video("Clip.mkv"))
        watched.unmark(video("Clip.mkv"))

        assertTrue(store().load().isEmpty())
    }

    @Test fun renameMovesTheMark() {
        val watched = store()
        watched.mark(video("Old.mkv"))
        watched.renamePath(video("Old.mkv").absolutePath, video("New.mkv").absolutePath)

        val loaded = store().load()
        assertFalse(key("Old.mkv") in loaded)
        assertTrue(key("New.mkv") in loaded)
    }

    @Test fun unreadableFileIsNeverOverwritten() {
        // A folder where the file should be can't be read as a file, like a file another program holds open.
        val blocked = folder.resolve("watched.json")
        Files.createDirectory(blocked)
        val watched = WindowsWatchedStore(blocked)

        watched.mark(video("Clip.mkv"))
        watched.unmark(video("Clip.mkv"))
        watched.renamePath("a", "b")

        assertTrue(Files.isDirectory(blocked))
        assertEquals(0, Files.list(blocked).use { it.count() })
        assertTrue(watched.load().isEmpty())
    }

    // Small batch polish (owner, 2026-12-01: "played fully like 85% or 90%"; 90% agreed): watched at 90% of the length.
    @Test fun finishedAtNinetyPercent() {
        assertTrue(finishedAt(900.0, 1000.0))
        assertFalse(finishedAt(899.9, 1000.0))
        assertFalse(finishedAt(10.0, 0.0))
        assertFalse(finishedAt(Double.NaN, 1000.0))
        // A two-hour film counts at its end credits, a one-minute clip at 54 s.
        assertTrue(finishedAt(6480.0, 7200.0))
        assertFalse(finishedAt(6479.9, 7200.0))
        assertTrue(finishedAt(54.0, 60.0))
        assertFalse(finishedAt(53.9, 60.0))
    }

    @Test fun continueWatchingDropsAVideoPastNinetyPercent() {
        val history = WindowsPlaybackHistoryStore(folder.resolve("history.json")) { null }
        history.saveProgress(video("Kept.mkv"), 800.0, 1_000.0)
        history.saveProgress(video("Done.mkv"), 910.0, 1_000.0)

        assertEquals(listOf("Kept.mkv"), history.load().map { File(it.path).name })
    }

    @Test fun markAsWatchedAndUnwatchedShowOnlyWhenTheyChangeSomething() {
        assertEquals(true to false, watchedActions(watched = 0, videos = 3))
        assertEquals(true to true, watchedActions(watched = 1, videos = 3))
        assertEquals(false to true, watchedActions(watched = 3, videos = 3))
        assertEquals(false to false, watchedActions(watched = 0, videos = 0))
    }

    @Test fun historyForgetRemovesTheResumeRecord() {
        val history = WindowsPlaybackHistoryStore(folder.resolve("history.json")) { null }
        history.saveProgress(video("Clip.mkv"), 120.0, 1_000.0)
        history.forget(video("Clip.mkv"))

        assertTrue(history.load().isEmpty())
    }

    @Test fun fileOfAnotherVersionOrShapeIsNeverOverwritten() {
        val path = folder.resolve("watched.json")
        val text = """{"version":2,"watched":"x"}"""
        Files.writeString(path, text)
        val watched = WindowsWatchedStore(path)

        watched.mark(video("Clip.mkv"))

        assertEquals(text, Files.readString(path))
        assertTrue(watched.load().isEmpty())
    }
}
