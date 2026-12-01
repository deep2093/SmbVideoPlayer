package com.skywing.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Browses a Windows share through the current Windows sign-in. No credentials are stored. */
internal class WindowsShareBrowser {
    data class Entry(val file: File, val directory: Boolean)
    data class Listing(val entries: List<Entry>, val truncated: Boolean)

    fun shareRoot(address: String): Path {
        val clean = address.trim().trimEnd('\\', '/')
        require(clean.startsWith("\\\\")) { "Enter a network path such as \\\\server\\share" }
        val components = clean.removePrefix("\\\\").split('\\')
        require(components.size >= 2 && components[0].isNotBlank() && components[1].isNotBlank()) {
            "Enter both the server and share name"
        }
        require(components.none { it == "." || it == ".." || it.isBlank() }) { "Invalid network path" }
        return Paths.get(clean).normalize()
    }

    suspend fun list(root: Path, directory: Path): Listing = withContext(Dispatchers.IO) {
        val safeDirectory = directory.normalize()
        require(safeDirectory.startsWith(root)) { "Folder is outside the selected share" }
        require(Files.isDirectory(safeDirectory)) { "Network folder is unavailable" }
        val entries = ArrayList<Entry>()
        var truncated = false
        Files.newDirectoryStream(safeDirectory).use { stream ->
            for (path in stream) {
                val isDirectory = Files.isDirectory(path)
                if (!isDirectory && !VideoFiles.isVideo(path.fileName.toString())) continue
                if (entries.size == 500) { truncated = true; break }
                entries += Entry(path.toFile(), isDirectory)
            }
        }
        Listing(entries.sortedWith(compareBy<Entry> { !it.directory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.file.name }), truncated)
    }

    data class ScanResult(val files: List<FoundVideo>, val truncated: Boolean)

    /**
     * The videos under [directory]; a folder [skip] accepts isn't entered. By default that is where another moved share
     * lives (M4 item 5, spec 5.2), so every scan, from a sync or from Add or Update library, lists it once only.
     */
    suspend fun scan(root: Path, directory: Path = root, limit: Int = 20_000, skip: ((Path) -> Boolean)? = null): ScanResult = withContext(Dispatchers.IO) {
        val safeDirectory = directory.normalize()
        require(safeDirectory.startsWith(root)) { "Folder is outside the selected share" }
        require(Files.isDirectory(safeDirectory)) { "Network folder is unavailable" }
        val files = LinkedHashMap<String, FoundVideo>()
        val truncated = VideoFiles.walk(safeDirectory, files, limit, skip ?: otherPlaces(root))
        ScanResult(files.values.sortedBy { it.file.name.lowercase() }, truncated)
    }

    companion object {
        /** Folders under [root] that are where a share other than [root]'s own (its key) lives now. */
        fun otherPlaces(root: Path): (Path) -> Boolean {
            val key = ShareHosts.canonical(root.toString())
            return { ShareMoves.isOtherPlace(ShareHosts.mainAddress(it.toString()), key) }
        }
    }
}
