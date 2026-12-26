package com.deepak.videolibrary

import android.app.Application
import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.downloads.DownloadPrefs
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.ui.DownloadsPage
import com.deepak.videolibrary.ui.LibraryViewModel
import com.deepak.videolibrary.ui.VideoLibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class DownloadsPageTest {
    @get:Rule val rule = appComposeRule()

    /** D-214: off until somebody switches it on, and kept on this device. */
    @Test fun downloadsOnlyOverWifiAreASwitchOnThePage() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val before = DownloadPrefs.onlyOverWifi(app)
        app.getSharedPreferences("downloads", Context.MODE_PRIVATE).edit().remove("only_over_wifi").commit()
        assertEquals("nobody has touched it", false, DownloadPrefs.onlyOverWifi(app))
        val services = ServiceLocator(app, "downloads-page-${UUID.randomUUID()}", SettingsStore(app))
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
        })[LibraryViewModel::class.java]
        val visible = mutableStateOf(true)
        try {
            rule.setContent { if (visible.value) VideoLibraryTheme { DownloadsPage(vm) {} } }
            rule.onNodeWithText("Simultaneous downloads").assertIsDisplayed()
            rule.onNodeWithText("No downloads over mobile data", substring = true).assertIsDisplayed()
            for (on in listOf(true, false)) {
                rule.onNodeWithText("Download films only over Wi-Fi").performClick()
                rule.waitForIdle()
                assertEquals(on, DownloadPrefs.onlyOverWifi(app))
            }
        } finally {
            DownloadPrefs.setOnlyOverWifi(app, before)
            rule.runOnIdle { visible.value = false }
            rule.waitForIdle()
            owner.viewModelStore.clear()
            services.db.close()
        }
    }
}
