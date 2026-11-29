package com.skywing.desktop

import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.prefs.Preferences
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B20: the watch history and the This PC folders live in small JSON files, moved once from the registry. */
class JsonStoresTest {
    private val folder: Path = Files.createTempDirectory("skywing-json-stores")
    private val legacyParent: Preferences = Preferences.userRoot().node("skywing-tests")
    private val legacyName = "b20-" + UUID.randomUUID()

    @AfterTest fun cleanUp() {
        folder.toFile().deleteRecursively()
        legacy()?.removeNode()
    }

    private fun legacy(): Preferences? = if (legacyParent.nodeExists(legacyName)) legacyParent.node(legacyName) else null

    private fun history() = WindowsPlaybackHistoryStore(folder.resolve("history.json")) { legacy() }

    private fun recordsInFile() = JsonParser.parseString(Files.readString(folder.resolve("history.json"))).asJsonObject.getAsJsonArray("records")

    @Test fun historyIsKeptInAJsonFileThatANewStoreReadsBack() {
        val video = folder.resolve("Clip.mkv").toFile()
        history().saveProgress(video, 120.0, 1_000.0)

        val records = history().load()
        assertEquals(listOf(video.absolutePath), records.map { it.path })
        assertEquals(120.0, records.single().position)
        assertEquals(1, recordsInFile().size())
        assertFalse(Files.exists(folder.resolve("history.json.tmp")), "the temporary file is moved into place")
    }

    /** An older SkyWing reads the same four fields, so "hidden" is only written for a removed video. */
    @Test fun hiddenIsWrittenOnlyForAVideoRemovedFromContinueWatching() {
        val video = folder.resolve("Clip.mkv").toFile()
        history().saveProgress(video, 120.0, 1_000.0)
        assertFalse(recordsInFile()[0].asJsonObject.has("hidden"))

        history().hide(listOf(video))

        assertTrue(recordsInFile()[0].asJsonObject.get("hidden").asBoolean)
        assertEquals(120.0, recordsInFile()[0].asJsonObject.get("position").asDouble)
    }

    @Test fun aHistoryFileWithoutHiddenReadsAsShown() {
        Files.writeString(
            folder.resolve("history.json"),
            """{"records":[{"path":"Clip.mkv","position":100.0,"duration":1000.0,"updated":5}]}""",
        )

        assertFalse(history().load().single().hidden)
    }

    @Test fun registryHistoryMovesOnceKeepingEveryRecordThenTheRegistryValuesGo() {
        legacyParent.node(legacyName).apply {
            // The third video was watched to the end, so it isn't shown, but it moves too.
            listOf(Triple("C:\\v\\a.mkv", 100.0, 1L), Triple("C:\\v\\b.mkv", 200.0, 2L), Triple("C:\\v\\c.mkv", 990.0, 3L))
                .forEachIndexed { index, (path, position, updated) ->
                    put("path.$index", path)
                    putDouble("position.$index", position)
                    putDouble("duration.$index", 1_000.0)
                    putLong("updated.$index", updated)
                }
            putInt("count", 3)
            flush()
        }

        assertEquals(listOf("C:\\v\\b.mkv", "C:\\v\\a.mkv"), history().load().map { it.path })
        assertEquals(3, recordsInFile().size())
        assertNull(legacy(), "the registry values are removed once the file holds them")

        // Values an older SkyWing writes to the registry again aren't read: the move runs once.
        legacyParent.node(legacyName).apply {
            put("path.0", "C:\\v\\d.mkv")
            putDouble("position.0", 50.0)
            putDouble("duration.0", 1_000.0)
            putInt("count", 1)
            flush()
        }
        assertEquals(listOf("C:\\v\\b.mkv", "C:\\v\\a.mkv"), history().load().map { it.path })
    }

    @Test fun aDamagedHistoryFileIsSetAsideNotWrittenOver() {
        val file = folder.resolve("history.json")
        val cut = "{\"version\":1,\"records\":[{\"path\":\"C:\\\\v\\\\a.mkv\",\"position\":1"
        Files.writeString(file, cut)

        assertEquals(emptyList(), history().load())
        assertEquals(cut, Files.readString(folder.resolve("history.json.damaged")))
        val video = folder.resolve("Clip.mkv").toFile()
        history().saveProgress(video, 120.0, 1_000.0)
        assertEquals(listOf(video.absolutePath), history().load().map { it.path })
    }

    @Test fun thisPcFoldersMoveFromTheRegistryAndAreSavedAsJson() {
        val first = folder.resolve("first").toString()
        val second = folder.resolve("second").toString()
        legacyParent.node(legacyName).apply {
            put("folder.0", first)
            put("folder.1", second)
            putInt("count", 2)
            flush()
        }
        fun store() = LocalFolderStore(folder.resolve("local-folders.json")) { legacy() }

        assertEquals(listOf(first, second), store().load())
        assertNull(legacy())
        val third = folder.resolve("third").toString()
        assertEquals(listOf(first, second, third), store().add(third))
        assertEquals(listOf(first, third), store().remove(second))
        assertEquals(listOf(first, third), store().load())
    }

    /**
     * At start the Folders page and the library scan each make a store and read the folders at the same moment. The
     * one that finds no file first must still get the folders when the other one moves them and removes the registry
     * values in between; before, it got none and the start-up scan found no videos.
     */
    @Test fun twoStoresReadingTheFoldersAtOnceBothGetThemWhileOneMovesThem() {
        val library = folder.resolve("Library").toString()
        legacyParent.node(legacyName).apply {
            put("folder.0", library)
            putInt("count", 1)
            flush()
        }
        val path = folder.resolve("local-folders.json")
        val lateStoreInMove = CountDownLatch(1)
        val otherStoreDone = CountDownLatch(1)
        // This store has found no file and is about to read the registry; it waits there for the other store's move.
        val late = LocalFolderStore(path) {
            lateStoreInMove.countDown()
            otherStoreDone.await(2, TimeUnit.SECONDS)
            legacy()
        }
        val other = LocalFolderStore(path) { legacy() }
        val otherResult = CompletableFuture<List<String>>()
        thread {
            try {
                lateStoreInMove.await()
                otherResult.complete(other.load())
            } catch (e: Throwable) {
                otherResult.completeExceptionally(e)
            } finally {
                otherStoreDone.countDown()
            }
        }

        assertEquals(listOf(library), late.load(), "the store that reached the registry first")
        assertEquals(listOf(library), otherResult.get(10, TimeUnit.SECONDS), "the store that started second")
        assertNull(legacy(), "the folders moved once")
    }

    @Test fun theOldCustomFoldersAreRemovedFromTheRegistry() {
        // Custom folders moved to folders.bin earlier; the registry still holds one value per video.
        legacyParent.node(legacyName).apply {
            put("name.0", "Films")
            putInt("members.0", 1)
            put("path.0.0", "C:\\v\\a.mkv")
            putInt("count", 1)
            flush()
        }
        val store = WindowsCustomFolderStore { legacy() }
        assertEquals(1, store.load().size)

        store.clear()
        assertNull(legacy())
        assertTrue(store.load().isEmpty())
    }
}
