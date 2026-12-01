package com.skywing.desktop

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.skywing.desktop.ui.adaptive.Adaptive
import com.skywing.desktop.ui.adaptive.AutoColumns
import com.google.gson.JsonObject
import com.skywing.desktop.network.DrivePaths
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/** The shape of a card's picture: the aspect ratio (width over height) it is drawn at. */
internal object CardAspect {
    const val SCENE = 16f / 9f
    const val POSTER = 2f / 3f
    const val PORTRAIT = 3f / 4f
}

/** How one page shows its cards: the shape of actor and folder pictures, of video pictures, the size, and grid or list. */
internal data class PageView(
    val actorPortrait: Boolean = false,
    val videoPoster: Boolean = false,
    val size: Int = CardSizes.NORMAL,
    val list: Boolean = false,
) {
    val folderAspect: Float get() = if (actorPortrait) CardAspect.PORTRAIT else CardAspect.SCENE
    val videoAspect: Float get() = if (videoPoster) CardAspect.POSTER else CardAspect.SCENE
}

internal enum class ActorLayout { HEADER, STUDIO }

/** Every remembered view: the last choice (for a page with none yet), each page's own, and two app-wide choices. */
internal data class ViewsData(
    val last: PageView = PageView(),
    val pages: Map<String, PageView> = emptyMap(),
    val actorLayout: ActorLayout = ActorLayout.HEADER,
    /** The actor page's old Keep menu open pin: no longer used, kept as it was so an earlier SkyWing still finds it. */
    val keepMenuOpen: Boolean = false,
    /** The Folders tab used last (0 Custom, 1 Virtual); Folders opens on it, on Virtual folders the first time. */
    val foldersTab: Int = 1,
    /** The Fold menu switch (small batch, owner 2026-12-01): the wide menu shows only its icons, on every page. */
    val foldMenu: Boolean = false,
) {
    /** These views without the pages of folders on the drive at [root] (page keys `orig:` + the folder's path in lower case). */
    fun withoutDrive(root: String): ViewsData =
        copy(pages = pages.filterKeys { page -> !(page.startsWith("orig:") && DrivePaths.isUnder(page.removePrefix("orig:"), root)) })
}

/**
 * The views kept on this PC in views.json as
 * `{"version":1,"last":{...},"pages":{"<page>":{...}},"actorLayout":"HEADER","keepMenuOpen":false,"foldersTab":1,"foldMenu":false}`.
 * An older SkyWing reads the file as before and skips `foldersTab` and `foldMenu`.
 * With no file yet, [load] starts from the old organizer settings. A file that can't be read, has another version or
 * has the wrong shape gives the defaults and is never written over for the rest of the session. A null [path] keeps
 * nothing on disk.
 */
internal class LibraryViewStore(path: Path? = libraryFile("views.json")) {
    private val file = path?.let(::JsonFile)
    private val lock: Any = file?.lock ?: Any()
    private var blocked = false

    fun load(seed: FolderPrefs): ViewsData = synchronized(lock) {
        when (val read = file?.read() ?: JsonFile.Read.Missing) {
            JsonFile.Read.Missing -> seeded(seed)
            JsonFile.Read.Locked -> block()
            is JsonFile.Read.Found -> parse(read.root) ?: block()
        }
    }

    fun save(data: ViewsData): Unit = synchronized(lock) {
        if (blocked) return
        file?.write(toJson(data))
    }

    private fun block(): ViewsData {
        blocked = true
        return ViewsData()
    }

    private fun seeded(seed: FolderPrefs): ViewsData {
        val last = PageView(size = CardSizes.of(seed.folderCardSize), list = seed.listMode)
        val pages = LinkedHashMap<String, PageView>()
        // The Videos page kept its own size (0 meant Medium), so it does not move to the folders' size.
        pages[VIDEOS_PAGE] = last.copy(size = CardSizes.of(seed.videoCardSize))
        seed.tallPages.forEach { page -> pages[page] = (pages[page] ?: last).copy(actorPortrait = true, videoPoster = true) }
        return ViewsData(last = last, pages = pages)
    }

    private fun parse(root: JsonObject): ViewsData? = runCatching {
        if (root.get("version")?.asInt != 1) return null
        val pages = root.get("pages")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        ViewsData(
            last = view(root.get("last")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null),
            pages = pages.entrySet().associate { (page, record) -> page to view(record.takeIf { it.isJsonObject }?.asJsonObject ?: return null) },
            actorLayout = root.get("actorLayout")?.asString?.let { name -> ActorLayout.entries.firstOrNull { it.name == name } } ?: ActorLayout.HEADER,
            keepMenuOpen = root.get("keepMenuOpen")?.asBoolean ?: false,
            foldersTab = runCatching { root.get("foldersTab")?.asInt }.getOrNull()?.takeIf { it in FolderTabs.ALL } ?: 1,
            foldMenu = runCatching { root.get("foldMenu")?.asBoolean }.getOrNull() ?: false,
        )
    }.getOrNull()

    private fun view(o: JsonObject) = PageView(
        actorPortrait = o.get("actorPortrait")?.asBoolean ?: false,
        videoPoster = o.get("videoPoster")?.asBoolean ?: false,
        size = CardSizes.of(o.get("size")?.asInt ?: CardSizes.NORMAL),
        list = o.get("list")?.asBoolean ?: false,
    )

    private fun json(v: PageView) = JsonObject().apply {
        addProperty("actorPortrait", v.actorPortrait)
        addProperty("videoPoster", v.videoPoster)
        addProperty("size", v.size)
        addProperty("list", v.list)
    }

    private fun toJson(data: ViewsData) = JsonObject().apply {
        addProperty("version", 1)
        add("last", json(data.last))
        add("pages", JsonObject().apply { data.pages.forEach { (page, v) -> add(page, json(v)) } })
        addProperty("actorLayout", data.actorLayout.name)
        addProperty("keepMenuOpen", data.keepMenuOpen)
        addProperty("foldersTab", data.foldersTab)
        addProperty("foldMenu", data.foldMenu)
    }
}

/**
 * The views of every page, held in Compose state so a change shows at once. Each change is saved off the screen thread,
 * in order, so the last one wins; a save that fails leaves the choice in effect for this session.
 */
internal class LibraryViews(private val store: LibraryViewStore, seed: FolderPrefs) {
    var data by mutableStateOf(store.load(seed))
        private set

    /** The page's own view, or the last choice made anywhere when it has none yet. */
    fun of(page: String): PageView = data.pages[page] ?: data.last

    fun change(page: String, transform: (PageView) -> PageView) {
        val next = transform(of(page))
        commit(data.copy(last = next, pages = data.pages + (page to next)))
    }

    /** Called after every size change, so the app can let a fixed column count from Settings give way to the size. */
    var onSizeChange: () -> Unit = {}

    /** Smaller (-1) or larger (+1) cards on [page]. */
    fun step(page: String, direction: Int) = setSize(page, CardSizes.step(of(page).size, direction))

    fun medium(page: String) = setSize(page, CardSizes.NORMAL)

    /** Sets the size; [onSizeChange] is told only when the size really changed, and a failing hook is ignored. */
    fun setSize(page: String, size: Int) {
        val before = of(page).size
        change(page) { it.copy(size = size) }
        if (of(page).size != before) {
            try {
                onSizeChange()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * The size pages start at until their own View menu changes it (Settings › Pages and cards › Picture size). Pages with
     * their own view keep theirs. [onSizeChange] is told only when the size really changed.
     */
    fun setSizeForNewPages(size: Int) {
        val before = data.last.size
        commit(data.copy(last = data.last.copy(size = size)))
        if (data.last.size != before) {
            try {
                onSizeChange()
            } catch (_: Exception) {
            }
        }
    }

    fun setListEverywhere(list: Boolean) =
        commit(data.copy(last = data.last.copy(list = list), pages = data.pages.mapValues { it.value.copy(list = list) }))

    fun setLayout(layout: ActorLayout) = commit(data.copy(actorLayout = layout))

    fun setKeepMenuOpen(keep: Boolean) = commit(data.copy(keepMenuOpen = keep))

    fun setFoldMenu(fold: Boolean) = commit(data.copy(foldMenu = fold))

    /** Keeps the Folders tab now shown, so the next start opens on it. */
    fun setFoldersTab(tab: Int) {
        if (tab in FolderTabs.ALL && tab != data.foldersTab) commit(data.copy(foldersTab = tab))
    }

    /** Forgets the pages of folders on the drive at [root] and saves the views. */
    fun forgetDrive(root: String) {
        val next = data.withoutDrive(root)
        if (next != data) commit(next)
    }

    fun reset() = commit(ViewsData())

    /** Waits until every change so far is saved (for tests). */
    fun flush() = flushAll()

    private fun commit(next: ViewsData) {
        data = next
        try {
            writer.execute {
                try {
                    store.save(next)
                } catch (_: Exception) {
                }
            }
        } catch (_: RejectedExecutionException) {
        }
    }

    companion object {
        /** Waits until every save so far, of any instance, is written: on close, and in tests. */
        fun flushAll() {
            runCatching { writer.submit {}.get(10, TimeUnit.SECONDS) }
        }

        private val writer = Executors.newSingleThreadExecutor { task -> Thread(task, "skywing-views-writer").apply { isDaemon = true } }
    }
}

/** These prefs with the column count back on Auto, so a chosen card size shows. */
internal fun FolderPrefs.autoColumns(): FolderPrefs = if (columns == 0) this else copy(columns = 0)

/**
 * Where the user is in Folders, starting on the tab used last ([ViewsData.foldersTab], Virtual folders the first time;
 * owner, 2026-11-29). Each tab change is kept in [views] for the next start.
 */
@Composable
internal fun rememberHub(views: LibraryViews): HubState {
    val hub = remember(views) { HubState().apply { tab = views.data.foldersTab } }
    LaunchedEffect(hub) { snapshotFlow { hub.tab }.collect { views.setFoldersTab(it) } }
    return hub
}

/** The views of the app. With none provided (a bare test) they are kept in memory only. */
internal val LocalLibraryViews = staticCompositionLocalOf { LibraryViews(LibraryViewStore(null), FolderPrefs()) }

/** The grid columns for [view]: one row per item in a list, a fixed number chosen in Settings, otherwise by size. */
internal fun cells(view: PageView, columns: Int, adaptive: Adaptive): GridCells = when {
    view.list -> GridCells.Fixed(1)
    columns in 2..5 -> GridCells.Fixed(columns)
    CardSizes.of(view.size) == CardSizes.NORMAL -> AutoColumns(adaptive)
    else -> GridCells.Adaptive(CardSizes.of(view.size).dp)
}

/** What Ctrl with a key does to the card size: +1 larger, -1 smaller, 0 back to Medium, null for any other key. */
internal fun viewKeyAction(key: Key, ctrl: Boolean, inTextField: Boolean): Int? = when {
    !ctrl || inTextField -> null
    key == Key.Equals || key == Key.Plus || key == Key.NumPadAdd -> 1
    key == Key.Minus || key == Key.NumPadSubtract -> -1
    key == Key.Zero || key == Key.NumPad0 -> 0
    else -> null
}

/** Ctrl with + - or 0 resizes the cards of [page]. Keys only reach a grid when focus is in it, never a text field's. */
@Composable
internal fun Modifier.viewKeys(page: String): Modifier {
    val views = LocalLibraryViews.current
    return onPreviewKeyEvent { event ->
        val action = if (event.type == KeyEventType.KeyDown) viewKeyAction(event.key, event.isCtrlPressed, inTextField = false) else null
        when (action) {
            null -> false
            0 -> { views.medium(page); true }
            else -> { views.step(page, action); true }
        }
    }
}

/**
 * The View menu's rows (owner, 2026-11-30, canvas board 2): Folder pictures on a page with folder or actor cards
 * ([actors]), Video pictures on one with video cards ([videos]), Size and Show as. Each row shows what is chosen now
 * and opens its choices beside it, with a dot on the one in use.
 */
internal fun viewMenu(
    view: PageView,
    actors: Boolean,
    videos: Boolean,
    change: ((PageView) -> PageView) -> Unit,
    setSize: (Int) -> Unit,
): List<MenuAction> {
    fun choice(label: String, on: Boolean, shortcut: String? = null, act: () -> Unit) =
        MenuAction(label, chosen = on, shortcut = shortcut, action = act)
    val size = CardSizes.named(view.size)
    return buildList {
        if (actors) add(
            MenuAction(
                "Folder pictures", SkyIcon.Folder, hint = if (view.actorPortrait) "Portrait" else "Landscape",
                children = listOf(
                    choice("Portrait", view.actorPortrait) { change { it.copy(actorPortrait = true) } },
                    choice("Landscape", !view.actorPortrait) { change { it.copy(actorPortrait = false) } },
                ),
            ),
        )
        if (videos) add(
            MenuAction(
                "Video pictures", SkyIcon.Movie, hint = if (view.videoPoster) "Poster" else "Scene",
                children = listOf(
                    choice("Scene (16:9)", !view.videoPoster) { change { it.copy(videoPoster = false) } },
                    choice("Poster (2:3)", view.videoPoster) { change { it.copy(videoPoster = true) } },
                ),
            ),
        )
        add(
            MenuAction(
                "Size", SkyIcon.AspectRatio, hint = size,
                children = listOf(
                    choice("Small", size == "Small") { setSize(CardSizes.SMALL) },
                    choice("Medium", size == "Medium", shortcut = "Ctrl+0") { setSize(CardSizes.NORMAL) },
                    choice("Large", size == "Large") { setSize(CardSizes.LARGE) },
                ),
            ),
        )
        add(
            MenuAction(
                "Show as", SkyIcon.Grid, hint = if (view.list) "List" else "Grid",
                children = listOf(
                    choice("Grid", !view.list) { change { it.copy(list = false) } },
                    choice("List", view.list) { change { it.copy(list = true) } },
                ),
            ),
        )
    }
}

/**
 * The page's View menu ([viewMenu]: picture shapes for [actors] and [videos], the size, and grid or list) as one item
 * of its ⋮ (small batch, owner 2026-12-01: "move view toolbar in 3 dot menu").
 */
@Composable
internal fun viewAction(page: String, actors: Boolean, videos: Boolean): MenuAction {
    val views = LocalLibraryViews.current
    return MenuAction(
        "View", SkyIcon.Grid,
        children = viewMenu(views.of(page), actors, videos, change = { views.change(page, it) }, setSize = { views.setSize(page, it) }),
    )
}

/** Select in a page's ⋮ (owner, 2026-12-01): starts selecting with nothing picked; a tap then picks a card. */
internal fun selectAction(enabled: Boolean, start: () -> Unit): MenuAction = MenuAction("Select", SkyIcon.Check, enabled = enabled, action = start)

/** A page's ⋮: [select] (none where there is nothing to pick) and [view] first, then what the page had, as its own group. */
internal fun pageMenu(select: MenuAction?, view: MenuAction, rest: List<MenuAction>): List<MenuAction> =
    listOfNotNull(select, view) + rest.mapIndexed { index, action -> if (index == 0) action.copy(dividerBefore = true) else action }
