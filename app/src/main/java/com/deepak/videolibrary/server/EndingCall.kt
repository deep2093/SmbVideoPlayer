package com.deepak.videolibrary.server

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.Call

/** [work] waits for this call. When it is cancelled the call ends too: a blocked thread doesn't notice by itself. */
internal suspend fun <T> Call.endingWithItsJob(work: suspend () -> T): T = coroutineScope {
    val ender = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            this@endingWithItsJob.cancel()
        }
    }
    try {
        work()
    } finally {
        ender.cancel()
    }
}
