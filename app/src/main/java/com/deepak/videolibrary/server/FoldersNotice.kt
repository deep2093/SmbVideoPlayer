package com.deepak.videolibrary.server

import com.skywing.api.LeftOut

/** This device's folders went to the server for the first time: [together] of them are another device's from now on, of the same name. */
data class FirstShare(val together: Int)

/**
 * The note about the shared folders (Phase 6C, D-200, D-206): that they came together, and what the server did not take,
 * by the names the person knows. Null: nothing to say.
 */
fun foldersNotice(first: FirstShare?, left: List<LeftOut>): String? {
    val (deleted, others) = left.partition { it.why == DELETED }
    val (otherName, stayed) = others.partition { it.why == "other_name" }
    val (outOfFolder, onlyHere) = stayed.partition { it.what in IN_A_FOLDER && it.why != "no_path" }
    return buildList {
        if (first != null) {
            add(
                if (first.together == 0) {
                    "Your folders are on SkyWing Server now. Your other devices show the same ones."
                } else {
                    "The folders of your devices are together now. Folders with the same name became one (${first.together}). What was hidden on one device is hidden on all."
                },
            )
            add("Settings > Backup can put this device's folders back as they were.")
        }
        namesOf(deleted)?.let { add("Deleted on your other device, and here now, too: $it.") }
        namesOf(onlyHere)?.let { add("Only on this device: $it.") }
        namesOf(outOfFolder)?.let { add("Left out of their folder: $it.") }
        when (otherName.size) {
            0 -> Unit
            1 -> add("1 name is the one from your other device.")
            else -> add("${otherName.size} names are the ones from your other device.")
        }
    }.joinToString("\n").ifEmpty { null }
}

/** Of a folder that is not on this device any more, as another one had deleted it; the app's own word beside the server's. */
internal const val DELETED = "deleted"

/** A drive folder or film in a folder, and a subfolder's made name. */
private val IN_A_FOLDER = setOf("member", "title")
private const val NAMES = 5

private fun namesOf(left: List<LeftOut>): String? {
    val names = left.mapNotNull(::nameOf).distinct()
    val shown = names.take(NAMES)
    val more = names.size - shown.size
    return when {
        names.isEmpty() -> null
        more > 0 -> shown.joinToString(", ") + " and $more more"
        shown.size == 1 -> shown.single()
        else -> shown.dropLast(1).joinToString(", ") + " and " + shown.last()
    }
}

/** A film or drive folder has the last part of its path; the name of a filed film is its folder's, not its own. */
private fun nameOf(left: LeftOut): String? = when (left.what) {
    "film", "member" -> left.path?.trimEnd('/')?.substringAfterLast('/')
    else -> left.name
}?.ifBlank { null }
