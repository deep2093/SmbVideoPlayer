package com.deepak.videolibrary.server

import com.skywing.api.ScanAccepted
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.CancellationException

/** After a file action over SMB on an attached library: the server rescans around the changed places, then syncs. */
class TransferFollowUp(
    private val scope: suspend () -> ServerScope,
    private val scanAround: suspend (List<String>) -> ApiResult<ScanAccepted>,
    private val sync: () -> Unit,
) {
    /** [operation] is MOVE, COPY or DELETE, with the app paths the worker used. A failure is never shown. */
    suspend fun after(operation: String, source: String, destination: String) {
        val changed = when (operation) {
            "MOVE" -> listOf(source, destination)
            "COPY" -> listOf(destination)
            "DELETE" -> listOf(source)
            else -> emptyList()
        }
        val current = scope()
        val paths = changed.mapNotNull { current.sharePathOf(it) }.distinct()
        if (paths.isEmpty()) return
        try {
            scanAround(paths)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The next Refresh catches up.
        }
        sync()
    }
}
