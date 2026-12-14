package com.deepak.videolibrary

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.deepak.videolibrary.ui.DiagnosticsSettings
import org.junit.Rule
import org.junit.Test

/** The owner's device check (2026-12-14): the Diagnostics page shows what helps, not memory and frame figures. */
class DiagnosticsScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun showsTheSwitchAndButtonsWithoutTechnicalFigures() {
        compose.setContent { MaterialTheme { DiagnosticsSettings() } }
        compose.onNodeWithText("Enable diagnostics").assertExists()
        compose.onNodeWithText("Export report").assertExists()
        compose.onNodeWithText("Java heap", substring = true).assertDoesNotExist()
        compose.onNodeWithText("refresh rate", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Rendered frames", substring = true).assertDoesNotExist()
    }
}
