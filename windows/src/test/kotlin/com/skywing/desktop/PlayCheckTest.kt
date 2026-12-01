package com.skywing.desktop

import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/**
 * M4 item 4: the check before a video plays. It runs off the screen thread, asks a network drive's SMB port before
 * Windows is asked for the file (Windows took about 21 s to give up on an address that didn't answer), and names the
 * drive when no address answers. Documentation addresses only (198.51.100.x); nothing here touches a network.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayCheckTest {
    private val main = "198.51.100.10"
    private val drive = """\\$main\Videos"""
    private val film = File("""$drive\Film.mp4""")
    private val local = File("""C:\Videos\Clip.mp4""")
    private val noFileCheck: (File) -> Boolean = { fail("Windows must not be asked for $it before its drive answers") }
    private val noDrive: (String) -> String? = { fail("a file on this PC has no drive to ask ($it)") }

    // M4 item 5: a share that moved is asked at its place (198.51.100.20), and still filed under its key.
    private val movedPlace = """\\198.51.100.20\Media\Old"""

    @AfterTest
    fun forgetMoves() {
        ShareMoves.use(ShareMoveState())
    }

    private fun moveDriveToPlace() = ShareMoves.use(ShareMoves.moved(drive, movedPlace, 1L))

    @Test
    fun aMovedShareIsAskedAtItsPlace() {
        moveDriveToPlace()
        val asked = mutableListOf<String>()
        val reach = VideoReach(mappedShare = { null }, resolve = { asked += it; null }, exists = noFileCheck)
        assertEquals(PlayCheck.NoAnswer(film, movedPlace), reach.check(film, listOf(film)))
        assertEquals(listOf("198.51.100.20"), asked)
    }

    @Test
    fun aMovedShareThatAnswersPlaysFromItsPlace() {
        moveDriveToPlace()
        val checked = mutableListOf<File>()
        val reach = VideoReach(mappedShare = { null }, resolve = { it }, exists = { checked += it; true })
        val there = File("""$movedPlace\Film.mp4""")
        assertEquals(PlayCheck.Ready(there, listOf(there, local)), reach.check(film, listOf(film, local)))
        assertEquals(listOf(there), checked)
    }

    @Test
    fun aMappedLetterOnAMovedShareIsAskedAtThePlace() {
        moveDriveToPlace()
        val onLetter = File("""Y:\Film.mp4""")
        val asked = mutableListOf<String>()
        val reach = VideoReach(
            mappedShare = { path -> if (path.startsWith("Y:")) movedPlace + path.substring(2) else null },
            resolve = { host -> asked += host; null },
            exists = noFileCheck,
        )
        assertEquals(PlayCheck.NoAnswer(onLetter, "Y: ($movedPlace)"), reach.check(onLetter, listOf(onLetter)))
        assertEquals(listOf("198.51.100.20"), asked)
    }

    @Test
    fun aDriveThatDoesNotAnswerIsNamedWithoutAskingWindowsForTheFile() {
        val reach = VideoReach(mappedShare = { null }, resolve = { null }, exists = noFileCheck)
        assertEquals(PlayCheck.NoAnswer(film, drive), reach.check(film, listOf(film)))
    }

    @Test
    fun aMappedDriveLetterIsAskedThroughItsShare() {
        val onLetter = File("""Y:\Films\Film.mp4""")
        val asked = mutableListOf<String>()
        val reach = VideoReach(
            mappedShare = { path -> if (path.startsWith("Y:")) drive + path.substring(2) else null },
            resolve = { host -> asked += host; null },
            exists = noFileCheck,
        )
        assertEquals(PlayCheck.NoAnswer(onLetter, "Y: ($drive)"), reach.check(onLetter, listOf(onLetter)))
        assertEquals(listOf(main), asked)
    }

    @Test
    fun onADriveThatAnswersTheVideoPlaysAsGiven() {
        val reach = VideoReach(mappedShare = { null }, resolve = { it }, exists = { true })
        assertEquals(PlayCheck.Ready(film, listOf(film, local)), reach.check(film, listOf(film, local)))
    }

    @Test
    fun whenAnotherAddressAnswersTheVideoAndItsQueueUseIt() {
        val other = "198.51.100.11"
        val next = File("""$drive\Next.mp4""")
        val checked = mutableListOf<File>()
        val reach = VideoReach(mappedShare = { null }, resolve = { other }, exists = { checked += it; true })
        val moved = File("""\\$other\Videos\Film.mp4""")
        assertEquals(
            PlayCheck.Ready(moved, listOf(moved, File("""\\$other\Videos\Next.mp4"""), local)),
            reach.check(film, listOf(film, next, local)),
        )
        assertEquals(listOf(moved), checked)
    }

    @Test
    fun aMissingFileOnADriveThatAnswersIsReportedMissing() {
        val reach = VideoReach(mappedShare = { null }, resolve = { it }, exists = { false })
        assertEquals(PlayCheck.Missing(film), reach.check(film, listOf(film)))
    }

    @Test
    fun aFileOnThisPcIsCheckedWithoutAskingAnyDrive() {
        val reach = VideoReach(mappedShare = { null }, resolve = noDrive, exists = { false })
        assertEquals(PlayCheck.Missing(local), reach.check(local, listOf(local)))
    }

    @Test
    fun aLongNetworkPathIsAskedThroughItsShare() {
        val long = File("""\\?\UNC\$main\Videos\Film.mp4""")
        val asked = mutableListOf<String>()
        val reach = VideoReach(mappedShare = { null }, resolve = { asked += it; null }, exists = noFileCheck)
        assertEquals(PlayCheck.NoAnswer(long, drive), reach.check(long, listOf(long)))
        assertEquals(listOf(main), asked)
    }

    @Test
    fun aLongPathOnThisPcIsALocalFile() {
        val long = File("""\\?\C:\Videos\Clip.mp4""")
        val reach = VideoReach(mappedShare = { null }, resolve = noDrive, exists = { true })
        assertEquals(PlayCheck.Ready(long, listOf(long)), reach.check(long, listOf(long)))
    }

    @Test
    fun aWebDavPathIsLeftToWindowsBecauseItHasNoSmbPort() {
        val dav = File("""\\files.example.com@SSL\DavWWWRoot\Film.mp4""")
        val reach = VideoReach(mappedShare = { null }, resolve = noDrive, exists = { true })
        assertEquals(PlayCheck.Ready(dav, listOf(dav)), reach.check(dav, listOf(dav)))
    }

    @Test
    fun aNewerVideoDropsTheOlderAnswer() = runTest {
        val answers = mutableListOf<PlayCheck>()
        val checks = PlayChecks(this) { file, queue -> delay(if (file == film) 3_000 else 10); PlayCheck.Ready(file, queue) }
        checks.start(film, listOf(film)) { answers += it }
        advanceTimeBy(100)
        checks.start(local, listOf(local)) { answers += it }
        advanceUntilIdle()
        assertEquals(listOf<PlayCheck>(PlayCheck.Ready(local, listOf(local))), answers)
        assertNull(checks.waiting)
    }

    @Test
    fun aSlowCheckShowsTheNoticeUntilItsAnswer() = runTest {
        val answers = mutableListOf<PlayCheck>()
        val checks = PlayChecks(this) { file, _ -> delay(2_500); PlayCheck.NoAnswer(file, drive) }
        checks.start(film, listOf(film)) { answers += it }
        advanceTimeBy(PlayChecks.NOTICE_MS + 1)
        assertEquals(film, checks.waiting)
        advanceUntilIdle()
        assertNull(checks.waiting)
        assertEquals(listOf<PlayCheck>(PlayCheck.NoAnswer(film, drive)), answers)
    }

    @Test
    fun aQuickCheckShowsNoNotice() = runTest {
        var answered = false
        val checks = PlayChecks(this) { file, queue -> delay(PlayChecks.NOTICE_MS / 2); PlayCheck.Ready(file, queue) }
        checks.start(local, listOf(local)) { answered = true }
        advanceTimeBy(PlayChecks.NOTICE_MS + 1)
        assertTrue(answered)
        assertNull(checks.waiting)
    }

    /** Auto-next reads this: a video still being checked counts as opened, so the end of the last one can't replace it. */
    @Test
    fun aCheckIsPendingUntilItsAnswer() = runTest {
        val checks = PlayChecks(this) { file, queue -> delay(2_500); PlayCheck.Ready(file, queue) }
        assertFalse(checks.pending)
        checks.start(film, listOf(film)) { assertFalse(checks.pending) }
        assertTrue(checks.pending)
        advanceUntilIdle()
        assertFalse(checks.pending)
    }

    @Test
    fun cancelEndsThePendingCheck() = runTest {
        val checks = PlayChecks(this) { file, queue -> delay(2_500); PlayCheck.Ready(file, queue) }
        checks.start(film, listOf(film)) { }
        checks.cancel()
        assertFalse(checks.pending)
        advanceUntilIdle()
        assertFalse(checks.pending)
    }

    @Test
    fun cancelClosesTheNoticeAndDropsTheAnswer() = runTest {
        val answers = mutableListOf<PlayCheck>()
        val checks = PlayChecks(this) { file, queue -> delay(2_500); PlayCheck.Ready(file, queue) }
        checks.start(film, listOf(film)) { answers += it }
        advanceTimeBy(PlayChecks.NOTICE_MS + 1)
        assertEquals(film, checks.waiting)
        checks.cancel()
        assertNull(checks.waiting)
        advanceUntilIdle()
        assertNull(checks.waiting)
        assertEquals(emptyList(), answers)
    }
}
