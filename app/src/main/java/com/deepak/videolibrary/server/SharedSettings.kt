package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkSettings
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.skywing.api.ArtworkSettingsReply
import com.skywing.client.connect.ApiResult
import com.skywing.api.ArtworkSettings as SharedRow

/** What a settings change while attached came to (Phase 3B, D-107). */
sealed interface SettingsWrite {
    data object Saved : SettingsWrite

    /** A consent or the StashDB address changes: the admin password first. Nothing was sent. */
    data object NeedsPassword : SettingsWrite

    data class Failed(val text: String) : SettingsWrite
}

/** Writes go to the server's shared row only while attached and a copy of it is kept (read at least once). */
fun writesGoToServer(attached: Boolean, kept: ArtworkSettingsReply?): Boolean = attached && kept != null

/** The start-up switch-on of the artwork overrides runs only when not attached: it never writes the shared row. */
fun startUpSwitchesArtworkOn(attached: Boolean, enabled: Boolean): Boolean = !attached && !enabled

/**
 * The server's one shared artwork settings row while attached (D-107): [kept] is the copy read last, [save] the admin
 * call, [keep] stores its answer. A change of a consent or of the StashDB address needs a fresh unlock (the server
 * checks it too): [gate] says whether there is one.
 */
class SharedSettings(
    private val kept: () -> ArtworkSettingsReply?,
    private val save: suspend (SharedRow) -> ApiResult<ArtworkSettingsReply>,
    private val keep: (ArtworkSettingsReply) -> Unit,
    private val gate: AdminGate,
) {
    /** The app's two settings as the server's row over the device's own; null when no copy is kept. */
    fun effective(device: ArtworkSettings, scenes: SceneMetadataSettings): Pair<ArtworkSettings, SceneMetadataSettings>? =
        kept()?.let { ServerArtSettings.fromServer(it.settings, device, scenes) }

    /** What the guided artwork setup starts from (Build 2); null when no copy is kept. */
    fun setupStart(device: ArtworkSettings, scenes: SceneMetadataSettings): SetupStart? =
        kept()?.let { setupStart(it.settings, device, scenes) }

    /** The server's row says [art] and [scenes] already, and somebody set it. */
    fun alreadyHas(art: ArtworkSettings, scenes: SceneMetadataSettings): Boolean =
        kept()?.settings == ServerArtSettings.toServer(art, scenes).copy(neverSet = false)

    /** Sends [art] and [scenes] as the shared row. */
    suspend fun write(art: ArtworkSettings, scenes: SceneMetadataSettings): SettingsWrite {
        val current = kept()?.settings ?: return SettingsWrite.Failed(NEEDS_SERVER)
        val row = ServerArtSettings.toServer(art, scenes)
        if (asksPassword(current, row) && !gate.isOpen()) return SettingsWrite.NeedsPassword
        return send(row)
    }

    /** "Use this device's artwork settings": the device's own, with the server's consent and StashDB address kept. */
    suspend fun copyDevice(ownArt: ArtworkSettings, ownScenes: SceneMetadataSettings): SettingsWrite {
        val current = kept()?.settings ?: return SettingsWrite.Failed(NEEDS_SERVER)
        val row = ServerArtSettings.toServer(ownArt, ownScenes).copy(
            adultConsent = current.adultConsent,
            matchOnline = current.matchOnline,
            stashDbEndpoint = current.stashDbEndpoint,
        )
        return send(row)
    }

    private suspend fun send(row: SharedRow): SettingsWrite = when (val reply = save(row)) {
        is ApiResult.Ok -> {
            keep(reply.value)
            SettingsWrite.Saved
        }
        ApiResult.UnlockRequired -> needsPassword()
        is ApiResult.Refused -> if (reply.code == "unlock_required") needsPassword() else SettingsWrite.Failed(adminProblem(reply) ?: NEEDS_SERVER)
        ApiResult.Unreachable -> SettingsWrite.Failed(NEEDS_SERVER)
        else -> SettingsWrite.Failed(adminProblem(reply) ?: NEEDS_SERVER)
    }

    private fun needsPassword(): SettingsWrite {
        gate.close()
        return SettingsWrite.NeedsPassword
    }

    private fun asksPassword(old: SharedRow, new: SharedRow): Boolean =
        old.adultConsent != new.adultConsent || old.matchOnline != new.matchOnline || old.stashDbEndpoint != new.stashDbEndpoint
}
