package com.skywing.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * M4 item 5: a moved drive is recognised by the names, sizes and dates of a sample of its videos, read from folder
 * listings at the new place (no video is opened). Documentation addresses; the listings are fakes.
 */
class ShareMatchTest {
    private val key = """\\192.0.2.250\USB"""
    private val place = """\\198.51.100.5\Media"""
    private val date = 1_650_000_000_000L

    private fun entry(relative: String, size: Long = 100, modified: Long = date) =
        WindowsMediaEntry("""$key\$relative""", "SMB:old", "SMB", "Old", size, modified)

    /** Lists [entries] at the place as they are, and counts the folders it was asked for. */
    private class Lister(entries: List<WindowsMediaEntry>, key: String, place: String, private val unreadable: Set<String> = emptySet()) {
        val asked = mutableListOf<String>()
        private val folders = entries.groupBy({ (place + it.path.substring(key.length)).substringBeforeLast('\\').lowercase() }) {
            Listed(it.path.substringAfterLast('\\'), it.size, it.modified)
        }

        fun list(folder: String): List<Listed>? {
            asked += folder
            if (folder.lowercase() in unreadable) return null
            return folders[folder.lowercase()].orEmpty()
        }
    }

    @Test
    fun allSampledVideosFound() {
        val entries = listOf(entry("""Films\a.mp4"""), entry("""Films\b.mp4"""), entry("""Films\c.mp4"""), entry("""Shows\d.mp4"""), entry("""Shows\e.mp4"""))
        val result = ShareMatch.check(entries, key, place, Lister(entries, key, place)::list)
        assertEquals(MatchResult(5, 5), result)
        assertTrue(result.clears)
    }

    @Test
    fun aDateTwoSecondsOffStillMatches() {
        assertTrue(ShareMatch.sameFile(entry("a.mp4"), Listed("a.mp4", 100, date + 2_000)))
    }

    @Test
    fun aWholeHourShiftMatches() {
        assertTrue(ShareMatch.sameFile(entry("a.mp4"), Listed("a.mp4", 100, date + 3_600_000)))
        assertTrue(ShareMatch.sameFile(entry("a.mp4"), Listed("a.mp4", 100, date - 10 * 3_600_000L + 1_000)))
    }

    @Test
    fun aFifteenHourShiftDoesNot() {
        assertFalse(ShareMatch.sameFile(entry("a.mp4"), Listed("a.mp4", 100, date + 15 * 3_600_000L)))
        assertFalse(ShareMatch.sameFile(entry("a.mp4"), Listed("a.mp4", 100, date + 1_800_000)))
    }

    @Test
    fun aDifferentSizeDoesNot() {
        assertFalse(ShareMatch.sameFile(entry("a.mp4"), Listed("a.mp4", 101, date)))
    }

    @Test
    fun nameCaseIsIgnored() {
        assertTrue(ShareMatch.sameFile(entry("Film.MP4"), Listed("film.mp4", 100, date)))
    }

    @Test
    fun fewerThanThreeVideosNeverClear() {
        val entries = listOf(entry("a.mp4"), entry("b.mp4"))
        val result = ShareMatch.check(entries, key, place, Lister(entries, key, place)::list)
        assertEquals(MatchResult(2, 2), result)
        assertFalse(result.clears)
    }

    @Test
    fun eightyPercentIsTheBar() {
        assertTrue(MatchResult(8, 10).clears)
        assertFalse(MatchResult(7, 10).clears)
    }

    @Test
    fun oneFolderIsListedOnce() {
        val entries = (1..12).map { entry("""Films\$it.mp4""") }
        val lister = Lister(entries, key, place)
        assertEquals(MatchResult(12, 12), ShareMatch.check(entries, key, place, lister::list))
        assertEquals(listOf("""$place\Films"""), lister.asked)
    }

    @Test
    fun atMostTwelveListings() {
        val entries = (1..30).map { entry("""Folder $it\v.mp4""") }
        val lister = Lister(entries, key, place)
        val result = ShareMatch.check(entries, key, place, lister::list)
        assertEquals(12, result.sampled)
        assertTrue(lister.asked.size <= ShareMatch.MAX_LISTINGS)
        assertEquals(lister.asked.size, lister.asked.toSet().size)
    }

    @Test
    fun theSampleReachesSmallFolders() {
        val entries = (1..100).map { entry("""A\$it.mp4""") } + listOf("B", "C", "D", "E").map { entry("""$it\v.mp4""") }
        val folders = ShareMatch.sample(entries).map { it.path.substringBeforeLast('\\').substringAfterLast('\\') }.toSet()
        assertTrue(folders.containsAll(listOf("B", "C", "D", "E")), "sampled folders: $folders")
    }

    /** A listing gives each file's name, size and date, leaves sub-folders out, and is null for a missing folder. */
    @Test
    fun aListingGivesFilesWithTheirSizesAndDates() {
        val folder = java.nio.file.Files.createTempDirectory("skywing-listing-")
        try {
            val file = folder.resolve("a.mp4")
            java.nio.file.Files.write(file, ByteArray(3))
            file.toFile().setLastModified(date)
            java.nio.file.Files.createDirectories(folder.resolve("Sub"))
            assertEquals(listOf(Listed("a.mp4", 3, date)), ShareMatch.listFolder(folder.toString()))
            kotlin.test.assertNull(ShareMatch.listFolder(folder.resolve("Missing").toString()))
        } finally {
            folder.toFile().deleteRecursively()
        }
    }

    @Test
    fun aFolderThatCannotBeListedCountsAsNotFound() {
        val entries = listOf(entry("""A\1.mp4"""), entry("""A\2.mp4"""), entry("""A\3.mp4"""), entry("""B\4.mp4"""), entry("""B\5.mp4"""), entry("""B\6.mp4"""))
        val lister = Lister(entries, key, place, unreadable = setOf("""$place\B""".lowercase()))
        assertEquals(MatchResult(3, 6), ShareMatch.check(entries, key, place, lister::list))
    }
}
