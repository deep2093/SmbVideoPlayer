package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkMode
import com.skywing.api.ArtworkSettings

// How a choice made on this device is named on the server (Phase 3B, D-097).

/** The server's name for a cover mode; a provider picture is a portrait, any other picture is custom. */
fun wireMode(mode: ArtworkMode, fromProvider: Boolean): String = when (mode) {
    ArtworkMode.EXISTING -> "existing"
    ArtworkMode.FRAME -> "autoFrame"
    ArtworkMode.FIRST_FRAME -> "firstFrame"
    ArtworkMode.COLLAGE -> "collage"
    ArtworkMode.NONE -> "none"
    ArtworkMode.PORTRAIT -> if (fromProvider) "portrait" else "custom"
    ArtworkMode.CUSTOM -> "custom"
}

/** A film's cover is never a portrait on the server: a provider picture for a film goes as custom. */
fun coverModeFor(owner: ServerOwner, wire: String): String = if (owner.kind == "item" && wire == "portrait") "custom" else wire

/** The kind of server owner an app artwork key names (`item`, `folder`, `name`); null for one the server never holds. */
fun ownerKindOf(appKey: String): String? = when {
    appKey.startsWith("video:") -> "item"
    appKey.startsWith("original:") -> "folder"
    appKey.startsWith("vset:") -> if (appKey.removePrefix("vset:").contains(':')) "name" else null
    appKey.startsWith("virtual:") || appKey.startsWith("own:") || appKey.startsWith("match:") -> "name"
    else -> null
}

/**
 * The app's folder keys a server owner stands for, the other way round from [ownerKindOf]: a `folder` is the Original
 * folder at its path, a `name` is every folder that goes by that name. A film (`item`) is no folder: none.
 */
fun appKeysOf(owner: ServerOwner, folderOfPath: Map<String, String>, nameOfKey: Map<String, String>): List<String> = when (owner.kind) {
    "folder" -> folderOfPath.filterValues { it == owner.id }.keys.map { "original:$it" }
    "name" -> nameOfKey.filterValues { it == owner.id }.keys.toList()
    else -> emptyList()
}

/**
 * A server candidate goes by its id only while the server's consent for its kind is on ([portrait]: portraits, else
 * scenes and movie posters); after "Allow this one search", or before the server's settings were read, the device's
 * own crop goes as a picture.
 */
fun goesByCandidate(portrait: Boolean, server: ArtworkSettings?, allowedOnce: Boolean): Boolean {
    if (allowedOnce || server == null) return false
    return if (portrait) server.adultConsent else server.matchOnline
}

/** A moving strip goes to the server only with all 8 frames (D-108). */
fun stripSendable(frames: Int): Boolean = frames == STRIP_FRAMES

const val STRIP_FRAMES = 8
