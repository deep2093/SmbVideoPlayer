package com.deepak.videolibrary.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deepak.videolibrary.data.VideoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Asks you to decide the scene matches, performer portraits and movie posters that were not clear enough to apply by themselves, in one
 * pop-up: when the app opens, and again whenever new ones turn up while you are using it (after the lookup has gone
 * quiet, never while a video is playing). Each button opens the same review as in Settings. "Later" keeps it away for
 * [REVIEW_LATER_MS], even across restarts (owner, 2026-12-14); after that it asks again when more are waiting than the
 * last time you were asked. Settings > Review all opens it at once.
 */
@Composable
internal fun MatchReviewPrompt(vm: LibraryViewModel, canShow: Boolean, onPreviewVideo: (VideoEntity) -> Unit) {
    val context = LocalContext.current
    val service = vm.serviceLocator
    val changes by service.sceneMetadataStore.revision.collectAsStateWithLifecycle()
    val portraits by vm.portraitReview.collectAsStateWithLifecycle()
    val movies by vm.movieReview.collectAsStateWithLifecycle()
    var forced by remember { mutableStateOf(false) }
    var scenesWaiting by remember { mutableIntStateOf(0) }
    var askedAt by rememberSaveable { mutableIntStateOf(0) }
    val prefs = remember(context) { context.getSharedPreferences("match_review", android.content.Context.MODE_PRIVATE) }
    var quietUntil by remember { mutableStateOf(prefs.getLong("later_until", 0L)) }
    // While attached, the counts are the server's, as the artwork feed last sent them (Phase 3B, D-110).
    var serverCounts by remember { mutableStateOf(vm.serverReviewCounts()) }
    val portraitsWaiting = serverCounts?.portraits ?: portraits.size
    val moviesWaiting = serverCounts?.movies ?: movies.size
    val waiting = scenesWaiting + portraitsWaiting + moviesWaiting
    // "Later": away for four hours, remembered across restarts.
    fun later() {
        askedAt = waiting
        forced = false
        quietUntil = System.currentTimeMillis() + REVIEW_LATER_MS
        prefs.edit().putLong("later_until", quietUntil).apply()
    }
    // With nothing waiting it only closes: no quiet time, so new matches still ask (review I1).
    fun closeOrLater() = if (waiting == 0) { askedAt = waiting; forced = false } else later()
    // Settings > Review all asks for this window even after Later.
    var seenRequest by remember { mutableIntStateOf(vm.ui.reviewRequest) }
    LaunchedEffect(vm.ui.reviewRequest) {
        if (vm.ui.reviewRequest != seenRequest) {
            seenRequest = vm.ui.reviewRequest
            forced = true
        }
    }

    // The pop-up comes once the lookups have finished, not while they are still running: wait until none of them has
    // been running for a few seconds.
    val manager = remember(context) { androidx.work.WorkManager.getInstance(context) }
    val busy by remember(manager, service.libraryId) {
        val id = service.libraryId
        kotlinx.coroutines.flow.combine(
            listOf(
                manager.getWorkInfosForUniqueWorkFlow(com.deepak.videolibrary.scan.ScanWorker.name(id)),
                manager.getWorkInfosForUniqueWorkFlow(com.deepak.videolibrary.metadata.SceneMetadataWorker.workName(id)),
                manager.getWorkInfosForUniqueWorkFlow(com.deepak.videolibrary.metadata.ScenePosterWorker.workName(id)),
                manager.getWorkInfosForUniqueWorkFlow(com.deepak.videolibrary.artwork.PortraitFetchWorker.workName(id)),
                manager.getWorkInfosForUniqueWorkFlow(com.deepak.videolibrary.artwork.MoviePosterWorker.workName(id)),
            ),
        ) { lists -> lists.any { infos -> infos.any { it.state == androidx.work.WorkInfo.State.RUNNING } } }
    }.collectAsStateWithLifecycle(initialValue = false)
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        settled = false
        if (!busy) {
            delay(5_000)
            settled = true
        }
    }

    // While attached, new counts from each sync show at once, without restarting the app (device check, 2026-12-14).
    val countsFlow = remember(vm) { vm.serverReviewCountsFlow() }
    val fedCounts = countsFlow?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(changes, settled, fedCounts) {
        serverCounts = vm.serverReviewCounts()
        serverCounts?.let { counts ->
            scenesWaiting = counts.scenes
            return@LaunchedEffect
        }
        scenesWaiting = withContext(Dispatchers.IO) {
            // Scenes left waiting by an older build are checked again with today's rules; only unclear ones stay.
            service.sceneMetadataStore.autoApplyPending(service.sceneMetadataPreferences.settings.value.sceneProviders())
            service.sceneMetadataStore.reviewCount()
        }
    }
    LaunchedEffect(waiting) { askedAt = minOf(askedAt, waiting) }

    if (canShow && !vm.ui.metadataReviewOpen && !vm.ui.portraitReviewOpen && !vm.ui.movieReviewOpen &&
        reviewPromptDue(forced, settled, waiting, askedAt, System.currentTimeMillis(), quietUntil)
    ) {
        ReviewWindow(
            "Matches need your review",
            if (waiting == 0) "Nothing is waiting. Matches that are clear are applied automatically."
            else "These were not clear enough to apply automatically. Everything else was applied already.",
            ::closeOrLater,
            maxWidth = 480.dp,
        ) {
            // One line for each kind that is waiting, with how many, as a list in Settings has them.
            // Stacked labels can outgrow a short landscape window. Keep Later visible and let the rows scroll.
            if (waiting > 0) SettingsRows(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (scenesWaiting > 0) RowGo(
                    "Review scenes", value = scenesWaiting.toString(), leading = { ReviewMark(ReviewCategory.SCENE) },
                ) {
                    askedAt = waiting; forced = false
                    vm.ui.metadataReviewOpen = true
                }
                if (portraitsWaiting > 0) RowGo(
                    "Review portraits", value = portraitsWaiting.toString(), leading = { ReviewMark(ReviewCategory.PORTRAIT) },
                ) {
                    askedAt = waiting; forced = false
                    vm.ui.portraitReviewOpen = true
                }
                if (moviesWaiting > 0) RowGo(
                    "Review movie posters", value = moviesWaiting.toString(), leading = { ReviewMark(ReviewCategory.MOVIE) },
                ) {
                    askedAt = waiting; forced = false
                    vm.ui.movieReviewOpen = true
                }
            }
            // (With nothing waiting, Close at the top of the window is the one way out.)
            if (waiting > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ReviewButton("Later", ::closeOrLater)
            }
        }
    }
    // Shown here for Settings too: the player takes Settings off the screen, and this window must come back after.
    if (canShow && vm.ui.portraitReviewOpen) {
        ReviewPortraitsDialog(vm, onPreviewVideo = onPreviewVideo, onDismiss = { vm.ui.portraitReviewOpen = false })
    }
    if (canShow && vm.ui.movieReviewOpen) ReviewMoviesDialog(vm, onPreviewVideo = onPreviewVideo, onDismiss = { vm.ui.movieReviewOpen = false })
    // The review window is shown here (not inside Settings) so the pop-up works from any page. It hides while a
    // video plays and returns at the same file afterwards.
    if (canShow && vm.ui.metadataReviewOpen) {
        SceneMetadataReviewDialog(
            service = service,
            vm = vm,
            onPreviewVideo = onPreviewVideo,
            onDismiss = { vm.ui.metadataReviewOpen = false },
        )
    }
}

/** How long "Later" keeps the review pop-up away. */
internal const val REVIEW_LATER_MS = 4 * 60 * 60 * 1000L

/** Whether the review pop-up asks now: on request, or once lookups settle with more waiting, unless "Later" is in force. */
internal fun reviewPromptDue(forced: Boolean, settled: Boolean, waiting: Int, askedAt: Int, now: Long, quietUntil: Long): Boolean =
    forced || (settled && waiting > askedAt && now >= quietUntil)
