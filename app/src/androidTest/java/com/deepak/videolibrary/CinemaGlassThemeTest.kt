package com.deepak.videolibrary

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.ui.ThemeSettings
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Cinema Glass on the Theme page (owner, 2026-12-15): it is the seventh tile, past the edge of a phone's screen, so the
 * page opens with the chosen theme's tile in view.
 */
class CinemaGlassThemeTest {
    @get:Rule val rule = createComposeRule()

    private val prefs = InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private var before: String? = null

    @Before fun choose() {
        before = prefs.getString("theme", null)
        prefs.edit().putString("theme", "CINEMA_GLASS").commit()
    }

    @After fun restore() {
        prefs.edit().apply { if (before == null) remove("theme") else putString("theme", before) }.commit()
    }

    @Test fun theChosenThemesTileIsInViewWhenThePageOpens() {
        rule.setContent { VideoLibraryTheme { ThemeSettings() } }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Cinema Glass").assertIsDisplayed().assertIsSelected()
    }
}
