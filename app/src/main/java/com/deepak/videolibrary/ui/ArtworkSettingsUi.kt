package com.deepak.videolibrary.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.artwork.ArtworkScope
import com.deepak.videolibrary.artwork.PortraitSelection
import com.deepak.videolibrary.artwork.ProviderIds
import com.deepak.videolibrary.artwork.online.EndpointPolicy

/** What the chosen way of picking portraits does, in one line under the choice. */
private fun selectionNote(selection: PortraitSelection): String = when (selection) {
    PortraitSelection.AUTOMATIC -> "Uses a picture when one match is clear. Unclear ones wait in Review matches."
    PortraitSelection.MANUAL -> "Finds suggestions, and uses none until you pick one in Review matches."
    PortraitSelection.CUSTOM -> "No search in the background. You pick a picture in Change cover."
}

/**
 * The artwork rows of two Settings pages ([part]): "artwork" (how portraits are chosen, shown once portraits are
 * allowed) and "review" (the folder portraits that wait for you). Everything is optional and off by default: nothing
 * here touches the internet until portraits are allowed on the Performer portraits page.
 */
@Composable
internal fun ArtworkSettingsSection(vm: LibraryViewModel, part: String = "artwork") {
    AttachedSettingsPrompts()
    val settings by vm.artworkSettings.collectAsStateWithLifecycle()
    val s = settings
    val portraitsOn = s.enabled && s.adultConsent

    // The old "Enable existing artwork overrides" switch is gone: cover rules are always on (the view model turns the
    // saved flag on), and anything that uses the internet still needs its own permission.
    // The Covers page is gone (4 Nov 2026): folders keep their saved default; a cover you pick still wins.
    // The names sent to the search are set in Settings > Auto grouping.

    if (part == "artwork" && portraitsOn) {
        val choices = PortraitSelection.entries
        SettingsGroup("How portraits are chosen") {
            // One rule for Virtual and Custom folders alike: every folder that is not an Original folder.
            RowPick(
                "Virtual and custom folders", choices.map { it.label }, choices.indexOf(s.virtualFolderSelection),
                note = selectionNote(s.virtualFolderSelection),
            ) { index ->
                val picked = choices[index]
                if (picked != s.virtualFolderSelection) vm.updateArtwork { it.withSelection(ArtworkScope.VIRTUAL_FOLDER, picked) }
            }
        }
    }

    if (part == "review") {
        val waiting = rememberReviewWaiting(vm).portraits
        // What the last background lookup did.
        val note = remember(settings) { vm.artworkBackgroundNote() }
        SettingsGroup(footer = note) {
            // The window itself is shown by MatchReviewPrompt, so it survives playing a video from it.
            RowGo(
                "Folder portraits", value = if (waiting > 0) "$waiting waiting" else "None", enabled = waiting > 0,
                leading = if (LocalLibraryTheme.current.studio != null) ({ ReviewMark(ReviewCategory.PORTRAIT) }) else null,
            ) { vm.ui.portraitReviewOpen = true }
        }
    }
}

/**
 * Which connections lookups may use. The two rules cover portrait lookups and the searches and downloads you start
 * yourself (NetworkPolicy); scene and poster matching in the background does not ask them.
 */
@Composable
internal fun ArtworkNetworkGroup(vm: LibraryViewModel) {
    val settings by vm.artworkSettings.collectAsStateWithLifecycle()
    SettingsGroup(
        "Network",
        footer = "For portrait lookups and searches you start yourself. Scene and poster matching in the background uses any connection.",
    ) {
        SwitchRow("Wi-Fi only", "No lookups over mobile data", settings.wifiOnly) { on -> vm.updateArtwork { it.copy(wifiOnly = on) } }
        SwitchRow("Allow metered connections", "Off blocks lookups on metered networks", settings.allowMetered) { on ->
            vm.updateArtwork { old -> old.copy(allowMetered = on) }
        }
    }
}

/** The optional own address for StashDB (a server of your own, or a mirror), used for performer portraits. HTTPS only. */
@Composable
internal fun StashDbAddressSheet(vm: LibraryViewModel, onDismiss: () -> Unit) {
    val settings by vm.artworkSettings.collectAsStateWithLifecycle()
    val id = ProviderIds.STASH_DB
    val saved = settings.customEndpoints[id].orEmpty()
    var endpoint by remember(saved) { mutableStateOf(saved) }
    val endpointOk = endpoint.isBlank() || EndpointPolicy.isAllowed(endpoint)
    SettingsSheet(
        "StashDB address", onDismiss,
        note = "For a StashDB server of your own, or a mirror. Leave it empty to use StashDB itself.",
    ) {
        PillTextField(value = endpoint, onValueChange = { endpoint = it }, label = "https:// address (optional)", modifier = Modifier.fillMaxWidth())
        if (!endpointOk) {
            Text(
                "The address must be a valid https:// address.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(
            onClick = settingsClick {
                vm.updateArtwork { current ->
                    current.copy(
                        customEndpoints =
                            if (endpoint.isBlank()) current.customEndpoints - id
                            else current.customEndpoints + (id to endpoint.trim().trimEnd('/')),
                    )
                }
                onDismiss()
            },
            enabled = endpointOk && endpoint.trim() != saved,
            shape = settingsActionShape(), modifier = Modifier.fillMaxWidth().height(48.dp),
        ) { Text(if (endpoint.isBlank()) "Use the default address" else "Save address") }
    }
}
