package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkMode
import com.deepak.videolibrary.artwork.ArtworkSettings
import com.deepak.videolibrary.artwork.PortraitSelection
import com.deepak.videolibrary.artwork.ProviderIds
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.skywing.api.ArtworkSettings as SharedSettings

/**
 * The app's artwork and scene settings and the server's one shared row, field by field (D-107). The device-only fields
 * (`wifiOnly`, `allowMetered`, `autoFetchOnScan`, `portraitsOnVideos`, `providerOrder`) stay the device's.
 */
object ServerArtSettings {
    fun toServer(art: ArtworkSettings, scenes: SceneMetadataSettings): SharedSettings = SharedSettings(
        enabled = art.enabled,
        videoMode = modeWire(art.videoMode),
        smbFolderMode = modeWire(art.smbFolderMode),
        virtualFolderMode = modeWire(art.virtualFolderMode),
        adultConsent = art.adultConsent,
        portraitsOnFolders = art.portraitsOnFolders,
        collageTiles = art.collageTiles,
        disabledProviders = art.disabledProviders.map(::providerWire).sorted(),
        videoUseFirstName = art.videoUseFirstName,
        folderUseWholeName = art.folderUseWholeName,
        stashDbEndpoint = art.customEndpoints[ProviderIds.STASH_DB],
        smbFolderSelection = selectionWire(art.smbFolderSelection),
        virtualFolderSelection = selectionWire(art.virtualFolderSelection),
        matchOnline = scenes.enabled && scenes.allowedOnlineLookup,
        portraitsFirst = providerWire(scenes.primary),
        scenesFirst = scenes.scenesFirst?.let(::providerWire),
        phash = scenes.phash,
        nameOnly = scenes.nameOnly,
        videoPosters = scenes.videoPosters,
        movieSections = scenes.movieSections.sorted(),
        portraitSections = scenes.portraitSections.sorted(),
        virtualGeneratedVideoScenes = scenes.virtualGeneratedVideoScenes,
    )

    /**
     * The server's row as the app's two settings, over the [device]'s own: a server "match online" off never turns the
     * device's own scene switch off, only the online look-ups.
     */
    fun fromServer(server: SharedSettings, device: ArtworkSettings, scenes: SceneMetadataSettings): Pair<ArtworkSettings, SceneMetadataSettings> {
        val endpoints = device.customEndpoints - ProviderIds.STASH_DB +
            listOfNotNull(server.stashDbEndpoint?.let { ProviderIds.STASH_DB to it })
        val art = device.copy(
            enabled = server.enabled,
            videoMode = modeOf(server.videoMode),
            smbFolderMode = modeOf(server.smbFolderMode),
            virtualFolderMode = modeOf(server.virtualFolderMode),
            adultConsent = server.adultConsent,
            portraitsOnFolders = server.portraitsOnFolders,
            collageTiles = server.collageTiles,
            disabledProviders = server.disabledProviders.map(::providerOf).toSet(),
            videoUseFirstName = server.videoUseFirstName,
            folderUseWholeName = server.folderUseWholeName,
            customEndpoints = endpoints,
            smbFolderSelection = selectionOf(server.smbFolderSelection),
            virtualFolderSelection = selectionOf(server.virtualFolderSelection),
        )
        val scene = scenes.copy(
            enabled = scenes.enabled || server.matchOnline,
            allowedOnlineLookup = server.matchOnline,
            primary = providerOf(server.portraitsFirst),
            scenesFirst = server.scenesFirst?.let(::providerOf),
            phash = server.phash,
            nameOnly = server.nameOnly,
            videoPosters = server.videoPosters,
            movieSections = server.movieSections.toSet(),
            portraitSections = server.portraitSections.toSet(),
            virtualGeneratedVideoScenes = server.virtualGeneratedVideoScenes,
        )
        return art to scene
    }

    private val MODES = mapOf(
        ArtworkMode.EXISTING to "existing",
        ArtworkMode.FRAME to "autoFrame",
        ArtworkMode.FIRST_FRAME to "firstFrame",
        ArtworkMode.COLLAGE to "collage",
        ArtworkMode.PORTRAIT to "portrait",
        ArtworkMode.CUSTOM to "custom",
    )

    private val SELECTIONS = mapOf(
        PortraitSelection.AUTOMATIC to "automatic",
        PortraitSelection.MANUAL to "manual",
        PortraitSelection.CUSTOM to "custom",
    )

    private fun modeWire(mode: ArtworkMode): String = MODES[mode] ?: "existing"

    private fun modeOf(wire: String): ArtworkMode = MODES.entries.firstOrNull { it.value == wire }?.key ?: ArtworkMode.EXISTING

    private fun selectionWire(selection: PortraitSelection): String = SELECTIONS.getValue(selection)

    private fun selectionOf(wire: String): PortraitSelection =
        SELECTIONS.entries.firstOrNull { it.value == wire }?.key ?: PortraitSelection.AUTOMATIC

    /** The app's provider ids (`stashdb`, `stashbox_tpdb`) as the server names them (`stashdb`, `tpdb`). */
    fun providerWire(app: String): String = if (app == ProviderIds.TPDB) "tpdb" else app

    fun providerOf(wire: String): String = if (wire == "tpdb") ProviderIds.TPDB else wire
}
