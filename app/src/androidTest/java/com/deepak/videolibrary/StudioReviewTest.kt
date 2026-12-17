package com.deepak.videolibrary

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.LocalLibraryTheme
import com.deepak.videolibrary.ui.MatchReviewPrompt
import com.deepak.videolibrary.ui.LocalStudioMotion
import com.deepak.videolibrary.ui.ReviewAnswers
import com.deepak.videolibrary.ui.ReviewCard
import com.deepak.videolibrary.ui.ReviewCardHeader
import com.deepak.videolibrary.ui.ReviewCategory
import com.deepak.videolibrary.ui.ReviewSceneAnswers
import com.deepak.videolibrary.ui.ReviewWaiting
import com.deepak.videolibrary.ui.ReviewWindow
import com.deepak.videolibrary.ui.SilentFeedback
import com.deepak.videolibrary.ui.StudioReviewOverview
import com.deepak.videolibrary.ui.libraryThemes
import com.deepak.videolibrary.ui.shapes
import com.deepak.videolibrary.ui.studioScheme
import com.deepak.videolibrary.ui.typography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/** Exercise the real dialog shared by local and server review without fetching any media. */
class StudioReviewTest {
    @get:Rule val rule = createComposeRule()

    @Test fun reviewActionsGiveOneFeedbackEventPerDecisionAndDisableWhenBusy() {
        val looks = libraryThemes.filter { it.studio != null }
        assertEquals(10, looks.size)
        val selected = mutableStateOf(looks.first())
        val busy = mutableStateOf(false)
        val muted = mutableStateOf(false)
        val actions = mutableListOf<String>()
        val haptics = mutableListOf<HapticFeedbackType>()
        val recorder = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                haptics += hapticFeedbackType
            }
        }
        rule.setContent {
            val theme = selected.value
            val style = checkNotNull(theme.studio)
            CompositionLocalProvider(
                LocalLibraryTheme provides theme,
                LocalStudioMotion provides false,
                LocalHapticFeedback provides (if (muted.value) SilentFeedback else recorder),
            ) {
                MaterialTheme(
                    colorScheme = theme.studioScheme(if (theme.light) lightColorScheme() else darkColorScheme()),
                    shapes = style.shapes(), typography = style.typography(),
                ) {
                    ReviewWindow("Review", null, { actions += "close" }, category = ReviewCategory.SCENE) {
                        ReviewCard {
                            ReviewCardHeader("My film", null, !busy.value) { actions += "reject all" }
                            ReviewAnswers(!busy.value, { actions += "use" }, { actions += "skip" })
                        }
                    }
                }
            }
        }
        for (look in looks) {
            rule.runOnIdle {
                selected.value = look
                busy.value = false
                actions.clear()
                haptics.clear()
            }
            rule.onNodeWithText("Use this").assertIsDisplayed().performClick()
            rule.onNodeWithText("Not this one").performClick()
            rule.onNodeWithText("Reject all").performClick()
            rule.onNodeWithContentDescription("Close").performClick()
            rule.runOnIdle {
                assertEquals(look.id, listOf("use", "skip", "reject all", "close"), actions)
                assertEquals(
                    look.id,
                    listOf(HapticFeedbackType.Confirm, HapticFeedbackType.Reject, HapticFeedbackType.Reject, HapticFeedbackType.ContextClick),
                    haptics,
                )
                busy.value = true
            }
            for (text in listOf("Use this", "Not this one", "Reject all")) {
                rule.onNodeWithText(text).assertIsNotEnabled()
            }
        }
        rule.runOnIdle {
            busy.value = false
            muted.value = true
            actions.clear()
            haptics.clear()
        }
        rule.onNodeWithText("Use this").performClick()
        rule.runOnIdle {
            assertEquals(listOf("use"), actions)
            assertEquals(0, haptics.size)
        }
    }

    @Test fun posterReviewSurvivesThePlayerReplacingTheEntireLibrary() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val service = ServiceLocator(app, "poster-review-${UUID.randomUUID()}", SettingsStore(app))
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, service) as T
        })[LibraryViewModel::class.java]
        val playing = mutableStateOf(false)
        vm.ui.movieReviewOpen = true
        try {
            rule.setContent {
                CompositionLocalProvider(LocalLibraryTheme provides libraryThemes.first { it.studio != null }) {
                    MaterialTheme {
                        if (!playing.value) MatchReviewPrompt(vm, canShow = true, onPreviewVideo = { playing.value = true })
                    }
                }
            }
            rule.onNodeWithText("Review movie posters").assertIsDisplayed()
            rule.runOnIdle { playing.value = true }
            rule.onNodeWithText("Review movie posters").assertDoesNotExist()
            rule.runOnIdle { playing.value = false }
            rule.onNodeWithText("Review movie posters").assertIsDisplayed()
            rule.onNodeWithContentDescription("Close").performClick()
            rule.runOnIdle { assertEquals(false, vm.ui.movieReviewOpen) }
        } finally {
            rule.runOnIdle { playing.value = true }
            rule.runOnIdle { owner.viewModelStore.clear() }
        }
    }

    @Test fun compactScenesKeepBothAnswersAtFullWidth() {
        rule.setContent {
            CompositionLocalProvider(LocalLibraryTheme provides libraryThemes.first { it.studio != null }) {
                MaterialTheme {
                    Box(Modifier.width(180.dp)) { ReviewSceneAnswers({}, {}) }
                }
            }
        }
        val use = rule.onNodeWithText("Use this").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val skip = rule.onNodeWithText("Not this one").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(use.width, skip.width, 1f)
        assertTrue(skip.top >= use.bottom)
    }

    @Test fun reviewSettingsShowAllThreeQueueCountsAndUpdate() {
        val counts = mutableStateOf(ReviewWaiting(scenes = 3, portraits = 5, movies = 8))
        rule.setContent {
            CompositionLocalProvider(LocalLibraryTheme provides libraryThemes.first { it.studio != null }) {
                MaterialTheme { StudioReviewOverview(counts.value) }
            }
        }
        for (word in listOf("Scenes", "Portraits", "Posters", "3", "5", "8")) {
            rule.onNodeWithText(word).assertIsDisplayed()
        }
        rule.runOnIdle { counts.value = counts.value.copy(movies = 0) }
        rule.onNodeWithText("0").assertIsDisplayed()
        rule.onNodeWithText("8").assertDoesNotExist()
    }
}
