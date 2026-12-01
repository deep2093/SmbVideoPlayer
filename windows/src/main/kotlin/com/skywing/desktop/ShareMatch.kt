package com.skywing.desktop

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import kotlin.math.abs

/** A file as a folder listing gives it: name, size and date (milliseconds). */
internal data class Listed(val name: String, val size: Long, val modified: Long)

/** How many of a sample of an old share's videos were found at a new place. */
internal data class MatchResult(val found: Int, val sampled: Int) {
    /** At least 3 found, and at least 80% of the sample (M4 item 5, spec 5.6). */
    val clears: Boolean get() = sampled >= MIN && found >= MIN && found * 5 >= sampled * 4

    private companion object {
        const val MIN = 3
    }
}

/**
 * Is the share at a new place the old one? Up to [SAMPLE] of the old share's videos, spread across its folders, are
 * looked up by listing their folders at the place: one listing per folder, at most [MAX_LISTINGS]. No video is
 * opened and nothing is written (M4 item 5).
 */
internal object ShareMatch {
    const val SAMPLE = 12
    const val MAX_LISTINGS = 12

    private const val HOUR = 3_600_000L
    private const val CLOSE = 2_000L
    private const val MAX_SHIFT = 14 * HOUR

    /** Up to [SAMPLE] entries, one from each folder in turn, so small folders are sampled as well as big ones. */
    fun sample(entries: List<WindowsMediaEntry>): List<WindowsMediaEntry> {
        val folders = entries.sortedBy { it.path.lowercase() }.groupBy { it.path.substringBeforeLast('\\').lowercase() }.values
            .sortedBy { it.first().path.lowercase() }.map { it.iterator() }
        val picked = ArrayList<WindowsMediaEntry>()
        while (picked.size < SAMPLE && folders.any { it.hasNext() }) {
            for (folder in folders) {
                if (picked.size == SAMPLE) break
                if (folder.hasNext()) picked += folder.next()
            }
        }
        return picked
    }

    /**
     * The same file: the same name (ignoring case) and size, and a date within 2 s, or off by a whole number of hours up
     * to 14 (FAT and exFAT disks keep local time, so a disk moved between devices can shift).
     */
    fun sameFile(entry: WindowsMediaEntry, listed: Listed): Boolean {
        if (!listed.name.equals(entry.path.substringAfterLast('\\'), ignoreCase = true) || listed.size != entry.size) return false
        val apart = abs(listed.modified - entry.modified)
        if (apart <= CLOSE) return true
        if (apart > MAX_SHIFT + CLOSE) return false
        val offHour = apart % HOUR
        return offHour <= CLOSE || HOUR - offHour <= CLOSE
    }

    /**
     * Looks for a sample of [entries] (one share's, filed under [key]) at [place]. [list] lists one folder and returns
     * null when it can't be listed; its videos then count as not found.
     */
    fun check(entries: List<WindowsMediaEntry>, key: String, place: String, list: (String) -> List<Listed>?): MatchResult {
        val root = key.trim().trimEnd('\\', '/')
        val at = place.trim().trimEnd('\\', '/')
        val sampled = sample(entries.filter { under(it.path, root) })
        val byFolder = sampled.groupBy { at + it.path.substring(root.length).substringBeforeLast('\\', "") }
        var found = 0
        for ((folder, wanted) in byFolder.entries.take(MAX_LISTINGS)) {
            val listing = list(folder) ?: continue
            found += wanted.count { entry -> listing.any { sameFile(entry, it) } }
        }
        return MatchResult(found, sampled.size)
    }

    /**
     * The files in [folder] from its listing, or null when it can't be listed. No file is opened or asked about: one
     * level of a file-tree walk hands over the attributes the Windows listing already carries (the JDK's walker uses
     * them; `Files.readAttributes` on a listed path would ask the drive again for every file), as [VideoFiles.walk] does.
     */
    fun listFolder(folder: String): List<Listed>? = try {
        val start = Paths.get(folder)
        val found = ArrayList<Listed>()
        Files.walkFileTree(start, emptySet(), 1, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (attrs.isRegularFile) found += Listed(file.fileName.toString(), attrs.size(), attrs.lastModifiedTime().toMillis())
                return FileVisitResult.CONTINUE
            }

            // One entry that can't be read leaves the rest; a folder that can't be listed fails the whole listing.
            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = if (file == start) throw exc else FileVisitResult.CONTINUE
        })
        found
    } catch (_: Exception) {
        // A folder that is missing, can't be read, or whose drive went away: its videos count as not found.
        null
    }

    private fun under(path: String, root: String): Boolean =
        path.length > root.length && path.regionMatches(0, root, 0, root.length, ignoreCase = true) && path[root.length] == '\\'
}
