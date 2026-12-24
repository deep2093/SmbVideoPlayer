package com.deepak.videolibrary.server

import com.deepak.videolibrary.data.VideoEntity
import com.deepak.videolibrary.metadata.PartOne
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.deepak.videolibrary.metadata.sectionOf
import java.security.MessageDigest

/** One of the app's Virtual or Custom folders as the screens show it: its artwork key, its label and its videos. */
data class AppNameFolder(val appKey: String, val label: String, val videos: List<VideoEntity>)

/** A folder reported to the server as a name (D-109): `virtual` or `custom`, with up to 200 of its films' item ids. */
data class NameTarget(val appKey: String, val label: String, val section: String, val itemIds: List<String>)

/** The most item ids a name carries (the API's limit). */
private const val MAX_ITEMS = 200

/**
 * The names this device reports (D-109): each folder whose key the app's own [sectionOf] puts in the Virtual or Custom
 * section (a Virtual folder you named yourself, `vset:<id>`, has none and stays on this device), with at least one film
 * the server has; its films' item ids, part-1 files first, at most 200.
 */
fun nameTargets(folders: List<AppNameFolder>): List<NameTarget> = folders.mapNotNull { folder ->
    val section = sectionOf(folder.appKey)
        ?.takeIf { it == SceneMetadataSettings.SECTION_VIRTUAL || it == SceneMetadataSettings.SECTION_CUSTOM }
        ?: return@mapNotNull null
    val ids = PartOne.firstPartsFirst(folder.videos.filter { it.serverId != null }) { it.name }
        .mapNotNull { it.serverId }
        .distinct()
        .take(MAX_ITEMS)
    if (ids.isEmpty()) null else NameTarget(folder.appKey, folder.label, section, ids)
}

/**
 * A hash of what the server is sent (labels, sections and ids, in order) and of the folders' keys, by which its answer is
 * kept: an unchanged list is not sent again.
 */
fun namesHash(targets: List<NameTarget>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (target in targets) {
        digest.update(target.appKey.toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(target.label.toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(target.section.toByteArray(Charsets.UTF_8))
        digest.update(0)
        target.itemIds.forEach { digest.update(it.toByteArray(Charsets.UTF_8)); digest.update(1) }
        digest.update(2)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
