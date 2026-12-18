package com.deepak.videolibrary

import android.app.Application
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.deepak.videolibrary.data.HiddenItem
import com.deepak.videolibrary.settings.SettingsStore
import com.deepak.videolibrary.settings.SmbSettings
import com.deepak.videolibrary.ui.LibraryViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.UUID

/**
 * Phase 4C: what changes with attaching and leaving the server follows it at once, not only after another change to
 * the library (final review, findings 3 and 4). Nothing answers at the server's address here.
 */
class ServerChangesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val id = "server-changes-${UUID.randomUUID()}"
    private val settings = SettingsStore(object : ContextWrapper(app) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = app.getSharedPreferences("$id-$name", mode)
    }).apply { save(SmbSettings()) }
    private val services = ServiceLocator(app, id, settings)
    private val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    private val vm = ViewModelProvider(owner, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(app, services) as T
    })[LibraryViewModel::class.java]

    @After fun forget() {
        services.stopServer()
        services.serverAttachment.clear()
        closeAfterUse(vm, owner.viewModelStore, services)
        app.deleteSharedPreferences("$id-smb_settings")
    }

    private suspend fun hiddenShown(count: Int) = withTimeout(10_000) { vm.hiddenList.first { it.size == count } }

    /** The Settings list and the empty Videos page watch this, so attaching and leaving show on them at once. */
    @Test fun theServerStateIsWatched() {
        assertNull(vm.serverNow.value)
        val started = services.startServer()
        assertSame(started, vm.serverNow.value)
        services.stopServer()
        assertNull(vm.serverNow.value)
    }

    /** A hide whose film is gone leaves the list while attached, and is back the moment the device leaves the server. */
    @Test fun theHiddenListFollowsAttachingAndLeaving() = runBlocking {
        services.db.libraryState().hide(HiddenItem(services.connectionKey, "FILE", "Films/gone.mkv", "gone.mkv"))
        hiddenShown(1)
        services.startServer()
        hiddenShown(0)
        services.stopServer()
        assertEquals("gone.mkv", hiddenShown(1).single().label)
    }
}
