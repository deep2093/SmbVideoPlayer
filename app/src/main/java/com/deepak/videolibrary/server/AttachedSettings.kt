package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkPreferences
import com.deepak.videolibrary.artwork.ArtworkSettings
import com.deepak.videolibrary.metadata.SceneMetadataPreferences
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.skywing.api.ArtworkSettingsReply
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicReference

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
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit,
) {
    private val _passwordNeeded = MutableStateFlow(false)
    val passwordNeeded: StateFlow<Boolean> = _passwordNeeded.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    @Volatile private var waiting: Pair<ArtworkSettings, SceneMetadataSettings>? = null

    /**
     * The newest values asked for in both stores, until the server has them: one tap can change both stores, and each
     * send carries both halves (final review I5). Sends go one at a time.
     */
    private val wanted = AtomicReference<Pair<ArtworkSettings, SceneMetadataSettings>?>(null)
    private val sending = Mutex()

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

    /** Shows [text] as a notice: what came of asking for the unlock. */
    fun say(text: String) {
        _notice.value = text
    }

    /** One screen at a time asks for the unlock a change waits for: the Artwork page holds the prompts twice. */
    val asking = Mutex()

    /** The admin unlock is open, however it was opened: the change that waited for it goes now. */
    fun sendWaiting() {
        _passwordNeeded.value = false
        val change = waiting ?: return
        waiting = null
        wanted.set(change)
        send()
    }

    /** The unlock was not given: the change is dropped and the server's row shows again. */
    fun cancelPassword() {
        waiting = null
        _passwordNeeded.value = false
        refresh()
    }

    /** "Use this device's artwork settings" (the admin page). */
    suspend fun copyDevice(): SettingsWrite =
        shared.copyDevice(art.deviceSettings.value, scenes.deviceSettings.value).also { if (it == SettingsWrite.Saved) refresh() }

    /** What the guided artwork setup starts from (Build 2); null while the server's row is not known. */
    fun setupStart(): SetupStart? = shared.setupStart(art.deviceSettings.value, scenes.deviceSettings.value)

    /**
     * The guided setup's [change], both halves in one send. The server's row is read again first ([reread]), and the
     * change is made to that: another device may have changed what the steps do not show (final review 2). Nothing goes
     * when the server has it already; what is this device's own stays here, once it is saved. The setup asks for the
     * unlock itself on [SettingsWrite.NeedsPassword].
     */
    suspend fun applySetup(
        reread: suspend () -> ApiResult<ArtworkSettingsReply>,
        change: (SetupStart) -> Pair<ArtworkSettings, SceneMetadataSettings>,
    ): SettingsWrite = sending.withLock {
        val row = reread()
        if (row !is ApiResult.Ok) {
            return@withLock SettingsWrite.Failed(if (row == ApiResult.Unreachable) NEEDS_SERVER else adminProblem(row) ?: NEEDS_SERVER)
        }
        val start = setupStart() ?: return@withLock SettingsWrite.Failed(NEEDS_SERVER)
        val (nextArt, nextScenes) = change(start)
        val result = if (shared.alreadyHas(nextArt, nextScenes)) SettingsWrite.Saved else shared.write(nextArt, nextScenes)
        if (result == SettingsWrite.Saved) {
            art.updateDevice { own -> deviceOnly(own, nextArt) }
            scenes.updateDevice { own -> deviceOnly(own, nextScenes) }
            refresh()
        }
        result
    }

    private fun requestArt(next: ArtworkSettings) {
        art.updateDevice { own -> deviceOnly(own, next) }
        wanted.updateAndGet { now -> next to (now?.second ?: scenes.settings.value) }
        send()
    }

    private fun requestScenes(next: SceneMetadataSettings) {
        scenes.updateDevice { own -> deviceOnly(own, next) }
        wanted.updateAndGet { now -> (now?.first ?: art.settings.value) to next }
        send()
    }

    /** Sends the newest wanted values, after any send still on its way; nothing when another send already took them. */
    private fun send() {
        scope.launch {
            sending.withLock {
                val change = wanted.get() ?: return@withLock
                // A device-only change (Wi-Fi only, provider order, ...) leaves the shared row as it is: nothing to send,
                // so a device that is not the admin shows no error for it (final review M6).
                if (ServerArtSettings.toServer(change.first, change.second) == ServerArtSettings.toServer(art.settings.value, scenes.settings.value)) {
                    wanted.compareAndSet(change, null)
                    refresh()
                    return@withLock
                }
                val result = shared.write(change.first, change.second)
                // A change asked for while this one was on its way stays wanted, for the send that follows it.
                wanted.compareAndSet(change, null)
                when (result) {
                    SettingsWrite.Saved -> refresh()
                    SettingsWrite.NeedsPassword -> {
                        waiting = change
                        _passwordNeeded.value = true
                    }
                    is SettingsWrite.Failed -> {
                        _notice.value = result.text
                        refresh()
                    }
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
