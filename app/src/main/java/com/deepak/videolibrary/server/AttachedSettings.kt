package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkPreferences
import com.deepak.videolibrary.artwork.ArtworkSettings
import com.deepak.videolibrary.metadata.SceneMetadataPreferences
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The artwork settings while attached (Phase 3B, D-107): once the server's row is known, both settings stores show it
 * over the device's own, and a change goes to the server ([SharedSettings]); the device-only fields stay the device's.
 * A consent or StashDB address change waits for the admin password ([passwordNeeded]); a write without an answer keeps
 * nothing and says so ([notice]).
 */
class AttachedSettings(
    private val art: ArtworkPreferences,
    private val scenes: SceneMetadataPreferences,
    val shared: SharedSettings,
    private val unlock: suspend (CharArray) -> ApiResult<*>,
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit,
) {
    private val _passwordNeeded = MutableStateFlow(false)
    val passwordNeeded: StateFlow<Boolean> = _passwordNeeded.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    @Volatile private var waiting: Pair<ArtworkSettings, SceneMetadataSettings>? = null

    /** Shows the server's row (when known) and sends changes there; else the device's own, as before. */
    fun refresh() {
        val effective = shared.effective(art.deviceSettings.value, scenes.deviceSettings.value)
        art.attachedUpdate = if (effective != null) ::requestArt else null
        scenes.attachedUpdate = if (effective != null) ::requestScenes else null
        art.showServer(effective?.first)
        scenes.showServer(effective?.second)
        onChanged()
    }

    /** After detaching: the device's own settings again. */
    fun stop() {
        art.attachedUpdate = null
        scenes.attachedUpdate = null
        art.showServer(null)
        scenes.showServer(null)
        onChanged()
    }

    fun closeNotice() {
        _notice.value = null
    }

    /** The admin password for the waiting change; null when it was sent, else the text to show. */
    suspend fun unlockAndSend(password: CharArray): String? {
        val result = try {
            unlock(password)
        } finally {
            password.fill('\u0000')
        }
        if (result !is ApiResult.Ok) return adminProblem(result) ?: NEEDS_SERVER
        shared.unlocked()
        _passwordNeeded.value = false
        val (a, s) = waiting ?: return null
        waiting = null
        send(a, s)
        return null
    }

    /** The password was not given: the change is dropped and the server's row shows again. */
    fun cancelPassword() {
        waiting = null
        _passwordNeeded.value = false
        refresh()
    }

    /** "Use this device's artwork settings" (the admin page). */
    suspend fun copyDevice(): SettingsWrite =
        shared.copyDevice(art.deviceSettings.value, scenes.deviceSettings.value).also { if (it == SettingsWrite.Saved) refresh() }

    private fun requestArt(next: ArtworkSettings) {
        art.updateDevice { own -> deviceOnly(own, next) }
        send(next, scenes.settings.value)
    }

    private fun requestScenes(next: SceneMetadataSettings) {
        scenes.updateDevice { own -> deviceOnly(own, next) }
        send(art.settings.value, next)
    }

    private fun send(a: ArtworkSettings, s: SceneMetadataSettings) {
        scope.launch {
            when (val result = shared.write(a, s)) {
                SettingsWrite.Saved -> refresh()
                SettingsWrite.NeedsPassword -> {
                    waiting = a to s
                    _passwordNeeded.value = true
                }
                is SettingsWrite.Failed -> {
                    _notice.value = result.text
                    refresh()
                }
            }
        }
    }

    private companion object {
        /** The device-only artwork fields of [next] over [own]; the shared ones stay the device's own. */
        fun deviceOnly(own: ArtworkSettings, next: ArtworkSettings) = own.copy(
            wifiOnly = next.wifiOnly,
            allowMetered = next.allowMetered,
            autoFetchOnScan = next.autoFetchOnScan,
            portraitsOnVideos = next.portraitsOnVideos,
            providerOrder = next.providerOrder,
        )

        /** The device-only scene fields of [next] over [own]. */
        fun deviceOnly(own: SceneMetadataSettings, next: SceneMetadataSettings) = own.copy(
            automatic = next.automatic,
            reviewUncertain = next.reviewUncertain,
            posterMode = next.posterMode,
            folderPosters = next.folderPosters,
            originalFolderCover = next.originalFolderCover,
            customFolderCover = next.customFolderCover,
            virtualFolderCover = next.virtualFolderCover,
            generatedFolderCover = next.generatedFolderCover,
            virtualGeneratedFolderCover = next.virtualGeneratedFolderCover,
        )
    }
}
