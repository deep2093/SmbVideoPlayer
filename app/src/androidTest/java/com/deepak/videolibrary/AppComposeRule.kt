package com.deepak.videolibrary

import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.IdlingResource
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * The Compose rule of all of this app's tests. Effects go on in the main thread, as they do in the app.
 *
 * With `createComposeRule()` alone an effect goes on in the thread its background lookup ended in and announces its change
 * from there. A list being drawn at that moment breaks off (GitHub run 367), and a window being put together for the first
 * time never hears of it and waits for ever (run 368). In the app both happen in the main thread, one after the other.
 *
 * This rule keeps effects in a queue instead. The test's own "is all at rest?" question, asked in the main thread before
 * every look and every tap, runs the ones that are due, so a test sees what it always saw.
 */
@OptIn(ExperimentalTestApi::class)
internal fun appComposeRule(): ComposeContentTestRule = StandardTestDispatcher().let { AppComposeRule(createComposeRule(it), it) }

@OptIn(ExperimentalCoroutinesApi::class)
private class AppComposeRule(private val rule: ComposeContentTestRule, private val effects: TestDispatcher) : ComposeContentTestRule by rule {
    private val dueEffects = object : IdlingResource {
        override val isIdleNow: Boolean
            get() {
                effects.scheduler.runCurrent()
                val settled = !Snapshot.current.hasPendingChanges() && Recomposer.runningRecomposers.value.none { it.hasPendingWork }
                // A test that moves the clock by hand also decides when the next frame comes.
                return settled || !rule.mainClock.autoAdvance
            }
    }

    /**
     * Redrawing is under way before the first page is shown, as in the app; begun after it, it puts every page together
     * twice. [dueEffects] is signed up inside the rule and so asked last: after the redraws, which may queue more effects.
     */
    override fun apply(base: Statement, description: Description): Statement = rule.apply(
        object : Statement() {
            override fun evaluate() {
                rule.runOnUiThread { effects.scheduler.runCurrent() }
                rule.registerIdlingResource(dueEffects)
                base.evaluate()
            }
        },
        description,
    )
}
