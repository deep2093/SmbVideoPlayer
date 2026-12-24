package com.deepak.videolibrary.server

import com.skywing.api.NameId
import com.skywing.api.NameIds
import com.skywing.api.NameMoved
import com.skywing.api.NameReport
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The names report and the renames, with a fake server and stores (Phase 3B, D-109). */
class NameReporterTest {
    private val day = 24L * 60 * 60 * 1000
    private var now = 100 * day
    private val sent = mutableListOf<List<NameReport>>()
    private val moved = mutableListOf<Triple<String, String, Long>>()
    private val calls = mutableListOf<String>()
    private var reportAnswer: ApiResult<Unit>? = null

    private val api = object : NameCalls {
        override suspend fun report(names: List<NameReport>): ApiResult<NameIds> {
            calls += "report"
            reportAnswer?.let { failure -> @Suppress("UNCHECKED_CAST") return failure as ApiResult<NameIds> }
            sent += names
            return ApiResult.Ok(NameIds(names.map { NameId(it.name, "nam_" + it.name.lowercase()) }))
        }

        override suspend fun move(fromId: String, toName: String, updatedAt: Long): ApiResult<NameMoved> {
            calls += "move"
            moved += Triple(fromId, toName, updatedAt)
            return ApiResult.Ok(NameMoved("nam_" + toName.lowercase()))
        }
    }

    private val store = object : NameStore {
        var hash: String? = null
        var at = 0L
        var waiting = listOf<WaitingMove>()
        val ids = mutableMapOf<String, Pair<String, String>>()

        override fun reportedHash() = hash
        override fun reportedAt() = at
        override fun saveReported(hash: String, at: Long) {
            this.hash = hash
            this.at = at
        }
        override fun moves() = waiting
        override fun saveMoves(moves: List<WaitingMove>) {
            waiting = moves
        }
        override suspend fun nameIdOf(appKey: String) = ids[appKey]?.first
        override suspend fun replaceIds(ids: Map<String, Pair<String, String>>) {
            this.ids.clear()
            this.ids.putAll(ids)
        }
    }

    private val reporter = NameReporter(api, store) { now }
    private val list = listOf(NameTarget("own:1", "Mine", "custom", listOf("itm_1")), NameTarget("vset:s:Set", "Set", "virtual", listOf("itm_2")))

    private fun report(targets: List<NameTarget> = list) = runBlocking { reporter.report(targets) }

    @Test fun unchangedListIsNotSentAgain() {
        assertEquals(ApiResult.Ok(Unit), report())
        now += day
        assertEquals(ApiResult.Ok(Unit), report())
        assertEquals(1, sent.size)
    }

    @Test fun unchangedListIsSentAgainAfterSevenDays() {
        report()
        now += 7 * day + 1
        report()
        assertEquals(2, sent.size)
    }

    @Test fun aChangedListIsSentAtOnce() {
        report()
        report(list.take(1))
        assertEquals(2, sent.size)
    }

    @Test fun movesGoBeforeTheReport() {
        report()
        reporter.queueMove("own:1", "Mine again", 50)
        report(listOf(NameTarget("own:1", "Mine again", "custom", listOf("itm_1"))))
        assertEquals(listOf("report", "move", "report"), calls)
        assertEquals(listOf(Triple("nam_mine", "Mine again", 50L)), moved)
        assertTrue(store.moves().isEmpty())
    }

    @Test fun idsAreStoredByAppKey() {
        report()
        assertEquals("nam_mine" to "custom", store.ids["own:1"])
        assertEquals("nam_set" to "virtual", store.ids["vset:s:Set"])
    }

    /** The ids are kept by the folder's key: a folder made again under its old name, with the same films, gets its id at once. */
    @Test fun aFolderMadeAgainGetsItsId() {
        report()
        report(listOf(list[0].copy(appKey = "own:9"), list[1]))
        assertEquals("nam_mine" to "custom", store.ids["own:9"])
    }

    @Test fun twoFoldersOfOneNameShareItsId() {
        report(listOf(NameTarget("own:1", "Café", "custom", listOf("itm_1")), NameTarget("match:2", "cafe", "custom", listOf("itm_2"))))
        assertEquals(store.ids["own:1"]?.first, store.ids["match:2"]?.first)
    }

    @Test fun aFailedReportKeepsTheOldHashAndTime() {
        report()
        val (hash, at) = store.hash to store.at
        reportAnswer = ApiResult.Unreachable
        now += 8 * day
        assertEquals(ApiResult.Unreachable, report(list.take(1)))
        assertEquals(hash, store.hash)
        assertEquals(at, store.at)
        assertEquals("the ids stay", "nam_set" to "virtual", store.ids["vset:s:Set"])
    }

    @Test fun moveWithoutANameIdIsDropped() {
        reporter.queueMove("own:9", "Never reported", 5)
        report()
        assertTrue(moved.isEmpty())
        assertTrue(store.moves().isEmpty())
    }

    @Test fun aMoveTheServerCannotReachWaits() {
        report()
        reporter.queueMove("own:1", "Later", 60)
        val offline = object : NameCalls by api {
            override suspend fun move(fromId: String, toName: String, updatedAt: Long): ApiResult<NameMoved> = ApiResult.Unreachable
        }
        assertEquals(ApiResult.Unreachable, runBlocking { NameReporter(offline, store) { now }.report(list) })
        assertEquals(listOf(WaitingMove("own:1", "Later", 60)), store.moves())
        assertNull("a waiting move holds the report back", sent.getOrNull(1))
    }
}
