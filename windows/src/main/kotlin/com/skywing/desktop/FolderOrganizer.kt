package com.skywing.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.skywing.desktop.network.DrivePaths
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.TreeMap
import java.util.UUID

/*
 * The folder system of the Android app, for Windows: Custom folders (folders you name and fill, drive folders you
 * add, filename collections), Virtual folders (folders you make whose subfolders come from the names in the file
 * names) and the choices that go with them. Nothing here touches files on disk; paths are the library's paths.
 */

/**
 * The three on/off rules that turn a file name into folder names. All on is the Virtual folder rule:
 * [stopAtHyphen] reads only the text before the first "-", [splitAtCommas] makes one folder per comma-separated name
 * (the video is listed in each), and [firstTwoWords] uses the first two words when no hyphen or comma was used.
 */
internal data class GroupingSwitches(
    val stopAtHyphen: Boolean = true,
    val splitAtCommas: Boolean = true,
    val firstTwoWords: Boolean = true,
)

/** A Custom folder you named and filled by hand: chosen folders (each with everything inside it) and single videos. */
internal data class OwnFolder(
    val id: String,
    val name: String,
    val folders: List<String> = emptyList(),
    val files: List<String> = emptyList(),
    /** The Custom folder this one sits inside, or null for one on the Custom folders page. */
    val parentId: String? = null,
    /** Single videos are grouped into folders by name (on) or listed one by one (off). */
    val grouped: Boolean = true,
) {
    val isEmpty: Boolean get() = folders.isEmpty() && files.isEmpty()
}

/**
 * A Custom folder that fills itself: a drive folder you added ([sourcePath], with or without its sub folders) or a
 * filename collection ([term] matched anywhere in the file name, ignoring case).
 */
internal data class MatchFolder(
    val id: String,
    val name: String,
    val term: String,
    val sourcePath: String? = null,
    val includeSubfolders: Boolean = true,
    val hidden: Boolean = false,
)

/**
 * A Virtual folder you made and named ("Hollywood Movies"). It reads the folders and videos you chose; its subfolders
 * (one per name found in the file names) are generated. [renames] and [hidden] are your changes to generated
 * subfolders, keyed by the folder's identity; they survive every rescan.
 */
internal data class VirtualSet(
    val id: String,
    val name: String,
    val folders: List<String> = emptyList(),
    val files: List<String> = emptyList(),
    val renames: Map<String, String> = emptyMap(),
    val hidden: Set<String> = emptySet(),
    val parentId: String? = null,
    /** Library path -> subfolder chosen explicitly by the user. Stored in a separate sidecar file. */
    val manualGroups: Map<String, String> = emptyMap(),
    /** SMB folders and individual videos displayed on this Virtual folder's main page. */
    val directFolders: List<String> = emptyList(),
    val directFiles: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = folders.isEmpty() && files.isEmpty() && directFolders.isEmpty() && directFiles.isEmpty()
}

/** How the folder pages look and which tabs they show, the same choices as Settings on Android. */
internal data class FolderPrefs(
    /** NAME, COUNT, DATE or SIZE. */
    val sort: String = "NAME",
    val descending: Boolean = false,
    val listMode: Boolean = false,
    /** 0 fits as many cards as the window allows; 2 to 5 is a fixed number of columns. */
    val columns: Int = 0,
    /** Visible Folders tabs in order: 0 Custom, 1 Virtual. */
    val tabs: List<Int> = FolderTabs.ALL,
    val tabNames: Map<Int, String> = emptyMap(),
    val virtualRules: GroupingSwitches = GroupingSwitches(),
    val customRules: GroupingSwitches = GroupingSwitches(),
    /** Card width in dp chosen with the grid size buttons on the Videos page and on Folders pages; 0 is the usual size. */
    val videoCardSize: Int = 0,
    val folderCardSize: Int = 0,
    /** Pages whose cards are taller (3:4) instead of landscape, like the card shape button on Android. */
    val tallPages: Set<String> = emptySet(),
)

/** The grid sizes the - and + buttons step through, in dp of card width. */
internal object CardSizes {
    const val SMALL = 135
    const val NORMAL = 188
    const val LARGE = 280
    val STEPS = listOf(88, 104, 120, 135, 150, 170, NORMAL, 210, 230, 255, 280, 310, 340, 380, 420, 470, 520, 580)

    fun of(saved: Int): Int = if (saved in STEPS) saved else NORMAL

    /** The nearest of Small, Medium and Large to [size]; halfway between two goes to the smaller. */
    fun named(size: Int): String =
        listOf(SMALL to "Small", NORMAL to "Medium", LARGE to "Large").minBy { (width, _) -> kotlin.math.abs(width - size) }.second

    /** The next size in [direction] (-1 smaller, +1 larger), or the same at either end. */
    fun step(saved: Int, direction: Int): Int {
        val i = STEPS.indexOf(of(saved))
        return STEPS[(i + direction).coerceIn(0, STEPS.lastIndex)]
    }
}

internal data class OrganizerData(
    val own: List<OwnFolder> = emptyList(),
    val match: List<MatchFolder> = emptyList(),
    val sets: List<VirtualSet> = emptyList(),
    /** Videos filed into a named folder by hand (library path in lower case -> folder name). They win over names. */
    val assignments: Map<String, String> = emptyMap(),
    val prefs: FolderPrefs = FolderPrefs(),
) {
    /**
     * This data without what it keeps about the drive at [root]: folders and videos under it leave the Custom and
     * Virtual folders (the folder itself stays, even empty), and match folders reading from it go.
     */
    fun withoutDrive(root: String): OrganizerData {
        fun on(path: String) = DrivePaths.isUnder(path, root)
        fun off(paths: List<String>) = paths.filterNot(::on)
        return copy(
            own = own.map { it.copy(folders = off(it.folders), files = off(it.files)) },
            match = match.filterNot { it.sourcePath?.let(::on) == true },
            assignments = assignments.filterKeys { !on(it) },
            sets = sets.map {
                it.copy(
                    folders = off(it.folders), files = off(it.files),
                    manualGroups = it.manualGroups.filterKeys { path -> !on(path) },
                    directFolders = off(it.directFolders), directFiles = off(it.directFiles),
                )
            },
        )
    }
}

internal object FolderTabs {
    val ALL = listOf(0, 1)
    val DEFAULTS = listOf("Custom folders", "Virtual folders")

    fun clean(tabs: List<Int>): List<Int> = tabs.filter { it in ALL }.distinct().ifEmpty { ALL }

    /** All tabs in display order: shown ones first in their order, then hidden ones. */
    fun arranged(shown: List<Int>): List<Int> = shown + ALL.filterNot { it in shown }

    /** The shown [order] with [tab] moved to place [to] (kept within the row); a tab not shown changes nothing. */
    fun moved(order: List<Int>, tab: Int, to: Int): List<Int> {
        if (tab !in order) return order
        val rest = order - tab
        return rest.toMutableList().apply { add(to.coerceIn(0, rest.size), tab) }
    }
}

internal fun FolderPrefs.tabName(tab: Int): String = tabNames[tab]?.takeIf { it.isNotBlank() } ?: FolderTabs.DEFAULTS.getOrElse(tab) { "Folders" }

/* ---------- Grouping and membership ---------- */

/** One generated subfolder: every video whose file name gives this name. */
internal data class VirtualGroup(val identity: String, val title: String, val videos: List<WindowsMediaEntry>) {
    val totalSize: Long get() = videos.sumOf { it.size }
    val lastModified: Long get() = videos.maxOfOrNull { it.modified } ?: 0L
}

internal object FolderLogic {
    private fun key(path: String) = path.trim().trimEnd('\\', '/').lowercase(Locale.ROOT)

    /** True when [path] is [folder] itself or anywhere inside it. */
    fun isWithin(path: String, folder: String): Boolean {
        val p = key(path)
        val f = key(folder)
        return p == f || p.startsWith("$f\\")
    }

    private fun parentKey(path: String) = key(path).substringBeforeLast('\\', "")

    /** Everything indexed inside [folders] (with their sub folders) plus the single [files], in library order. */
    fun members(folders: List<String>, files: List<String>, all: List<WindowsMediaEntry>): List<WindowsMediaEntry> {
        if (folders.isEmpty() && files.isEmpty()) return emptyList()
        val prefixes = folders.map { key(it) + "\\" }
        val singles = files.map(::key).toHashSet()
        return all.filter { entry ->
            val lower = entry.path.lowercase(Locale.ROOT)
            lower in singles || prefixes.any { lower.startsWith(it) }
        }
    }

    /** The videos a self-filling Custom folder shows. */
    fun matchVideos(folder: MatchFolder, all: List<WindowsMediaEntry>): List<WindowsMediaEntry> {
        val source = folder.sourcePath
        return when {
            source == null -> all.filter { it.file.name.contains(folder.term.trim(), ignoreCase = true) }
            folder.includeSubfolders -> members(listOf(source), emptyList(), all)
            else -> key(source).let { parent -> all.filter { parentKey(it.path) == parent } }
        }
    }

    /** The names a video is filed under: the folder it was given by hand, otherwise the names in its file name. */
    fun namesOf(entry: WindowsMediaEntry, rules: GroupingSwitches, assignments: Map<String, String>): List<String> =
        assignments[entry.path.lowercase(Locale.ROOT)]?.takeIf { it.isNotBlank() }?.let { listOf(WindowsVirtualNames.display(it)) }
            ?: WindowsVirtualNames.of(entry.file.name, rules)

    /**
     * Files [videos] under their names. A video filed by hand stays only in the folder it was given. The set's renames
     * and hidden folders are applied, so a rescan never undoes them; renaming a folder to the name of another joins them.
     */
    fun buildGroups(
        set: VirtualSet,
        videos: List<WindowsMediaEntry>,
        rules: GroupingSwitches,
        assignments: Map<String, String>,
    ): List<VirtualGroup> {
        val titles = LinkedHashMap<String, String>()
        val members = LinkedHashMap<String, LinkedHashMap<String, WindowsMediaEntry>>()
        for (video in videos) {
            val names = set.manualGroups[video.path.lowercase(Locale.ROOT)]?.let(::listOf)
                ?: namesOf(video, rules, assignments)
            for (name in names) {
                val generated = WindowsVirtualNames.identity(name)
                if (generated in set.hidden) continue
                val title = set.renames[generated] ?: name
                val identity = WindowsVirtualNames.identity(title)
                if (identity in set.hidden) continue
                titles.putIfAbsent(identity, title)
                members.getOrPut(identity) { LinkedHashMap() }[video.path.lowercase(Locale.ROOT)] = video
            }
        }
        return members.map { (identity, byPath) ->
            VirtualGroup(identity, titles.getValue(identity), byPath.values.sortedBy { it.file.name.lowercase(Locale.ROOT) })
        }
    }

    /** [sort] is one of NAME, COUNT, DATE, SIZE. */
    fun sorted(groups: List<VirtualGroup>, sort: String, descending: Boolean): List<VirtualGroup> {
        val base = compareBy<VirtualGroup> { it.title.lowercase(Locale.ROOT) }
        val order: Comparator<VirtualGroup> = when (sort) {
            "COUNT" -> compareBy<VirtualGroup> { it.videos.size }.then(base)
            "DATE" -> compareBy<VirtualGroup> { it.lastModified }.then(base)
            "SIZE" -> compareBy<VirtualGroup> { it.totalSize }.then(base)
            else -> base
        }
        return groups.sortedWith(if (descending) order.reversed() else order)
    }

    /** Single videos of a Custom folder grouped by name: folder identity -> its videos, sorted by name. */
    fun groupByNames(
        videos: List<WindowsMediaEntry>,
        rules: GroupingSwitches,
        assignments: Map<String, String>,
    ): TreeMap<String, List<WindowsMediaEntry>> {
        val out = TreeMap<String, LinkedHashMap<String, WindowsMediaEntry>>()
        for (video in videos) {
            namesOf(video, rules, assignments).forEach { name ->
                out.getOrPut(WindowsVirtualNames.identity(name)) { LinkedHashMap() }[video.path.lowercase(Locale.ROOT)] = video
            }
        }
        return TreeMap(out.mapValues { it.value.values.toList() })
    }

    fun groupTitle(identity: String): String =
        identity.split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(Locale.ROOT) } }

    /** The index letter for a name: its first letter, or "#" for names that start with a digit or symbol. */
    fun sectionLetter(name: String): String {
        val first = name.trim().firstOrNull { it.isLetterOrDigit() } ?: return "#"
        return if (first.isLetter()) first.uppercaseChar().toString() else "#"
    }

    /** An Original folder's card label: its name up to the first hyphen or comma. The full path stays in Details. */
    fun originalLabel(name: String): String {
        val end = name.indexOfFirst { it == '-' || it == ',' }
        return (if (end >= 0) name.substring(0, end) else name).trim().ifEmpty { name }
    }

    /** A folder name you typed, or null when it is empty, too long or has slashes. */
    fun cleanName(name: String): String? =
        name.trim().takeIf { it.isNotEmpty() && it.length <= 100 && '/' !in it && '\\' !in it }
}

/* ---------- Saving ---------- */

/** Keeps [OrganizerData] in one small file next to the library index. */
internal class FolderOrganizerStore(private val testPath: Path? = null) {
    private val path: Path by lazy {
        testPath ?: run {
            val base = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
            Paths.get(base, "SkyWing", "library", "folders.bin")
        }
    }
    private val placementsPath: Path get() = path.resolveSibling("folder-placements.bin")

    /** True once the file exists, so older custom folders are brought over only the first time. */
    fun exists(): Boolean = Files.isRegularFile(path)

    @Synchronized
    fun load(): OrganizerData = try {
        if (!Files.isRegularFile(path)) OrganizerData()
        else {
            val saved = DataInputStream(BufferedInputStream(Files.newInputStream(path))).use { read(it) }
            val placements = loadPlacements()
            saved.copy(sets = saved.sets.map { set ->
                val placement = placements[set.id]
                set.copy(manualGroups = placement?.manualGroups.orEmpty(), directFolders = placement?.directFolders.orEmpty(), directFiles = placement?.directFiles.orEmpty())
            })
        }
    } catch (_: Exception) {
        OrganizerData()
    }

    /**
     * What the files hold, or null when a file exists but can't be read now (open elsewhere, cut short or in another
     * format). Unlike [load], which then gives empty data, nothing may be saved over a null result. No file is empty.
     */
    @Synchronized
    fun read(): OrganizerData? = try {
        if (!Files.exists(path)) OrganizerData()
        else {
            val saved = DataInputStream(BufferedInputStream(Files.newInputStream(path))).use { input ->
                input.mark(8)
                val readable = input.readInt() == MAGIC && input.readInt() in 1..VERSION
                input.reset()
                if (readable) read(input) else null
            }
            val placements = loadPlacementsOrNull()
            if (saved == null || placements == null) null
            else saved.copy(sets = saved.sets.map { set ->
                val placement = placements[set.id]
                set.copy(manualGroups = placement?.manualGroups.orEmpty(), directFolders = placement?.directFolders.orEmpty(), directFiles = placement?.directFiles.orEmpty())
            })
        }
    } catch (_: Exception) {
        null
    }

    @Synchronized
    fun save(data: OrganizerData) {
        Files.createDirectories(path.parent)
        val temporary = path.resolveSibling(path.fileName.toString() + ".tmp")
        DataOutputStream(BufferedOutputStream(Files.newOutputStream(temporary))).use { write(it, data) }
        try {
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
        }
        savePlacements(data.sets)
    }

    private data class SetPlacement(val manualGroups: Map<String, String>, val directFolders: List<String>, val directFiles: List<String>)

    private fun loadPlacements(): Map<String, SetPlacement> = loadPlacementsOrNull() ?: emptyMap()

    /** The placements, none when there is no file, or null when the file exists but can't be read. */
    private fun loadPlacementsOrNull(): Map<String, SetPlacement>? = try {
        if (!Files.exists(placementsPath)) emptyMap() else
            DataInputStream(BufferedInputStream(Files.newInputStream(placementsPath))).use { input ->
                val magic = input.readInt()
                val version = input.readInt()
                if (magic != PLACEMENTS_MAGIC || version !in 1..2) null else
                    buildMap {
                        repeat(input.count()) {
                            val id = input.readUTF()
                            val manual = buildMap { repeat(input.count()) { put(input.readUTF(), input.readUTF()) } }
                            put(id, SetPlacement(manual, if (version >= 2) input.strings() else emptyList(), if (version >= 2) input.strings() else emptyList()))
                        }
                    }
            }
    } catch (_: Exception) { null }

    private fun savePlacements(sets: List<VirtualSet>) {
        val temporary = placementsPath.resolveSibling(placementsPath.fileName.toString() + ".tmp")
        DataOutputStream(BufferedOutputStream(Files.newOutputStream(temporary))).use { out ->
            out.writeInt(PLACEMENTS_MAGIC)
            out.writeInt(2)
            out.writeInt(sets.size)
            sets.forEach { set ->
                out.writeUTF(set.id)
                out.writeInt(set.manualGroups.size)
                set.manualGroups.forEach { (file, group) -> out.writeUTF(file); out.writeUTF(group) }
                out.strings(set.directFolders)
                out.strings(set.directFiles)
            }
        }
        try {
            Files.move(temporary, placementsPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            Files.move(temporary, placementsPath, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun write(out: DataOutputStream, data: OrganizerData) {
        out.writeInt(MAGIC)
        out.writeInt(VERSION)
        out.writeInt(data.own.size)
        data.own.forEach { f ->
            out.writeUTF(f.id); out.writeUTF(f.name); out.strings(f.folders); out.strings(f.files)
            out.writeUTF(f.parentId.orEmpty()); out.writeBoolean(f.grouped)
        }
        out.writeInt(data.match.size)
        data.match.forEach { m ->
            out.writeUTF(m.id); out.writeUTF(m.name); out.writeUTF(m.term); out.writeUTF(m.sourcePath.orEmpty())
            out.writeBoolean(m.includeSubfolders); out.writeBoolean(m.hidden)
        }
        out.writeInt(data.sets.size)
        data.sets.forEach { s ->
            out.writeUTF(s.id); out.writeUTF(s.name); out.strings(s.folders); out.strings(s.files)
            out.writeInt(s.renames.size); s.renames.forEach { (k, v) -> out.writeUTF(k); out.writeUTF(v) }
            out.strings(s.hidden.toList()); out.writeUTF(s.parentId.orEmpty())
        }
        out.writeInt(data.assignments.size)
        data.assignments.forEach { (k, v) -> out.writeUTF(k); out.writeUTF(v) }
        val p = data.prefs
        out.writeUTF(p.sort); out.writeBoolean(p.descending); out.writeBoolean(p.listMode); out.writeInt(p.columns)
        out.writeInt(p.tabs.size); p.tabs.forEach(out::writeInt)
        out.writeInt(p.tabNames.size); p.tabNames.forEach { (k, v) -> out.writeInt(k); out.writeUTF(v) }
        out.rules(p.virtualRules); out.rules(p.customRules)
        out.writeInt(p.videoCardSize); out.writeInt(p.folderCardSize); out.strings(p.tallPages.toList())
    }

    private fun read(input: DataInputStream): OrganizerData {
        if (input.readInt() != MAGIC) return OrganizerData()
        val version = input.readInt()
        if (version !in 1..VERSION) return OrganizerData()
        val own = List(input.count()) {
            OwnFolder(input.readUTF(), input.readUTF(), input.strings(), input.strings(), input.readUTF().ifEmpty { null }, input.readBoolean())
        }
        val match = List(input.count()) {
            MatchFolder(input.readUTF(), input.readUTF(), input.readUTF(), input.readUTF().ifEmpty { null }, input.readBoolean(), input.readBoolean())
        }
        val sets = List(input.count()) {
            val id = input.readUTF()
            val name = input.readUTF()
            val folders = input.strings()
            val files = input.strings()
            val renames = LinkedHashMap<String, String>().apply { repeat(input.count()) { put(input.readUTF(), input.readUTF()) } }
            VirtualSet(id, name, folders, files, renames, input.strings().toSet(), input.readUTF().ifEmpty { null })
        }
        val assignments = HashMap<String, String>().apply { repeat(input.count()) { put(input.readUTF(), input.readUTF()) } }
        val prefs = FolderPrefs(
            sort = input.readUTF(),
            descending = input.readBoolean(),
            listMode = input.readBoolean(),
            columns = input.readInt(),
            tabs = FolderTabs.clean(List(input.count()) { input.readInt() }),
            tabNames = HashMap<Int, String>().apply { repeat(input.count()) { put(input.readInt(), input.readUTF()) } },
            virtualRules = input.rules(),
            customRules = input.rules(),
        ).let { p ->
            // Version 2 added the grid sizes and the taller pages.
            if (version < 2) p else p.copy(videoCardSize = input.readInt(), folderCardSize = input.readInt(), tallPages = input.strings().toSet())
        }
        return OrganizerData(own, match, sets, assignments, prefs.copy(tabNames = prefs.tabNames.filterKeys { it in FolderTabs.ALL }))
    }

    private fun DataInputStream.count(): Int = readInt().also { require(it in 0..MAX_ITEMS) { "Damaged folders file" } }
    private fun DataInputStream.strings(): List<String> = List(count()) { readUTF() }
    private fun DataInputStream.rules() = GroupingSwitches(readBoolean(), readBoolean(), readBoolean())
    private fun DataOutputStream.strings(list: List<String>) { writeInt(list.size); list.forEach(::writeUTF) }
    private fun DataOutputStream.rules(r: GroupingSwitches) { writeBoolean(r.stopAtHyphen); writeBoolean(r.splitAtCommas); writeBoolean(r.firstTwoWords) }

    companion object {
        private const val MAGIC = 0x53574644
        private const val PLACEMENTS_MAGIC = 0x5357504C
        private const val VERSION = 2
        private const val MAX_ITEMS = 200_000
    }
}

/* ---------- The state every screen shares ---------- */

/**
 * The folders and folder choices, shared by every screen so a change shows up everywhere at once. Each change is
 * saved straight away. A change that cannot be made leaves a message in [problem].
 */
internal class Organizer(private val store: FolderOrganizerStore, legacy: () -> List<WindowsCustomFolder> = { emptyList() }) {
    /** False when the folders were present at start-up but could not be read: [data] is then empty, not what was saved. */
    private var startedFromGoodRead = true
    var data by mutableStateOf(loadWithLegacy(legacy))
        private set
    var problem by mutableStateOf<String?>(null)

    private fun loadWithLegacy(legacy: () -> List<WindowsCustomFolder>): OrganizerData {
        if (store.exists()) return store.read() ?: run {
            startedFromGoodRead = false
            store.load()
        }
        // Custom folders made before this version become Custom folders holding the same videos.
        val older = runCatching(legacy).getOrDefault(emptyList())
        val data = OrganizerData(own = older.map { OwnFolder(newId(), it.name, files = it.paths.distinct()) })
        if (older.isNotEmpty()) runCatching { store.save(data) }
        return data
    }

    private fun newId() = UUID.randomUUID().toString()

    private fun edit(block: (OrganizerData) -> OrganizerData): Boolean = try {
        val next = block(data)
        store.save(next)
        data = next
        problem = null
        true
    } catch (error: Exception) {
        problem = error.message ?: "Could not change the folder"
        false
    }

    /**
     * Takes everything about the drive at [root] out of the folders (see [OrganizerData.withoutDrive]) and saves.
     * False, and nothing changed, when the saved folders can't be read now or could not be read at start-up (then
     * [data] is empty): they must never be saved over.
     */
    fun forgetDrive(root: String): Boolean {
        if (!startedFromGoodRead || store.read() == null) return false
        return edit { it.withoutDrive(root) }
    }

    /** The ids of the match folders reading from the drive at [root], so their covers can go with the drive. */
    fun matchFolderIdsOn(root: String): List<String> =
        data.match.filter { it.sourcePath?.let { path -> DrivePaths.isUnder(path, root) } == true }.map { it.id }

    private fun named(name: String): String? = FolderLogic.cleanName(name).also {
        if (it == null) problem = "Enter a folder name without slashes (up to 100 characters)."
    }

    // Folders include everything inside them, so a file inside a chosen folder is not kept twice.
    private fun cleanMembers(folders: Collection<String>, files: Collection<String>): Pair<List<String>, List<String>> {
        val dirs = folders.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }.take(MAX_FOLDERS)
        val singles = files.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
            .filterNot { file -> dirs.any { FolderLogic.isWithin(file, it) } }.take(MAX_FILES)
        return dirs to singles
    }

    /* Custom folders you fill yourself */

    fun createOwn(name: String, parentId: String? = null, files: Collection<String> = emptyList()): String? {
        val clean = named(name) ?: return null
        val id = newId()
        val (_, singles) = cleanMembers(emptyList(), files)
        return if (edit { it.copy(own = it.own + OwnFolder(id, clean, files = singles, parentId = parentId)) }) id else null
    }

    fun renameOwn(id: String, name: String) {
        val clean = named(name) ?: return
        edit { d -> d.copy(own = d.own.map { if (it.id == id) it.copy(name = clean) else it }) }
    }

    /** Removes the folder and the folders inside it from the app. Nothing on disk is touched. */
    fun deleteOwn(id: String) {
        fun withChildren(target: String, all: List<OwnFolder>): Set<String> =
            setOf(target) + all.filter { it.parentId == target }.flatMap { withChildren(it.id, all) }
        edit { d -> val gone = withChildren(id, d.own); d.copy(own = d.own.filterNot { it.id in gone }) }
    }

    fun setOwnMembers(id: String, folders: Collection<String>, files: Collection<String>) {
        val (dirs, singles) = cleanMembers(folders, files)
        edit { d -> d.copy(own = d.own.map { if (it.id == id) it.copy(folders = dirs, files = singles) else it }) }
    }

    fun addToOwn(id: String, files: Collection<String>) {
        val folder = data.own.firstOrNull { it.id == id } ?: return
        setOwnMembers(id, folder.folders, folder.files + files)
    }

    fun takeOutOfOwn(id: String, folders: Collection<String>, files: Collection<String>) {
        val folder = data.own.firstOrNull { it.id == id } ?: return
        val dirs = folders.map { it.lowercase() }.toSet()
        val singles = files.map { it.lowercase() }.toSet()
        setOwnMembers(id, folder.folders.filterNot { it.lowercase() in dirs }, folder.files.filterNot { it.lowercase() in singles })
    }

    fun setOwnGrouped(id: String, grouped: Boolean) {
        edit { d -> d.copy(own = d.own.map { if (it.id == id) it.copy(grouped = grouped) else it }) }
    }

    /* Custom folders that fill themselves */

    fun createCollection(name: String) {
        val clean = named(name) ?: return
        edit { it.copy(match = it.match + MatchFolder(newId(), clean, term = clean)) }
    }

    /** Adds drive folders to Custom folders, each named after the folder (with a number when the name is taken). */
    fun addDriveFolders(paths: Collection<String>, includeSubfolders: Boolean) {
        edit { d ->
            val added = ArrayList(d.match)
            paths.sortedBy { it.lowercase() }.forEach { path ->
                val already = added.any { it.sourcePath.equals(path, ignoreCase = true) && it.includeSubfolders == includeSubfolders }
                if (!already) {
                    val leaf = path.trimEnd('\\').substringAfterLast('\\').ifBlank { path }
                    var name = leaf
                    var suffix = 2
                    while (added.any { it.name.equals(name, ignoreCase = true) }) name = "$leaf (${suffix++})"
                    added += MatchFolder(newId(), name, term = "", sourcePath = path, includeSubfolders = includeSubfolders)
                }
            }
            d.copy(match = added)
        }
    }

    /** Renaming a filename collection also changes what it matches, like on Android. */
    fun renameMatch(id: String, name: String) {
        val clean = named(name) ?: return
        edit { d -> d.copy(match = d.match.map { if (it.id == id) it.copy(name = clean, term = if (it.sourcePath == null) clean else it.term) else it }) }
    }

    fun deleteMatch(id: String) {
        edit { d -> d.copy(match = d.match.filterNot { it.id == id }) }
    }

    fun hideMatch(ids: Collection<String>, hidden: Boolean = true) {
        edit { d -> d.copy(match = d.match.map { if (it.id in ids) it.copy(hidden = hidden) else it }) }
    }

    fun showAllMatch() {
        edit { d -> d.copy(match = d.match.map { it.copy(hidden = false) }) }
    }

    /** Files [paths] into the named folder by hand (Merge into); the name wins over the names in the file names. */
    fun assign(paths: Collection<String>, name: String) {
        val clean = named(name) ?: return
        edit { d -> d.copy(assignments = d.assignments + paths.associate { it.lowercase() to clean }) }
    }

    /* Virtual folders */

    fun createSet(name: String, parentId: String? = null): String? {
        val clean = named(name) ?: return null
        val id = newId()
        return if (edit { it.copy(sets = it.sets + VirtualSet(id, clean, parentId = parentId)) }) id else null
    }

    fun renameSet(id: String, name: String) {
        val clean = named(name) ?: return
        edit { d -> d.copy(sets = d.sets.map { if (it.id == id) it.copy(name = clean) else it }) }
    }

    fun deleteSet(id: String) {
        fun withChildren(target: String, all: List<VirtualSet>): Set<String> =
            setOf(target) + all.filter { it.parentId == target }.flatMap { withChildren(it.id, all) }
        edit { d -> val gone = withChildren(id, d.sets); d.copy(sets = d.sets.filterNot { it.id in gone }) }
    }

    fun setSetMembers(id: String, folders: Collection<String>, files: Collection<String>) {
        val (dirs, singles) = cleanMembers(folders, files)
        edit { d -> d.copy(sets = d.sets.map { if (it.id == id) it.copy(folders = dirs, files = singles) else it }) }
    }

    fun addToSet(id: String, files: Collection<String>) {
        val set = data.sets.firstOrNull { it.id == id } ?: return
        setSetMembers(id, set.folders, set.files + files)
    }

    /**
     * Makes one top-level Virtual folder per drive folder, named after it (with a number when a top-level Virtual folder
     * has that name), reading that folder. A folder a top-level Virtual folder already reads on its own is skipped.
     */
    fun addDriveFoldersAsSets(paths: Collection<String>) {
        edit { d ->
            val sets = ArrayList(d.sets)
            paths.sortedBy { it.lowercase() }.forEach { path ->
                val top = sets.filter { it.parentId == null }
                if (top.none { it.folders.size == 1 && it.folders[0].equals(path, ignoreCase = true) }) {
                    val leaf = path.trimEnd('\\').substringAfterLast('\\').ifBlank { path }
                    var name = leaf
                    var suffix = 2
                    while (top.any { it.name.equals(name, ignoreCase = true) }) name = "$leaf (${suffix++})"
                    sets += VirtualSet(newId(), name, folders = listOf(path))
                }
            }
            d.copy(sets = sets)
        }
    }

    /** Stops the Virtual folder reading [path] (any case); its single videos and what its main page shows stay. */
    fun removeSetFolder(id: String, path: String) {
        val set = data.sets.firstOrNull { it.id == id } ?: return
        setSetMembers(id, set.folders.filterNot { it.equals(path, ignoreCase = true) }, set.files)
    }

    fun setDirectSetMembers(id: String, folders: Collection<String>, files: Collection<String>) {
        val (dirs, singles) = cleanMembers(folders, files)
        edit { d -> d.copy(sets = d.sets.map { if (it.id == id) it.copy(directFolders = dirs, directFiles = singles) else it }) }
    }

    /** Keeps added videos in the named virtual subfolder even when their file names suggest another group. */
    fun addToSetGroup(id: String, group: String, folders: Collection<String>, files: Collection<String>, all: List<WindowsMediaEntry>) {
        val set = data.sets.firstOrNull { it.id == id } ?: return
        val name = named(group) ?: return
        val addedVideos = FolderLogic.members(folders.toList(), files.toList(), all)
        val (dirs, singles) = cleanMembers(set.folders + folders, set.files + files)
        val placed = addedVideos.associate { it.path.lowercase(Locale.ROOT) to name }
        edit { d -> d.copy(sets = d.sets.map {
            if (it.id == id) it.copy(folders = dirs, files = singles, manualGroups = it.manualGroups + placed) else it
        }) }
    }

    /** Updates explicit memberships after a real video file is renamed. */
    fun renameVideoPath(old: String, new: String) {
        val before = old.lowercase(Locale.ROOT)
        val after = new.lowercase(Locale.ROOT)
        edit { d -> d.copy(
            own = d.own.map { it.copy(files = it.files.map { path -> if (path.equals(old, true)) new else path }) },
            sets = d.sets.map { set -> set.copy(
                files = set.files.map { path -> if (path.equals(old, true)) new else path },
                directFiles = set.directFiles.map { path -> if (path.equals(old, true)) new else path },
                manualGroups = set.manualGroups.mapKeys { (path, _) -> if (path == before) after else path },
            ) },
            assignments = d.assignments.mapKeys { (path, _) -> if (path == before) after else path },
        ) }
    }

    /**
     * Only the name in the app changes. Giving it the name of another subfolder joins the two. Returns the subfolder's
     * identity under its new name, or null when nothing was saved.
     */
    fun renameSubfolder(setId: String, identity: String, name: String): String? {
        val clean = named(name)?.let(WindowsVirtualNames::display) ?: return null
        val saved = edit { d ->
            d.copy(sets = d.sets.map { set ->
                if (set.id != setId) set else {
                    // A folder already renamed keeps its original name as the key, so rename every entry that points at it.
                    val had = set.renames.any { WindowsVirtualNames.identity(it.value) == identity }
                    val next = if (had) set.renames.mapValues { (_, v) -> if (WindowsVirtualNames.identity(v) == identity) clean else v }
                    else set.renames + (identity to clean)
                    set.copy(renames = next.filterNot { (k, v) -> k == WindowsVirtualNames.identity(v) })
                }
            })
        }
        return if (saved) WindowsVirtualNames.identity(clean) else null
    }

    fun hideSubfolders(setId: String, identities: Collection<String>) {
        edit { d -> d.copy(sets = d.sets.map { if (it.id == setId) it.copy(hidden = it.hidden + identities) else it }) }
    }

    /** Brings back one hidden subfolder (the Undo of Hide); the others stay hidden. */
    fun restoreSubfolder(setId: String, identity: String) = restoreSubfolders(setId, listOf(identity))

    /** Brings back several hidden subfolders in one save; the others stay hidden. */
    fun restoreSubfolders(setId: String, identities: Collection<String>) {
        val back = identities.toSet()
        edit { d -> d.copy(sets = d.sets.map { if (it.id == setId) it.copy(hidden = it.hidden - back) else it }) }
    }

    fun restoreSubfolders(setId: String) {
        edit { d -> d.copy(sets = d.sets.map { if (it.id == setId) it.copy(hidden = emptySet()) else it }) }
    }

    /* Choices */

    fun updatePrefs(change: (FolderPrefs) -> FolderPrefs) {
        edit { d -> d.copy(prefs = change(d.prefs).let { it.copy(tabs = FolderTabs.clean(it.tabs)) }) }
    }

    /** Picking the same sort again reverses it, like on Android. */
    fun selectSort(sort: String) = updatePrefs { p ->
        if (p.sort == sort) p.copy(descending = !p.descending) else p.copy(sort = sort, descending = false)
    }

    companion object {
        const val MAX_FOLDERS = 100
        const val MAX_FILES = 5000
    }
}
