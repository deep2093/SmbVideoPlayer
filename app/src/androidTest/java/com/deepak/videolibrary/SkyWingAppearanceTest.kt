package com.deepak.videolibrary

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SkyWingAppearanceTest {
    @get:Rule val rule = createComposeRule()

    @Test fun allThemeChoicesPersistAndApplyWithoutRestart() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        val previous = prefs.getString("theme", DEFAULT_FAMILY)
        val previousMode = prefs.getString("theme_mode", null)
        var observed = ""
        var generation by mutableIntStateOf(0)
        try {
            rule.setContent {
                key(generation) {
                    VideoLibraryTheme {
                        val active = LocalLibraryTheme.current.id
                        SideEffect { observed = active }
                        Column(Modifier.verticalScroll(rememberScrollState())) { ThemeSettings() }
                    }
                }
            }
            // Every family, by day and by night (owner, 2026-12-15: Pixallery's themes, each with day and night).
            listOf(ThemeMode.DAY to "Day", ThemeMode.NIGHT to "Night").forEach { (mode, label) ->
                rule.onNodeWithText(label).performScrollTo().performClick()
                themeFamilies.forEach { family ->
                    val look = if (mode == ThemeMode.DAY) family.day else family.night
                    rule.onNodeWithContentDescription(family.label).performScrollTo().performClick()
                    rule.runOnIdle {
                        assertEquals(family.key, prefs.getString("theme", null))
                        assertEquals(look.id, observed)
                        generation++ // Recreate the theme composition, forcing a fresh preference read.
                    }
                    rule.runOnIdle { assertEquals(look.id, observed) }
                }
            }
        } finally {
            prefs.edit().putString("theme", previous).putString("theme_mode", previousMode).commit()
        }
    }

    @Test fun adaptiveIconsAndBrandResolveInBothSystemModes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(context.applicationInfo.loadLabel(context.packageManager).toString().startsWith("SkyWing"))
        listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES).forEach { mode ->
            val config = Configuration(context.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
            }
            val themed = context.createConfigurationContext(config)
            assertNotNull(themed.getDrawable(R.mipmap.ic_launcher))
            assertNotNull(themed.getDrawable(R.mipmap.ic_launcher_round))
            assertNotNull(themed.getDrawable(R.drawable.ic_skywing_monochrome))
        }
    }
}
