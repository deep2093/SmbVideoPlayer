package com.deepak.videolibrary.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.R
import com.deepak.videolibrary.ServiceLocator
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.vpn.VpnState
import com.deepak.videolibrary.vpn.WireGuardManager
import kotlinx.coroutines.launch

/*
 * Settings, redesigned (owner, 2026-12-15: "make setting easy ... too manu buttons ... need a linear design with ease
 * of understanding"). One list of pages in four groups (see SettingsPages.kt), each row showing what is set now, a
 * search over every page's rows, and pages made of plain rows (SettingsRows.kt). On a wide screen the list stays on
 * the left and the page opens beside it.
 */

/** From this width the list and the page sit side by side. */
private val SPLIT_WIDTH = 840.dp

/** The page beside the list on a wide screen until one is picked. */
private const val FIRST_WIDE_PAGE = "Theme"

/** What is typed on the Network drive page. Kept while Settings is open, so a look at another page loses nothing. */
private class DriveForm(saved: SmbSettings) {
    var host by mutableStateOf(saved.host)
    var alternates by mutableStateOf(saved.alternateHosts)
    var share by mutableStateOf(saved.share)
    var root by mutableStateOf(saved.rootPath)
    var user by mutableStateOf(saved.username)
    var password by mutableStateOf(saved.password)
    var domain by mutableStateOf(saved.domain)
    var requireSigning by mutableStateOf(saved.requireSigning)
    var requireEncryption by mutableStateOf(saved.requireEncryption)
    var savePassword by mutableStateOf(saved.savePassword)

    fun current() = SmbSettings(
        host = host,
        share = share,
        rootPath = root,
        username = user,
        password = password,
        savePassword = savePassword,
        domain = domain,
        requireSigning = requireSigning,
        requireEncryption = requireEncryption,
        alternateHosts = alternates,
    )
}

@Composable
fun SettingsScreen(vm: LibraryViewModel, onPreviewVideo: (com.deepak.videolibrary.data.VideoEntity) -> Unit = {}) {
    // The open page and the list's scroll position survive tab changes during this app session.
    var section by vm.ui::settingsSection
    // Before the hidden-items list can take the screen, so what is typed survives a look at it too.
    val drive = remember { DriveForm(vm.settings) }
    // A page with something not saved asks before any way out of it: the arrow, Back, or another page of the list.
    val guard = remember { LeaveGuard() }
    if (vm.ui.flag("settings.hidden")) {
        // No sliding bar of its own: it starts below the bars.
        Box(Modifier.fillMaxSize().belowPageTop()) { HiddenItemsScreen(vm) { vm.ui.setFlag("settings.hidden", false) } }
        return
    }
    val open: (String) -> Unit = { id ->
        when (id) {
            // Two rows on the list open something that is not a Settings page.
            "WhatsNew" -> vm.ui.whatsNewOpen = true
            "Hidden" -> guard.leave { vm.ui.setFlag("settings.hidden", true) }
            // The page that is open already is not left.
            else -> if (id != section) guard.leave { section = id }
        }
    }
    val listScroll = remember { ScrollState(vm.ui.settingsScroll) }
    DisposableEffect(listScroll) { onDispose { vm.ui.settingsScroll = listScroll.value } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= SPLIT_WIDTH
        val studio = LocalLibraryTheme.current.studio
        val motion = LocalStudioMotion.current
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        // Back goes up one level. Beside the list there is nothing above a page, so Back leaves Settings as usual.
        BackHandler(enabled = if (wide) section?.let(::settingsParent) != null else section != null) {
            guard.leave { section = section?.let(::settingsParent) }
        }
        if (wide) {
            val shown = section ?: FIRST_WIDE_PAGE
            Row(Modifier.fillMaxSize()) {
                SettingsPane(vm, "Settings", onBack = null, scroll = listScroll, modifier = Modifier.width(380.dp).fillMaxHeight()) {
                    SettingsList(vm, selected = shown.substringBefore('/'), open = open)
                }
                AnimatedContent(
                    targetState = shown,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    transitionSpec = {
                        studio?.settingsTransition(motion, wide = true, opening = true, rtl = rtl)
                            ?: (fadeIn(tween(180)) togetherWith fadeOut(tween(120)))
                    },
                    label = "settings_page_fade",
                ) { page ->
                    val parent = settingsParent(page)
                    SettingsPane(vm, settingsTitle(page), onBack = if (parent == null) null else ({ guard.leave { section = parent } }), scroll = rememberScrollState()) {
                        SettingsPageContent(vm, page, drive, guard, onPreviewVideo, open)
                    }
                }
            }
        } else {
            AnimatedContent(
                targetState = section,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    // Deeper page: slides in from the right; going back: from the left.
                    val opening = (targetState?.count { it == '/' }?.plus(1) ?: 0) > (initialState?.count { it == '/' }?.plus(1) ?: 0)
                    if (studio != null) studio.settingsTransition(motion, wide = false, opening = opening, rtl = rtl)
                    else slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { width -> if (opening) width else -width } togetherWith
                        slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { width -> if (opening) -width else width }
                },
                label = "settings_page_slide",
            ) { page ->
                if (page == null) {
                    SettingsPane(vm, "Settings", onBack = null, scroll = listScroll) { SettingsList(vm, selected = null, open = open) }
                } else {
                    SettingsPane(vm, settingsTitle(page), onBack = { guard.leave { section = settingsParent(page) } }, scroll = rememberScrollState()) {
                        SettingsPageContent(vm, page, drive, guard, onPreviewVideo, open)
                    }
                }
            }
        }
    }
}

/** One scrolling column with its title over it: the list, or a page. */
@Composable
private fun SettingsPane(
    vm: LibraryViewModel,
    title: String,
    onBack: (() -> Unit)?,
    scroll: ScrollState,
    modifier: Modifier = Modifier.fillMaxSize(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val header = rememberCollapsingHeader()
    // Each pane has the top of the window to itself: two stand side by side on a tablet, and one slides over another.
    PageTopSlot(LocalPageTop.current?.inset ?: 0, modifier) {
    OnScrollTopRequest(vm) { scroll.animateScrollTo(0) }
    Box(Modifier.fillMaxSize().nestedScroll(header.connection), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            CollapsingHeader(header, resetKey = title) {
                Row(
                    Modifier.fillMaxWidth().padding(start = if (onBack == null) 16.dp else 8.dp, end = 16.dp, top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onBack != null) {
                        IconButton(onClick = settingsClick(onBack)) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back to Settings") }
                    }
                    // Reuse the page's tile from the settings list.
                    if ((LocalLibraryTheme.current.liquid || LocalLibraryTheme.current.studio != null) && SETTINGS_PAGES.any { it.title == title }) {
                        SettingsIconTile(title, 30.dp)
                        androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
                    }
                    Text(
                        title, modifier = Modifier.weight(1f).semantics { heading() },
                        style = if (LocalLibraryTheme.current.studio != null) MaterialTheme.typography.headlineLarge
                        else MaterialTheme.typography.titleLarge,
                    )
                }
            }
            Column(
                Modifier.fillMaxSize().imePadding().verticalScroll(scroll)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .padding(bottom = if (floatingPadding(vm)) 100.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }
    }
}

/** The first page: a search field, then every page in its group, each with what is set now at the right. */
@Composable
private fun SettingsList(vm: LibraryViewModel, selected: String?, open: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val studio = LocalLibraryTheme.current.studio != null
    PillTextField(
        value = query,
        onValueChange = { query = it },
        label = "Search settings",
        modifier = Modifier.fillMaxWidth(),
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = if (query.isEmpty()) null else ({
            IconButton(onClick = settingsClick { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear search") }
        }),
    )
    if (query.isNotBlank()) {
        val serverOnly = vm.serverNow.collectAsStateWithLifecycle().value?.serverOnly == true
        val hits = remember(query, studio, serverOnly) { searchSettings(query, studio, serverOnly) }
        if (hits.isEmpty()) {
            Text(
                "No settings match \"${query.trim()}\". Try a different word.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 16.dp),
            )
        } else {
            SettingsGroup {
                hits.forEach { hit ->
                    val page = settingsTitle(hit.page)
                    RowGo(
                        hit.label, value = page.takeIf { it != hit.label },
                        leading = if (studio || LocalLibraryTheme.current.liquid) ({ SettingsIconTile(page) }) else null,
                    ) { open(hit.page) }
                }
            }
        }
        return
    }
    // Phase 4C: follows attaching and leaving at once (a server-only device has no Network drive page).
    val serverOnlyList = vm.serverNow.collectAsStateWithLifecycle().value?.serverOnly == true
    SETTINGS_GROUPS.forEachIndexed { index, group ->
        SettingsGroup(group, modifier = Modifier.studioEnter(group, index * 28)) {
            settingsListPages(serverOnlyList).filter { it.group == group }.forEach { page ->
                RowGo(
                    page.title,
                    value = settingsValue(vm, page.id),
                    selected = page.id == selected,
                    leading = { SettingsIconTile(page.title) },
                ) { open(page.id) }
            }
        }
    }
}

/** What a page is set to now, for its row on the list. Null where one short word would not say it. */
@Composable
private fun settingsValue(vm: LibraryViewModel, id: String): String? {
    val context = LocalContext.current
    return when (id) {
        "Drive" -> vm.settings.host.ifBlank { "Not set up" }
        "Server" -> {
            val server by vm.serverNow.collectAsStateWithLifecycle()
            when {
                server?.serverOnly == true -> "On (no drive)"
                server != null -> "On"
                else -> "Off"
            }
        }
        "Vpn" -> {
            val state by remember(context) { WireGuardManager.get(context) }.state.collectAsState()
            when (state) {
                is VpnState.Connected -> "Connected"
                VpnState.Connecting -> "Connecting"
                VpnState.NoConfig -> "Not set up"
                else -> "Off"
            }
        }
        "Scan" -> {
            val count by vm.videoCount.collectAsStateWithLifecycle()
            "%,d videos".format(count)
        }
        "Hidden" -> {
            val hidden by vm.hiddenList.collectAsStateWithLifecycle()
            if (hidden.isEmpty()) "None" else hidden.size.toString()
        }
        "Matching" -> {
            val options by remember(context) { ServiceLocator.get(context) }.sceneMetadataPreferences.settings.collectAsStateWithLifecycle()
            if (options.enabled && options.allowedOnlineLookup) "On" else "Off"
        }
        "Theme" -> themeSummary()
        "Banner" -> {
            val library by vm.namespace.collectAsStateWithLifecycle()
            if (rememberBannerSettings(library).value.on) "On" else "Off"
        }
        "Layout" -> if (vm.videoListMode) "List" else "Grid"
        "Diagnostics" -> if (AppDiagnostics.enabled(context)) "On" else "Off"
        "WhatsNew" -> remember(context) { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() }
        else -> null
    }
}

@Composable
private fun SettingsPageContent(
    vm: LibraryViewModel,
    page: String,
    drive: DriveForm,
    guard: LeaveGuard,
    onPreviewVideo: (com.deepak.videolibrary.data.VideoEntity) -> Unit,
    open: (String) -> Unit,
) {
    when (page) {
        "Drive" -> DrivePage(vm, drive)
        "Server" -> {
            // Phase 4C: while nothing is set up, pairing here is server-only (no drive to match); otherwise as before.
            val videos by vm.videoCount.collectAsStateWithLifecycle()
            val server by vm.serverNow.collectAsStateWithLifecycle()
            SkyWingServerSettings(
                onSetup = { open("Server/Setup") },
                serverOnly = com.deepak.videolibrary.server.firstRunChoice(vm.driveSaved(), server != null, videos),
            )
        }
        "Server/Setup" -> ArtworkSetupSettings(vm.ui.artworkSetup, guard, onLeave = { open("Server") })
        "Vpn" -> VpnSettings()
        "Scan" -> {
            SyncAndThumbnailsSettings(vm, scan = true, thumbnails = false, refresh = false)
            AutomaticSyncSummary()
        }
        "Artwork" -> {
            SceneMetadataSettingsSection(vm, onPreviewVideo = onPreviewVideo, part = "artwork")
            ArtworkSettingsSection(vm, part = "artwork")
            SyncAndThumbnailsSettings(vm, scan = false, thumbnails = true)
            ResetChoicesGroup(vm)
        }
        "Artwork/Review" -> {
            SceneMetadataSettingsSection(vm, onPreviewVideo = onPreviewVideo, part = "review")
            ArtworkSettingsSection(vm, part = "review")
        }
        "Artwork/Movies" -> SceneMetadataSettingsSection(vm, onPreviewVideo = onPreviewVideo, part = "movies")
        "Artwork/Portraits" -> SceneMetadataSettingsSection(vm, onPreviewVideo = onPreviewVideo, part = "portraits")
        // One call for both halves, so the page has the section's prompts once.
        "Matching" -> SceneMetadataSettingsSection(vm, onPreviewVideo = onPreviewVideo, part = "matching")
        "Player" -> PlayerSettings()
        "Theme" -> ThemeSettings()
        "Banner" -> BannerPage(vm)
        "Layout" -> LayoutPage(vm)
        "Backup" -> LibraryBackupActions(vm)
        "Diagnostics" -> DiagnosticsSettings()
        else -> Unit
    }
}

/**
 * The network drive: how it is doing and one Test button at the top, then what to sign in with. The fields stay on
 * the page (a first set-up fills several at once), and nothing is saved until Save.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrivePage(vm: LibraryViewModel, form: DriveForm) {
    val saved = vm.settings
    val test = vm.testState
    val keyboardScope = rememberCoroutineScope()
    val passwordBringIntoView = remember { BringIntoViewRequester() }
    SettingsGroup {
        RowState(
            title = when (test) {
                TestState.Running -> "Testing"
                is TestState.Success -> "Connection works"
                is TestState.Failure -> "Can't connect"
                TestState.Idle -> when {
                    saved.host.isBlank() -> "Not set up"
                    saved.share.isBlank() -> saved.host
                    else -> "${saved.share} on ${saved.host}"
                }
            },
            detail = when (test) {
                is TestState.Success -> test.message
                is TestState.Failure -> test.message
                else -> null
            },
            ok = when (test) {
                is TestState.Success -> true
                is TestState.Failure -> false
                else -> null
            },
            action = "Test",
            busy = test == TestState.Running,
        ) { vm.testConnection(form.current()) }
    }
    SettingsGroup("Sign in", footer = "Leave the username blank for guest access.", divided = false) {
        PillTextField(
            value = form.host,
            onValueChange = { form.host = it },
            label = stringResource(R.string.ui_server_address_b067928),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        PillTextField(form.share, { form.share = it }, stringResource(R.string.ui_share_name_b12a8c1), Modifier.fillMaxWidth())
        PillTextField(form.user, { form.user = it }, "Username", Modifier.fillMaxWidth())
        // Its own full-width row, so a long password shown with the eye button can be read whole.
        PasswordPillField(
            value = form.password,
            onValueChange = { form.password = it },
            label = stringResource(R.string.ui_password_8be3c94),
            modifier = Modifier.fillMaxWidth().bringIntoViewRequester(passwordBringIntoView).onFocusChanged { state ->
                if (state.isFocused) {
                    keyboardScope.launch {
                        kotlinx.coroutines.delay(250)
                        passwordBringIntoView.bringIntoView()
                    }
                }
            },
        )
        if (vm.savedPasswordUnreadable && form.password.isEmpty()) {
            Text(
                "The saved password can't be read on this phone any more. Type it again and save.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        SwitchRow(
            "Remember password",
            if (form.savePassword) "Encrypted on this phone" else stringResource(R.string.ui_without_a_saved_password_background_scans__92f74da),
            form.savePassword,
        ) { form.savePassword = it }
    }
    SettingsGroup(
        "More",
        footer = "Other addresses are tried when the main one doesn't answer, e.g. 192.168.71.249. Separate several with commas.",
        divided = false,
    ) {
        PillTextField(
            value = form.alternates,
            onValueChange = { form.alternates = it },
            label = "Other addresses (optional)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        PillTextField(form.root, { form.root = it }, stringResource(R.string.ui_starting_folder_optional_9d0e002), Modifier.fillMaxWidth())
        PillTextField(form.domain, { form.domain = it }, stringResource(R.string.ui_domain_optional_a897f4b), Modifier.fillMaxWidth())
    }
    SettingsGroup("Security", footer = stringResource(R.string.ui_required_security_must_be_supported_by_you_01f1aae)) {
        SwitchRow(stringResource(R.string.ui_require_smb_signing_5168a83), null, form.requireSigning) { form.requireSigning = it }
        SwitchRow(stringResource(R.string.ui_require_smb_encryption_02c67d4), null, form.requireEncryption) { form.requireEncryption = it }
    }
    Button(
        onClick = settingsClick { vm.saveSettings(form.current()) },
        shape = settingsActionShape(),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(48.dp),
    ) { Text(stringResource(R.string.ui_save_efc007a)) }
}

/**
 * The Videos banner (owner, 2026-12-15): an experiment with its own switch. The folders are ticked in the drive
 * browser the custom folders use, where a ticked folder stands for everything inside it.
 */
@Composable
private fun BannerPage(vm: LibraryViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember(context) { BannerPrefs(context) }
    val library by vm.namespace.collectAsStateWithLifecycle()
    val banner by rememberBannerSettings(library)
    var picking by remember { mutableStateOf(false) }
    SettingsGroup(footer = "An experiment. Videos looks as it does today while this is off.") {
        SwitchRow("Show banner", null, banner.on) { prefs.setOn(it) }
        SwitchRow("Title and details", null, banner.text, enabled = banner.on) { prefs.setText(it) }
        SwitchRow("Bigger banner", "About a fifth taller, except on a phone on its side", banner.large, enabled = banner.on) { prefs.setLarge(it) }
        SwitchRow("Smart framing", "Keeps faces in view. Worked out on this device; nothing is sent", banner.smartFraming, enabled = banner.on) { prefs.setSmartFraming(it) }
        SwitchRow("Turn by itself", "Moves on to the next video every few seconds", banner.turns, enabled = banner.on) { prefs.setTurns(it) }
        RowGo(
            "Folders", value = bannerSummary(banner.folders),
            note = "A ticked folder brings every video in it and in the folders beneath it", enabled = banner.on,
        ) { picking = true }
        RowPick("Order", BannerOrder.entries.map { it.label }, BannerOrder.entries.indexOf(banner.order), enabled = banner.on) { index ->
            prefs.setOrder(BannerOrder.entries[index])
        }
    }
    if (picking) {
        DrivePicker(
            vm,
            title = "Banner folders",
            explanation = "Tick the folders the banner shows videos from. A ticked folder includes everything inside it.",
            confirmLabel = "Done",
            withFiles = false,
            initialFolders = banner.folders,
            onDismiss = { picking = false },
            onConfirm = { folders, _ ->
                prefs.setFolders(library, folders)
                picking = false
            },
        )
    }
}

/** Which Folders tabs show, and list or columns for folders and for videos. */
@Composable
private fun LayoutPage(vm: LibraryViewModel) {
    SettingsGroup("Folder tabs", footer = "Untick a tab to hide it. At least one stays on. The arrows change the order.") {
        FolderTabsSetting(vm)
    }
    GridGroup(vm, folders = true)
    GridGroup(vm, folders = false)
}

/** List or grid, and how many columns, chosen separately for upright and sideways. */
@Composable
private fun GridGroup(vm: LibraryViewModel, folders: Boolean) {
    val list = if (folders) vm.folderListMode else vm.videoListMode
    SettingsGroup(
        if (folders) "Folders" else "Videos",
        footer = if (list) null else "A narrow screen may show fewer columns than chosen so cards stay readable.",
    ) {
        SwitchRow(if (folders) "Show folders as a list" else "Show videos as a list", null, list) { on ->
            if (folders) vm.chooseFolderListMode(on) else vm.chooseVideoListMode(on)
        }
        if (!list) {
            // Upright or sideways is how the device is held, not the shape of the cards (that's in each page's ⋮).
            val sidewaysNow = isLandscape()
            for (landscape in listOf(false, true)) {
                RowPick(
                    gridColumnsLabel(sideways = landscape, now = landscape == sidewaysNow),
                    LibraryLayout.presets,
                    LibraryLayout.presets.indexOf(vm.gridPreset(folders, landscape)),
                ) { index -> vm.updateGridPreset(folders, landscape, LibraryLayout.presets[index]) }
            }
        }
    }
}

/**
 * Resets of what you chose by hand: covers and portraits (artwork), and thumbnails you picked for videos. Each asks
 * first. Nothing on your drive changes.
 */
@Composable
private fun ResetChoicesGroup(vm: LibraryViewModel) {
    SettingsGroup(footer = "Covers, portraits and thumbnails you chose stay saved, even for items you hide or delete, until you reset them here.") {
        RowAsk(
            "Reset artwork",
            question = "Every cover, crop and portrait you chose or the app found is removed, including saved ones. Folders and videos go back to their automatic covers. Thumbnails you picked for videos are kept.",
            confirm = "Reset",
        ) { vm.resetAllArtwork() }
        RowAsk(
            "Reset thumbnails",
            question = "Every thumbnail you picked for a video is removed, and the automatic thumbnail shows again. Covers and portraits are kept.",
            confirm = "Reset",
        ) { vm.resetAllCustomThumbnails() }
    }
}

/** A small heading inside a section. */
@Composable
internal fun SettingsLabel(text: String) {
    Text(text.lowercase().replaceFirstChar { it.titlecase() },
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
}

/** A thin line between the parts of a section (instead of boxes inside boxes). */
@Composable
internal fun SettingsDivider() {
    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

/** One setting on one line: its name (and an optional short note) on the left, the switch on the right. */
@Composable
internal fun SwitchRow(title: String, note: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(enabled = enabled, role = Role.Switch) { haptics.toggle(!checked); onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SkySwitch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** The heading over one row of column choices: how the device is held, and "(now)" on the one in use. */
internal fun gridColumnsLabel(sideways: Boolean, now: Boolean): String =
    (if (sideways) "Columns when turned sideways" else "Columns when held upright") + if (now) " (now)" else ""
