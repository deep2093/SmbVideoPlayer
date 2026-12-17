package com.deepak.videolibrary

import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** [appComposeRule] keeps the tests from stumbling over something the app can't do. */
class AppComposeRuleTest {
    @get:Rule val rule = appComposeRule()

    /** With `createComposeRule()` alone this window waits for ever, every time. */
    @Test fun anAnswerThatComesWhileItsWindowIsPutTogetherIsShown() {
        val drawing = CountDownLatch(1)
        var answeredIn = ""
        rule.setContent {
            val answer by produceState("waiting") {
                val found = withContext(Dispatchers.IO) { drawing.await(5, TimeUnit.SECONDS); "there" }
                answeredIn = Thread.currentThread().name
                value = found
            }
            Dialog({}) {
                drawing.countDown()
                Thread.sleep(200) // a slow device, while the answer arrives
                Text(answer)
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("there").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("there").assertIsDisplayed()
        assertEquals("main", answeredIn)
    }

    /** As in the app, redrawing is under way before the first page is shown; begun after it, it puts every page together twice. */
    @Test fun thePageIsPutTogetherOnce() {
        var times = 0
        rule.setContent {
            times++
            Text("Shown")
        }
        rule.onNodeWithText("Shown").assertIsDisplayed()
        assertEquals(1, times)
    }

    /** What an effect shows after a tap is there when the test looks next, without waiting for it. */
    @Test fun whatEffectsShowAfterATapIsThereAtTheNextLook() {
        var round by mutableIntStateOf(0)
        rule.setContent {
            key(round) {
                var steps by remember { mutableIntStateOf(0) }
                // Each step begins with the redraw the one before it asked for.
                for (step in 1..3) if (steps >= step) LaunchedEffect(step) { steps = maxOf(steps, step + 1) }
                Text("Tap $round", Modifier.clickable { steps = 1 })
                if (steps == 4) Text("Shown $round")
            }
        }
        repeat(25) { now ->
            rule.onNodeWithText("Tap $now").performClick()
            rule.onNodeWithText("Shown $now").assertIsDisplayed()
            rule.runOnIdle { round++ }
        }
    }
}
