package com.deepak.videolibrary.server

import com.skywing.api.ResolveCandidate
import com.skywing.api.ResolveMatch
import com.skywing.api.ResolveReply
import com.skywing.api.ResolveSample
import com.skywing.client.connect.ApiResult
import com.skywing.client.connect.LeaveResult
import com.skywing.client.connect.PairResult
import com.skywing.client.connect.ServerProfile
import com.skywing.client.skywing.ImportSummary
import com.skywing.client.skywing.MappingProposal
import com.skywing.client.skywing.PathMapping
import com.skywing.client.skywing.SyncResult
import kotlinx.coroutines.runBlocking
import com.skywing.client.skywing.ProgressSyncResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Attaching a library (doc 06 sections 3.1, 9), with a fake for every step. */
class AttachFlowTest {
    private val profile = ServerProfile("s", "192.168.1.10", 8097, "sample-name.example", 443, "CA", "d", "CERT")
    private val synced = SyncResult.Synced(pages = 1, changed = 10, removed = 0, resynced = true)
    private val calls = mutableListOf<String>()
    private var paired = false
    private var pairResult: PairResult = PairResult.Paired(profile)
    private var videos = (1..20).map { "USB/Films/$it.mkv" to it.toLong() }
    private var syncRun = SyncRun(synced, null, synced)
    private var serverPrefix = ""
    private var saved: PathMapping? = null
    private var savedServerOnly: Boolean? = null

    /** The server has every sample under [serverPrefix] (the app's "USB" folder). */
    private fun reply(samples: List<ResolveSample>) = ResolveReply(
        samples.mapIndexed { i, s ->
            ResolveMatch(i, listOf(ResolveCandidate("i$i", listOf(serverPrefix, s.path.removePrefix("USB/")).filter { it.isNotEmpty() }.joinToString("/"))))
        },
    )

    private var nothingSetUp = false

    private fun flow(serverOnly: Boolean = false) = AttachFlow(
        pairedNotAttached = { paired && saved == null },
        pair = { _, _, _ -> calls += "pair"; pairResult.also { if (it is PairResult.Paired) paired = true } },
        resolve = { samples -> calls += "resolve"; ApiResult.Ok(reply(samples)) },
        localVideos = { videos },
        saveAttachment = { mapping, only -> calls += "save"; saved = mapping; savedServerOnly = only },
        syncAll = { calls += "syncAll"; syncRun },
        leave = { calls += "leave"; paired = false; LeaveResult.Left },
        linkedVideos = { 20 },
        serverOnly = { serverOnly || nothingSetUp },
    )

    @Test fun confirmedMappingAttachesAndSyncs() = runBlocking {
        val flow = flow()
        flow.start()
        assertEquals(AttachStep.EnterAddress, flow.step.value)
        flow.pair("192.168.1.10", "123456", "Sample tablet")
        val mapping = flow.step.value as AttachStep.Mapping
        val confirm = mapping.proposal as MappingProposal.Confirm
        assertEquals(PathMapping("USB", ""), confirm.mapping)
        assertEquals("Your library's ‘USB’ is the server's top level", mappingLine(confirm))
        flow.accept(confirm.mapping)
        assertEquals(listOf("pair", "resolve", "save", "syncAll"), calls)
        assertEquals(PathMapping("USB", ""), saved)
        assertEquals(AttachStep.Done(20, null), flow.step.value)
    }

    /** Phase 4C: a device with no drive pairs and attaches with the plain mapping, sending no samples (D-131). */
    @Test fun serverOnlyAttachesWithThePlainMappingAndNoSamples() = runBlocking {
        videos = emptyList()
        val flow = flow(serverOnly = true)
        flow.start()
        assertEquals(AttachStep.EnterAddress, flow.step.value)
        flow.pair("192.168.1.10", "123456", "Sample phone")
        assertEquals(listOf("pair", "save", "syncAll"), calls)
        assertEquals(PathMapping("", ""), saved)
        assertEquals(true, savedServerOnly)
        assertEquals(AttachStep.Done(20, null), flow.step.value)
    }

    /** Phase 4C: pairing that stopped after the code was taken finishes on the next start, without a mapping step. */
    @Test fun serverOnlyAlreadyPairedFinishesOnStart() = runBlocking {
        paired = true
        videos = emptyList()
        val flow = flow(serverOnly = true)
        flow.start()
        assertEquals(listOf("save", "syncAll"), calls)
        assertEquals(PathMapping("", ""), saved)
        assertEquals(true, savedServerOnly)
        assertTrue(flow.step.value is AttachStep.Done)
    }

    /** The choice is read when pairing finishes, not when the page opened: a library emptied since then pairs server-only. */
    @Test fun theChoiceIsReadWhenPairingFinishes() = runBlocking {
        videos = emptyList()
        val flow = flow()
        flow.start()
        nothingSetUp = true
        flow.pair("192.168.1.10", "123456", "Sample phone")
        assertEquals(listOf("pair", "save", "syncAll"), calls)
        assertEquals(true, savedServerOnly)
    }

    @Test fun aDriveLibraryIsSavedWithoutTheMark() = runBlocking {
        val flow = flow()
        flow.start()
        flow.pair("192.168.1.10", "123456", "Sample tablet")
        flow.accept(PathMapping("USB", ""))
        assertEquals(false, savedServerOnly)
    }

    @Test fun importRunsOnceAfterTheFirstSync() = runBlocking {
        assertEquals(listOf("Attached. 20 videos are on the server."), doneLines(AttachStep.Done(20, null)))
        val summary = ImportSummary(applied = 7, skippedOlder = 0, unmatched = 2, unmatchedSample = listOf("x"))
        syncRun = SyncRun(synced, ApiResult.Ok(summary), synced)
        val flow = flow()
        flow.start()
        flow.pair("192.168.1.10", "123456", "Sample tablet")
        flow.accept(PathMapping("USB", ""))
        val done = flow.step.value as AttachStep.Done
        assertEquals(summary, done.imported)
        assertEquals(
            listOf("Attached. 20 videos are on the server.", "Moved your hidden items to the server: 7 (2 couldn't be matched)."),
            doneLines(done),
        )
    }

    @Test fun eachPairResultHasItsMessage() = runBlocking {
        val expected = mapOf(
            PairResult.CodeInvalid to "That code didn't work. Make a new one and try again.",
            PairResult.NotAtHome to "Pair at home, on the same network as the server.",
            PairResult.TooManyAttempts(150) to "Too many tries. Try again in 3 min.",
            PairResult.TooManyAttempts(10) to "Too many tries. Try again in 1 min.",
            PairResult.ServerMismatch to "That address answered as a different server.",
            PairResult.Unreachable to "The server didn't answer at that address.",
            PairResult.Other(ApiResult.ServerError(500, null)) to "Pairing didn't finish. Try again.",
        )
        for ((result, message) in expected) {
            pairResult = result
            val flow = flow()
            flow.start()
            flow.pair("192.168.1.10", "123456", "Sample tablet")
            assertEquals(AttachStep.Problem(message, AttachStep.EnterAddress), flow.step.value)
        }
    }

    @Test fun askShowsTheBestGuess() = runBlocking {
        // Only 4 of 20 videos are on the server: too few to confirm.
        val flow = AttachFlow(
            pairedNotAttached = { false },
            pair = { _, _, _ -> PairResult.Paired(profile) },
            resolve = { samples ->
                ApiResult.Ok(ResolveReply(samples.take(4).mapIndexed { i, s -> ResolveMatch(i, listOf(ResolveCandidate("i$i", s.path.removePrefix("USB/")))) }))
            },
            localVideos = { videos },
            saveAttachment = { _, _ -> },
            syncAll = { syncRun },
            leave = { LeaveResult.Left },
            linkedVideos = { 4 },
        )
        flow.start()
        flow.pair("192.168.1.10", "123456", "Sample tablet")
        val ask = (flow.step.value as AttachStep.Mapping).proposal as MappingProposal.Ask
        assertEquals(PathMapping("USB", ""), ask.bestGuess)
        assertEquals("Only 4 of 4 sample videos agree. Check the folders below.", flow.askLine(ask))
        assertEquals(4, flow.agreeing(PathMapping("USB", "")))
        assertEquals("4 of 4 match", flow.checkLine(PathMapping("USB", "")))
        assertEquals("0 of 4 match", flow.checkLine(PathMapping("USB", "Other")))
    }

    @Test fun failedFirstSyncCanBeTriedAgain() = runBlocking {
        syncRun = SyncRun(SyncResult.Failed(ApiResult.Unreachable), null, null)
        val flow = flow()
        flow.start()
        flow.pair("192.168.1.10", "123456", "Sample tablet")
        flow.accept(PathMapping("USB", ""))
        val problem = flow.step.value as AttachStep.Problem
        assertEquals(AttachStep.Syncing, problem.back)
        // The attachment stays; the job would run the same steps later.
        assertEquals(PathMapping("USB", ""), saved)
        syncRun = SyncRun(synced, null, synced)
        flow.retry()
        assertEquals(AttachStep.Done(20, null), flow.step.value)
        assertEquals(listOf("pair", "resolve", "save", "syncAll", "syncAll"), calls)
    }

    @Test fun noVideosAsksForAScanFirst() = runBlocking {
        videos = listOf("content://media/external/video/1" to 1L)
        val flow = flow()
        flow.start()
        flow.pair("192.168.1.10", "123456", "Sample tablet")
        assertEquals("Scan this library over the drive first, then attach it.", (flow.step.value as AttachStep.Problem).message)
        assertTrue("resolve" !in calls)
    }

    @Test fun pairedButNotAttachedResumesAtTheMapping() = runBlocking {
        paired = true
        val flow = flow()
        flow.start()
        assertTrue(flow.step.value is AttachStep.Mapping)
        assertEquals(listOf("resolve"), calls)
    }

    @Test fun cancelAtTheMappingStepLeaves() = runBlocking {
        val flow = flow()
        flow.start()
        flow.pair("192.168.1.10", "123456", "Sample tablet")
        flow.cancel()
        assertEquals(listOf("pair", "resolve", "leave"), calls)
        assertEquals(AttachStep.EnterAddress, flow.step.value)
        assertNull(saved)
    }

    // Phase 4B: how much of the watch history went up.

    @Test fun theWatchHistoryLineCountsWhatIsOnTheServer() {
        assertEquals("Your watch history is on the server: 214 films.", historyLine(ImportSummary(200, 14, 0, emptyList())))
        assertEquals("Your watch history is on the server: 214 films (3 couldn't be matched).", historyLine(ImportSummary(214, 0, 3, emptyList())))
        assertEquals("Your watch history is on the server: 1 film.", historyLine(ImportSummary(1, 0, 0, emptyList())))
        assertEquals(null, historyLine(ImportSummary(0, 0, 0, emptyList())))
        assertEquals("nothing to say about none", null, historyLine(ImportSummary(0, 0, 3, emptyList())))
    }

    @Test fun theDoneScreenSaysTheWatchHistoryWentUp() {
        val done = AttachStep.Done(20, null, history = ImportSummary(214, 0, 0, emptyList()))
        assertEquals(listOf("Attached. 20 videos are on the server.", "Your watch history is on the server: 214 films."), doneLines(done))
        assertEquals(1, doneLines(AttachStep.Done(20, null, history = ImportSummary(0, 0, 0, emptyList()))).size)
    }

    @Test fun theFirstSyncsHistoryReachesTheDoneScreen() = runBlocking {
        val history = ImportSummary(214, 0, 0, emptyList())
        val flow = AttachFlow(
            pairedNotAttached = { true }, pair = { _, _, _ -> PairResult.Unreachable }, resolve = { ApiResult.NotFound }, localVideos = { emptyList() },
            saveAttachment = { _, _ -> }, syncAll = {
                val synced = SyncResult.Synced(pages = 1, changed = 0, removed = 0, resynced = false)
                SyncRun(synced, null, synced, progress = ProgressSyncResult.Synced(sent = 0, changed = 214, imported = history))
            },
            leave = { LeaveResult.Left }, linkedVideos = { 20 },
        )
        flow.accept(PathMapping("USB", ""))
        assertEquals(AttachStep.Done(20, null, history), flow.step.value)
    }
}
