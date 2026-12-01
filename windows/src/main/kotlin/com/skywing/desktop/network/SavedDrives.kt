package com.skywing.desktop.network

import com.skywing.desktop.ShareHosts
import com.skywing.desktop.WindowsMediaEntry
import com.skywing.desktop.WindowsShareProfile
import java.util.Locale

/** One saved drive Replace could remove, with how many library videos it has. */
internal data class ReplaceChoice(val name: String, val address: String, val videos: Int)

/** The rules about saved network drives that the Add drive dialog and the drives page share (design 5.2, 5.3, 5.7). */
internal object SavedDrives {
    /**
     * The name of the saved drive [root] (`\\host\share`) already is: the same share, or the same share name on one
     * of that drive's other addresses (its saved ones, or [othersOf] its host). Null when it is a new drive.
     */
    fun alreadyADrive(root: String, profiles: List<WindowsShareProfile>, othersOf: (String) -> List<String>): String? {
        val host = ShareHosts.hostOf(root) ?: return null
        val share = shareOf(root)
        return profiles.firstOrNull { profile ->
            if (DrivePaths.isUnder(root, profile.primaryAddress) && shareOf(profile.primaryAddress) != null) return@firstOrNull true
            val driveShare = shareOf(profile.primaryAddress) ?: return@firstOrNull false
            if (share == null || !share.equals(driveShare, ignoreCase = true)) return@firstOrNull false
            val driveHost = hostOf(profile) ?: return@firstOrNull false
            (ShareHosts.parse(profile.alternateAddress) + othersOf(driveHost)).any { it.equals(host, ignoreCase = true) }
        }?.name
    }

    /** True when a saved drive already has [name] (case and surrounding spaces don't matter). */
    fun nameTaken(name: String, profiles: List<WindowsShareProfile>): Boolean =
        profiles.any { it.name.trim().equals(name.trim(), ignoreCase = true) }

    /** The saved drive on the server [host] (its main host or one of its other addresses), or null. */
    fun sameServer(host: String, profiles: List<WindowsShareProfile>): WindowsShareProfile? =
        profiles.firstOrNull { profile ->
            (listOfNotNull(hostOf(profile)) + ShareHosts.parse(profile.alternateAddress)).any { it.equals(host.trim(), ignoreCase = true) }
        }

    /** One choice per saved drive, with the videos it has in the library (0 when it isn't in the library). */
    fun replaceChoices(profiles: List<WindowsShareProfile>, index: List<WindowsMediaEntry>): List<ReplaceChoice> {
        val network = index.filter { it.sourceType == "SMB" }
        return profiles.map { profile ->
            ReplaceChoice(profile.name, profile.primaryAddress, network.count { DrivePaths.isUnder(it.path, profile.primaryAddress) })
        }
    }

    private fun hostOf(profile: WindowsShareProfile): String? =
        ShareHosts.hostOf(profile.primaryAddress) ?: profile.primaryAddress.trim().takeIf { it.isNotEmpty() }

    /** The share name of `\\host\share[\...]`, or null when there is none. */
    private fun shareOf(path: String): String? =
        path.trim().takeIf { it.startsWith("\\\\") }?.removePrefix("\\\\")?.split('\\')?.getOrNull(1)?.ifEmpty { null }
}
