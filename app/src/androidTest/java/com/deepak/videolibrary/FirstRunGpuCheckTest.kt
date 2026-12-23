package com.deepak.videolibrary

import android.content.Context
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.ui.FirstRunGpuCheck
import com.deepak.videolibrary.ui.GpuQualityStore
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The smoothing set-up at the first start, on a device whose graphics chip doesn't play along. */
class FirstRunGpuCheckTest {
    @get:Rule val rule = appComposeRule()

    private val prefs = InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
    private val key = "native_gpu_levels_v2"
    private val before = prefs.getString(key, null)

    @Before fun notCheckedYet() { prefs.edit().remove(key).commit() }

    @After fun putBack() { prefs.edit().putString(key, before).commit() }

    @Test fun aCheckThatFailsSaysSoAndCanBeStartedAgain() {
        var tries = 0
        rule.setContent {
            VideoLibraryTheme {
                FirstRunGpuCheck(smoothing = true) { _, onStatus ->
                    onStatus("Level 1")
                    if (++tries == 1) throw IllegalStateException("The driver gave up")
                    "2|sample"
                }
            }
        }
        fun shows(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

        rule.onNodeWithText("Start test").performClick()
        rule.waitUntil("it says so", 5_000) { shows("The check couldn't run. Try again.") }
        rule.onNodeWithText("Later").assertExists()
        assertNull("nothing is saved", GpuQualityStore.read(InstrumentationRegistry.getInstrumentation().targetContext))

        rule.onNodeWithText("Start test").performClick()
        rule.waitUntil("the second try is done", 5_000) { shows("Done. This device can smooth up to") }
        assertEquals(2, tries)
        assertEquals("2|sample", prefs.getString(key, null))
        rule.onNodeWithText("OK").performClick()
        rule.waitUntil("it is gone", 5_000) { !shows("Set up smooth motion") }
    }
}
