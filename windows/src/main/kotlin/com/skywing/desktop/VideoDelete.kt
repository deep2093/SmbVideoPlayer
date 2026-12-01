package com.skywing.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import java.awt.Desktop
import java.io.File
import java.io.IOException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Deletes real videos and drive folders (owner, 2026-11-29): on this PC they go to the Recycle Bin ([trash]), on a
 * network drive ([isNetwork]) they are deleted for good, folders with everything inside. The library and the playback
 * marks then forget what is gone, so every page shows the change at once.
 */
internal class VideoDeleteService(
    private val library: LibraryModel,
    private val records: PlaybackRecords,
    private val trash: (File) -> Unit = ::moveToRecycleBin,
    private val isNetwork: (String) -> Boolean = NetworkPaths::isNetwork,
) {
    /**
     * Deletes [targets] in order. One that can't be deleted stops there with an [IOException] that names it and says
     * why. The library and the marks forget only what is known to be gone: what this delete removed on a network drive,
     * what is no longer on a drive that is still there after the Recycle Bin. A share that stops answering, a drive that
     * is pulled out or a file Windows skipped is never taken for deleted. A target that isn't there is left alone.
     */
    suspend fun delete(targets: List<File>): Unit = withContext(Dispatchers.IO) {
        try {
            targets.forEach { target ->
                if (isWholeDrive(target)) throw IOException("SkyWing never deletes a whole drive or share (${target.absolutePath}).")
                if (!target.exists()) throw IOException("“${target.name}” isn't there any more, or its drive can't be reached.")
                val failure = if (isNetwork(target.absolutePath)) {
                    val gone = HashSet<String>()
                    runCatching { deleteForGood(target, gone) }.exceptionOrNull().also { forget(library.store.load().filter { it.path.lowercase(Locale.ROOT) in gone }) }
                } else {
                    runCatching { trash(target) }.exceptionOrNull().also { forgetTrashed(target) }
                }
                if (failure is Explained) throw failure
                if (failure != null) throw IOException("Could not delete “${target.name}”: ${reason(failure)}", failure)
            }
        } finally {
            library.changed()
        }
    }

    /** After the Recycle Bin: forgets [target]'s entries that are no longer there, while the drive above it still is. */
    private fun forgetTrashed(target: File) {
        val above = target.absoluteFile.parentFile ?: return
        if (!Files.isDirectory(above.toPath())) return
        val key = deletedKey(target)
        forget(library.store.load().filter { atOrUnder(it.path, key) && Files.notExists(it.file.toPath()) })
    }

    /** Drops [gone] from the library with their playback marks. */
    private fun forget(gone: List<WindowsMediaEntry>) {
        if (gone.isEmpty()) return
        val paths = gone.mapTo(HashSet()) { it.path.lowercase(Locale.ROOT) }
        library.store.removeWhere { it.path.lowercase(Locale.ROOT) in paths }
        records.forget(gone.map { it.file })
    }

    /**
     * Deletes [target] for good, a folder deepest first, and puts what went into [gone] (as the library writes paths).
     * A junction or a link inside is removed itself and never gone through: what it points to stays. A file that can't
     * go (another program has it open) stays with the folders above it, the rest still goes, and it is named at the end.
     */
    private fun deleteForGood(target: File, gone: MutableSet<String>) {
        val root = target.toPath()
        fun remove(path: Path) { Files.delete(path); gone += deletedKey(path.toFile()) }
        val top = Files.readAttributes(root, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (!top.isDirectory || top.isOther || top.isSymbolicLink) return remove(root)
        var first: Pair<Path, IOException>? = null
        fun note(path: Path, e: IOException) { if (first == null) first = path to e }
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (dir == root || !(attrs.isOther || attrs.isSymbolicLink)) return FileVisitResult.CONTINUE
                try { remove(dir) } catch (e: IOException) { note(dir, e) }
                return FileVisitResult.SKIP_SUBTREE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                try { remove(file) } catch (e: IOException) { note(file, e) }
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                note(file, exc)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                exc?.let { note(dir, it) }
                try { remove(dir) } catch (e: DirectoryNotEmptyException) { /* it holds what could not go */ } catch (e: IOException) { note(dir, e) }
                return FileVisitResult.CONTINUE
            }
        })
        first?.let { (path, e) -> throw Explained("Not everything in “${target.name}” could be deleted. “${path.fileName}”: ${reason(e)}", e) }
        // Something new arrived while it was deleted: say so instead of reporting it gone.
        if (Files.exists(root, LinkOption.NOFOLLOW_LINKS)) throw Explained("“${target.name}” could not be deleted completely: something new is in it.", null)
    }

    /** A failure whose message already says what happened. */
    private class Explained(message: String, cause: Throwable?) : IOException(message, cause)

    private fun reason(failure: Throwable): String = when (failure) {
        is java.nio.file.FileSystemException -> failure.reason ?: "Windows refused it."
        else -> failure.message ?: "Windows refused it."
    }.trimEnd('.') + "."
}

/** [paths] (with a [prefix], only those that start with it) that are still in the [library] (lower-cased paths). */
internal fun stillInLibrary(paths: Set<String>, library: Set<String>, prefix: String = ""): Set<String> =
    paths.filterTo(LinkedHashSet()) { !it.startsWith(prefix) || it.removePrefix(prefix).lowercase(Locale.ROOT) in library }

/** A deleted target as the library writes paths, lower case, without a closing slash. */
private fun deletedKey(target: File): String = ShareHosts.canonical(target.absolutePath).lowercase(Locale.ROOT).trimEnd('\\', '/')

private fun atOrUnder(path: String, key: String): Boolean {
    val lower = path.lowercase(Locale.ROOT)
    return lower == key || lower.startsWith("$key\\") || lower.startsWith("$key/")
}

/** Whether [file] is a whole drive (`D:\`) or a whole share (`\\server\share`): never deleted, never offered. */
internal fun isWholeDrive(file: File): Boolean {
    val path = runCatching { file.absoluteFile.toPath() }.getOrNull() ?: return true
    val root = path.root ?: return true
    return path.toString().trimEnd('\\', '/').equals(root.toString().trimEnd('\\', '/'), ignoreCase = true)
}

/** Moves [file] (or a folder with everything inside) to the Recycle Bin, or throws when Windows can't. */
internal fun moveToRecycleBin(file: File) {
    val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
    if (desktop == null || !desktop.isSupported(Desktop.Action.MOVE_TO_TRASH)) throw IOException("this PC has no Recycle Bin SkyWing can use.")
    if (!desktop.moveToTrash(file)) throw IOException("Windows could not move it to the Recycle Bin.")
}

/** What the Delete dialog says: where the [targets] go, and that it can't be undone on a network drive. */
internal data class DeleteWarning(val title: String, val text: String, val confirm: String)

internal fun deleteWarning(
    targets: List<File>,
    isNetwork: (String) -> Boolean = NetworkPaths::isNetwork,
    isFolder: (File) -> Boolean = File::isDirectory,
): DeleteWarning {
    val network = targets.count { isNetwork(it.absolutePath) }
    val forGood = network > 0
    val confirm = if (forGood) "Delete permanently" else "Delete"
    val one = targets.singleOrNull()
    if (one != null) {
        val folder = isFolder(one)
        val name = "“${one.name}”"
        return DeleteWarning(
            if (folder) "Delete this folder?" else "Delete this video?",
            when {
                folder && forGood -> "$name and everything inside it are on a network drive, so they are deleted for good. This can't be undone."
                folder -> "$name and everything inside it go to the Recycle Bin."
                forGood -> "$name is on a network drive, so it is deleted for good. This can't be undone."
                else -> "$name goes to the Recycle Bin."
            },
            confirm,
        )
    }
    return DeleteWarning(
        "Delete ${targets.size} videos?",
        when (network) {
            0 -> "They go to the Recycle Bin."
            targets.size -> "They are on a network drive, so they are deleted for good. This can't be undone."
            else -> "Some are on a network drive and are deleted for good. This can't be undone. The rest go to the Recycle Bin."
        },
        confirm,
    )
}

/**
 * Asks before [targets] are deleted, then deletes them with [delete]. A delete that fails says why here and changes
 * nothing more; [onDismiss] runs when the dialog closes. The warning is worked out off the screen thread (a network
 * folder may answer slowly).
 */
@Composable
internal fun DeleteDialog(targets: List<File>, delete: suspend (List<File>) -> Unit, onDismiss: () -> Unit) {
    val theme = LocalSkyTheme.current
    val scope = rememberCoroutineScope()
    val warning by produceState<DeleteWarning?>(null, targets) { value = withContext(Dispatchers.IO) { deleteWarning(targets) } }
    var error by remember(targets) { mutableStateOf<String?>(null) }
    var busy by remember(targets) { mutableStateOf(false) }
    val shown = warning ?: return
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = theme.menu,
        titleContentColor = theme.ink,
        textContentColor = theme.ink,
        title = { Text(shown.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(shown.text, color = theme.muted)
                error?.let { Text(it, color = theme.accent, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            SkyButton(shown.confirm, {
                busy = true
                scope.launch {
                    try { delete(targets); onDismiss() }
                    catch (e: Exception) { error = e.message ?: "Could not delete it." }
                    finally { busy = false }
                }
            }, enabled = !busy && error == null)
        },
        dismissButton = { SkyButton(if (error == null) "Cancel" else "Close", onDismiss, enabled = !busy, primary = false) },
    )
}
