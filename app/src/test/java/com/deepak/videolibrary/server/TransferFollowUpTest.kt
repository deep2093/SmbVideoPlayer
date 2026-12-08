package com.deepak.videolibrary.server

import com.deepak.videolibrary.scan.GroupingRule
import com.skywing.api.ScanAccepted
import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.PathMapping
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class TransferFollowUpTest {
    private val scope = ServerScope(PathMapping("USB", ""), listOf("USB/Films"), GroupingRule.COMMA_OR_HYPHEN)
    private val scanned = mutableListOf<List<String>>()
    private var syncs = 0
    private var reply: () -> ApiResult<ScanAccepted> = { ApiResult.Ok(ScanAccepted("running")) }
    private val followUp = TransferFollowUp(
        scope = { scope },
        scanAround = { paths -> scanned += paths; reply() },
        sync = { syncs++ },
    )

    @Test
    fun moveScansAroundBothPlaces() = runBlocking {
        followUp.after("MOVE", "USB/Films/a.mkv", "USB/Films/Old/a.mkv")
        assertEquals(listOf(listOf("Films/a.mkv", "Films/Old/a.mkv")), scanned)
        assertEquals(1, syncs)
    }

    @Test
    fun copyScansTheDestination() = runBlocking {
        followUp.after("COPY", "USB/Films/a.mkv", "USB/Films/Copy/a.mkv")
        assertEquals(listOf(listOf("Films/Copy/a.mkv")), scanned)
        assertEquals(1, syncs)
    }

    @Test
    fun deleteScansTheSource() = runBlocking {
        followUp.after("DELETE", "USB/Films/a.mkv", "")
        assertEquals(listOf(listOf("Films/a.mkv")), scanned)
        assertEquals(1, syncs)
    }

    @Test
    fun pathsOutsideTheScopeAreLeftOut() = runBlocking {
        followUp.after("MOVE", "USB/Films/a.mkv", "USB/Music/a.mkv")
        assertEquals(listOf(listOf("Films/a.mkv")), scanned)
        followUp.after("DELETE", "USB/Music/b.mkv", "")
        assertEquals(1, scanned.size)
        assertEquals(1, syncs)
    }

    @Test
    fun aFailedScanStillSyncs() = runBlocking {
        reply = { ApiResult.Unreachable }
        followUp.after("DELETE", "USB/Films/a.mkv", "")
        reply = { throw IOException("gone") }
        followUp.after("DELETE", "USB/Films/b.mkv", "")
        assertEquals(2, syncs)
    }
}
