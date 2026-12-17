package com.deepak.videolibrary.server

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Watch progress of one attached library (Phase 4B). [background] is the server's own scope. */
class ServerProgress(val writer: ProgressWriter, private val background: CoroutineScope) {
    private val inOrder = Mutex()

    /**
     * Runs [write] in the server's scope, one at a time in the order of the calls: closing the app's window ends the
     * screen and its scope, and the last save with it. Undispatched, so a later call can't overtake an earlier one.
     */
    fun keep(write: suspend () -> Unit): Job = background.launch(start = CoroutineStart.UNDISPATCHED) {
        inOrder.withLock {
            try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The class only: a database message can name a path.
                Log.w("ServerProgress", "A position was not kept: ${e.javaClass.simpleName}")
            }
        }
    }
}
