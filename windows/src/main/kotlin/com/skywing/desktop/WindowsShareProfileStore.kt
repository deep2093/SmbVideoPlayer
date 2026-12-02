package com.skywing.desktop

import com.skywing.desktop.network.SavedDrives
import java.util.prefs.Preferences

/** How SkyWing signs in to a saved network drive. Drives saved before this existed use [WINDOWS]. */
internal enum class SignInKind { GUEST, PASSWORD, WINDOWS }

internal data class WindowsShareProfile(
    val name: String,
    val primaryAddress: String,
    val alternateAddress: String,
    val signIn: SignInKind = SignInKind.WINDOWS,
)

/** [node] is the preferences node of the saved drives; tests pass their own so they never touch the real ones. */
internal class WindowsShareProfileStore(node: String = "smb-share-profiles") {
    private val preferences = Preferences.userNodeForPackage(WindowsShareProfileStore::class.java).node(node)

    @Synchronized
    fun load(): List<WindowsShareProfile> {
        val count = preferences.getInt("count", 0).coerceIn(0, MAX_PROFILES)
        return (0 until count).mapNotNull { index ->
            val name = preferences.get("name." + index, null)
            val primary = preferences.get("primary." + index, null)
            val alternate = preferences.get("alternate." + index, "") ?: ""
            if (name.isNullOrBlank() || primary.isNullOrBlank()) null
            else WindowsShareProfile(name, primary, alternate, signInOf(index))
        }
    }

    @Synchronized
    fun save(profile: WindowsShareProfile): List<WindowsShareProfile> {
        require(profile.name.isNotBlank()) { "Enter a profile name" }
        require(profile.primaryAddress.isNotBlank()) { "Enter a network path" }
        val profiles = load().filterNot { it.name.equals(profile.name, ignoreCase = true) } + profile
        require(profiles.size <= MAX_PROFILES) { "You can save up to " + MAX_PROFILES + " share profiles" }
        write(profiles)
        return profiles
    }

    /**
     * Drives that are only in the library become saved drives (Windows sign-in): every network source whose share
     * isn't already a saved drive. A taken name gets " (2)", " (3)"..., and it stops at the drive limit.
     */
    @Synchronized
    fun adoptLibraryDrives(index: List<WindowsMediaEntry>): List<WindowsShareProfile> {
        val profiles = load().toMutableList()
        val before = profiles.size
        val sources = index.filter { it.sourceType == "SMB" }.groupBy { it.sourceId }.values
        for (entries in sources) {
            if (profiles.size >= MAX_PROFILES) break
            val root = shareRootOf(entries.first().path) ?: continue
            if (SavedDrives.alreadyADrive(root, profiles) { emptyList() } != null) continue
            val base = entries.first().sourceName.trim().ifEmpty { root }
            var name = base
            var number = 2
            while (SavedDrives.nameTaken(name, profiles)) name = base + " (" + number++ + ")"
            profiles += WindowsShareProfile(name, root, "")
        }
        if (profiles.size != before) write(profiles)
        return profiles
    }

    /** Writes what [edit] makes of the saved drives, in one write (Edit: a rename and a server's new sign-in kind). */
    @Synchronized
    fun change(edit: (List<WindowsShareProfile>) -> List<WindowsShareProfile>): List<WindowsShareProfile> {
        val profiles = edit(load())
        require(profiles.size <= MAX_PROFILES) { "You can save up to " + MAX_PROFILES + " share profiles" }
        write(profiles)
        return profiles
    }

    @Synchronized
    fun delete(name: String): List<WindowsShareProfile> {
        val profiles = load().filterNot { it.name == name }
        write(profiles)
        return profiles
    }

    private fun write(profiles: List<WindowsShareProfile>) {
        val oldCount = preferences.getInt("count", 0).coerceIn(0, MAX_PROFILES)
        repeat(maxOf(oldCount, profiles.size)) { index ->
            preferences.remove("name." + index)
            preferences.remove("primary." + index)
            preferences.remove("alternate." + index)
            preferences.remove("signin." + index)
        }
        profiles.forEachIndexed { index, profile ->
            preferences.put("name." + index, profile.name)
            preferences.put("primary." + index, profile.primaryAddress)
            preferences.put("alternate." + index, profile.alternateAddress)
            preferences.put("signin." + index, profile.signIn.name)
        }
        preferences.putInt("count", profiles.size)
        preferences.flush()
    }

    private fun signInOf(index: Int): SignInKind =
        SignInKind.entries.firstOrNull { it.name == preferences.get("signin." + index, null) } ?: SignInKind.WINDOWS

    companion object {
        private const val MAX_PROFILES = 20

        /** `\\host\share` of a network path, or null when it has no share. */
        private fun shareRootOf(path: String): String? {
            val parts = path.trim().removePrefix("\\\\").split('\\')
            if (!path.trim().startsWith("\\\\") || parts.size < 2 || parts[0].isEmpty() || parts[1].isEmpty()) return null
            return "\\\\" + parts[0] + "\\" + parts[1]
        }
    }
}
