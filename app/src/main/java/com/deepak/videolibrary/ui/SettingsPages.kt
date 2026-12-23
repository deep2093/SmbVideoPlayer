package com.deepak.videolibrary.ui

/*
 * Settings as one flat list (owner, 2026-12-15: "make setting easy ... sorting, rephrasing ... need a linear design").
 * Four groups, most used first. Every page is one tap from the list; a few open from a row on their page ("Artwork/Movies").
 */

/** One Settings page. Pages on the first list have a [group]; the others open from the page before the last "/". */
internal data class SettingsPage(val id: String, val title: String, val group: String? = null)

internal val SETTINGS_GROUPS = listOf("Connection", "Library", "Appearance", "Support")

internal val SETTINGS_PAGES = listOf(
    SettingsPage("Drive", "Network drive", "Connection"),
    SettingsPage("Server", "SkyWing Server", "Connection"),
    SettingsPage("Vpn", "Remote access", "Connection"),
    SettingsPage("Scan", "Scan", "Library"),
    SettingsPage("Hidden", "Hidden items", "Library"),
    SettingsPage("Artwork", "Artwork", "Library"),
    SettingsPage("Matching", "Online matching", "Library"),
    SettingsPage("Player", "Player", "Library"),
    SettingsPage("Theme", "Theme", "Appearance"),
    SettingsPage("Banner", "Videos banner", "Appearance"),
    SettingsPage("Layout", "Layout", "Appearance"),
    SettingsPage("Backup", "Backup", "Support"),
    SettingsPage("Diagnostics", "Diagnostics", "Support"),
    SettingsPage("WhatsNew", "What's new", "Support"),
    SettingsPage("Artwork/Review", "Review matches"),
    SettingsPage("Artwork/Movies", "Movie posters"),
    SettingsPage("Artwork/Portraits", "Performer portraits"),
    SettingsPage("Server/Setup", "Set up artwork"),
)

internal fun settingsTitle(id: String): String = SETTINGS_PAGES.firstOrNull { it.id == id }?.title ?: "Settings"

/** Pages a server-only device does not offer: it has no drive, so no Network drive page (Phase 4C, D-132). */
private fun pagesLeftOut(serverOnly: Boolean): Set<String> = if (serverOnly) setOf("Drive") else emptySet()

/** The pages the list offers. */
internal fun settingsListPages(serverOnly: Boolean): List<SettingsPage> = SETTINGS_PAGES.filter { it.id !in pagesLeftOut(serverOnly) }

/** The page Back goes to: "Artwork/Movies" -> "Artwork"; a page on the list -> the list (null). */
internal fun settingsParent(id: String): String? = id.substringBeforeLast('/', "").ifEmpty { null }

/** A row that search can find, and the page it is on. */
internal data class SettingsSearchEntry(val label: String, val page: String)

private fun rows(page: String, vararg labels: String) = labels.map { SettingsSearchEntry(it, page) }

/** The rows on each page, by the words they show. Keep in step with the pages. */
internal val SETTINGS_SEARCH: List<SettingsSearchEntry> =
    rows("Drive", "Server address", "Share name", "Username", "Password", "Remember password", "Other addresses", "Starting folder", "Domain",
        "Require SMB signing", "Require SMB encryption", "Test the connection") +
    rows("Server", "Pair with a server", "Scan now", "Server details", "StashDB key", "ThePornDB key", "Seek previews for videos",
        "Use this device's artwork settings", "Maintenance", "Devices", "Admin password", "Fingerprint or PIN unlock", "New pairing code", "Stop using SkyWing Server") +
    rows("Vpn", "WireGuard", "Configuration", "Connect automatically", "Disconnect on exit", "This app only") +
    rows("Scan", "Scan now", "Resume interrupted scan", "Retry scan errors", "Scan errors", "Scan details", "Automatic refresh") +
    rows("Hidden", "Hidden files and folders") +
    rows("Artwork", "Scene posters on videos", "How portraits are chosen", "Make missing thumbnails", "Failed thumbnails",
        "Thumbnail maintenance", "Reset artwork", "Reset thumbnails") +
    rows("Artwork/Review", "Scene and poster matches", "Folder portraits") +
    rows("Artwork/Movies", "Movie posters on folders") +
    rows("Artwork/Portraits", "Performer portraits on folders") +
    rows("Matching", "Match online", "Try first", "Scenes: try first", "StashDB key", "ThePornDB key", "StashDB address", "Wi-Fi only", "Allow metered connections",
        "File name only", "Video fingerprint", "Recheck unmatched videos", "Clear scene matches", "Clear downloaded posters", "Clear portraits") +
    rows("Player", "Hold to speed up", "Picture in picture when you leave", "Show frame rate", "Smoothing quality", "Smoothing power", "Smooth HDR (test)") +
    rows("Theme", "Appearance", "Haptic feedback", "Glass effect", "Glass style", "Tint", "Clear", "Blur", "Bar position", "Shrink bar while scrolling") +
    rows("Banner", "Show banner", "Title and details", "Bigger banner", "Smart framing", "Turn by itself", "Folders", "Order") +
    rows("Layout", "Folder tabs", "Show folders as a list", "Show videos as a list", "Columns when held upright", "Columns when turned sideways") +
    rows("Backup", "Export library", "Restore from a backup", "Put back the folders from before sharing") +
    rows("Diagnostics", "Record diagnostics", "Export report", "Clear recorded data", "Re-run GPU quality check", "GPU lab", "Share GPU playback report") +
    rows("WhatsNew", "Changes in this version")

private val studioSettingsSearch = SETTINGS_SEARCH + rows("Theme", "Theme animations")

/** Pages whose name has [query] in it, then rows that do. Nothing typed, nothing shown. */
internal fun searchSettings(query: String, studio: Boolean = false, serverOnly: Boolean = false): List<SettingsSearchEntry> {
    val words = query.trim()
    if (words.isEmpty()) return emptyList()
    val leftOut = pagesLeftOut(serverOnly)
    val pages = SETTINGS_PAGES.filter { it.id !in leftOut && it.title.contains(words, ignoreCase = true) }.map { SettingsSearchEntry(it.title, it.id) }
    val rows = (if (studio) studioSettingsSearch else SETTINGS_SEARCH).filter { it.page !in leftOut && it.label.contains(words, ignoreCase = true) }
    return (pages + rows).distinct().take(12)
}
