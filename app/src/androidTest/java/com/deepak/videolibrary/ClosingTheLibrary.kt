package com.deepak.videolibrary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Ends [model] and closes the library's database once the model's last lookup has ended. Closed under a lookup still
 * running, the database throws on that lookup's thread and takes the whole test run with it (GitHub run 365, Android 10).
 */
internal fun closeAfterUse(model: ViewModel, store: ViewModelStore, services: ServiceLocator) {
    val work = model.viewModelScope.coroutineContext.job
    InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }
    runBlocking { withTimeoutOrNull(10_000) { work.join() } }
    services.db.close()
}
