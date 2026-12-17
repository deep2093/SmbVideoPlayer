package com.deepak.videolibrary.server

import com.deepak.videolibrary.artwork.ArtworkSettings
import com.deepak.videolibrary.artwork.ProviderIds
import com.deepak.videolibrary.metadata.SceneMetadataSettings
import com.skywing.api.KeyTestResult
import com.skywing.client.connect.ApiResult
import com.skywing.api.ArtworkSettings as SharedRow

/*
 * The guided artwork setup without its screens (Build 2, design 5.3): the steps, what is chosen on them, and what the
 * choices make of the server's shared settings.
 */

enum class SetupStep { PERMISSION, KEYS, ORDER, PLACES, DONE }

fun SetupStep.next(): SetupStep = SetupStep.entries[minOf(ordinal + 1, SetupStep.DONE.ordinal)]

/** The step before; null where there is nothing to go back to: on the first step (leave), and once it is finished. */
fun SetupStep.back(): SetupStep? = if (this == SetupStep.PERMISSION || this == SetupStep.DONE) null else SetupStep.entries[ordinal - 1]

fun setupStepLine(step: SetupStep): String = when (step) {
    SetupStep.PERMISSION -> "Step 1 of 4 · Permission"
    SetupStep.KEYS -> "Step 2 of 4 · Keys"
    SetupStep.ORDER -> "Step 3 of 4 · Which service first"
    SetupStep.PLACES -> "Step 4 of 4 · Where pictures go"
    SetupStep.DONE -> ""
}

/** Steps 3 and 4: the service asked first for portraits (the app's id), and the kinds of folder with each picture. */
data class SetupChoices(
    val portraitsFirst: String,
    val videoPosters: Boolean,
    val movieSections: Set<String>,
    val portraitSections: Set<String>,
)

/** The ticks show what is set now: no portrait tick while portraits are off, as on the Performer portraits page. */
fun setupChoicesFrom(art: ArtworkSettings, scenes: SceneMetadataSettings) = SetupChoices(
    portraitsFirst = scenes.primary,
    videoPosters = scenes.videoPosters,
    movieSections = scenes.movieSections,
    portraitSections = if (art.enabled && art.adultConsent && art.portraitsOnFolders) scenes.portraitSections else emptySet(),
)

/** What the setup starts from: the settings it changes, and the choices they show. */
data class SetupStart(val art: ArtworkSettings, val scenes: SceneMetadataSettings, val choices: SetupChoices)

/**
 * The server's [row] over this device's own settings. A row that was never set holds the server's defaults, and the
 * server takes over the device's own at the first artwork sync (D-093): the setup then starts from those, with the
 * row's permissions and StashDB address, as the server does.
 */
fun setupStart(row: SharedRow, device: ArtworkSettings, scenes: SceneMetadataSettings): SetupStart {
    if (!row.neverSet) {
        val (art, shared) = ServerArtSettings.fromServer(row, device, scenes)
        return SetupStart(art, shared, setupChoicesFrom(art, shared))
    }
    val address = row.stashDbEndpoint
    return SetupStart(
        art = device.copy(
            adultConsent = row.adultConsent,
            customEndpoints = device.customEndpoints - ProviderIds.STASH_DB + listOfNotNull(address?.let { ProviderIds.STASH_DB to it }),
        ),
        scenes = scenes.copy(allowedOnlineLookup = row.matchOnline),
        choices = setupChoicesFrom(device, scenes),
    )
}

/** Step 1, "Allow and continue": the look-ups on, nothing else. The server tests a key only once they are allowed. */
fun allowLookUps(start: SetupStart): Pair<ArtworkSettings, SceneMetadataSettings> =
    start.art to start.scenes.copy(enabled = true, allowedOnlineLookup = true)

/** "Save and finish": [choices] in the settings; everything the steps did not show stays as it is. */
fun applySetupChoices(
    art: ArtworkSettings,
    scenes: SceneMetadataSettings,
    choices: SetupChoices,
): Pair<ArtworkSettings, SceneMetadataSettings> {
    val nextArt = if (choices.portraitSections.isEmpty()) {
        art.copy(portraitsOnFolders = false)
    } else {
        // Step 1's text names performer names, so it is the permission for portraits too.
        art.copy(enabled = true, adultConsent = true, portraitsOnFolders = true, portraitsOnVideos = false)
    }
    return nextArt to scenes.copy(
        enabled = true,
        allowedOnlineLookup = true,
        primary = choices.portraitsFirst,
        videoPosters = choices.videoPosters,
        movieSections = choices.movieSections,
        portraitSections = choices.portraitSections,
    )
}

/** Leaving would lose choices of steps 3 and 4 (the permission and the keys are saved as they are given). */
fun leaveNeedsConfirm(start: SetupChoices, now: SetupChoices, finished: Boolean): Boolean = !finished && start != now

/** The line beside a service's name on step 2. */
fun keyStatusText(saved: Boolean, test: ApiResult<KeyTestResult>?): String = when {
    !saved -> "No key yet"
    test == null -> "Key saved"
    test is ApiResult.Ok -> if (test.value.ok) "Key saved · Works ✓" else test.value.message
    test == ApiResult.Unreachable -> "The server didn't answer"
    else -> adminProblem(test) ?: "Key saved"
}
