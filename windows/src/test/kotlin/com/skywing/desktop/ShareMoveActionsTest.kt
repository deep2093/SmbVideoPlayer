package com.skywing.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * M4 item 5: Change address, the offer and the join write a move, point the saved share at the new place, carry the
 * copy's history and watched marks over (the newer one kept) and remember a "no". Temporary files and the test JVM's
 * isolated preferences only; documentation addresses.
 */
class ShareMoveActionsTest {
    private val folder = Files.createTempDirectory("skywing-share-moves-")
    private val key = """\\192.0.2.250\USB"""
    private val place = """\\198.51.100.5\Media"""
    private val oldName = "Test old share"
    private val copyName = "Test copy share"
    private val copySourceId = "SMB:" + copyName.lowercase()
    private val mediaName = "Test media share"
    private val other = ShareMove("""\\192.0.2.9\Other""", """\\203.0.113.7\Other""", 1L)

    private val moveStore = ShareMoveStore(folder.resolve("share-moves.json"))
    private val index = WindowsMediaIndex(folder.resolve("media-index.bin"))
    private val history = WindowsPlaybackHistoryStore(folder.resolve("history.json"), legacy = { null })
    private val watched = WindowsWatchedStore(folder.resolve("watched.json"))
    private val profiles = WindowsShareProfileStore()
    private val actions = ShareMoveActions(moveStore, index, history, watched, profiles, now = { 7L })

    @AfterTest
    fun cleanUp() {
        listOf(oldName, copyName, mediaName).forEach { profiles.delete(it) }
        ShareMoves.use(ShareMoveState())
        listOf(key, place, """\\192.0.2.250\Media""").forEach { ShareHosts.register(it, "") }
        folder.toFile().deleteRecursively()
    }

    private fun profile(name: String) = profiles.load().firstOrNull { it.name == name }

    private fun writeHistory(vararg records: Triple<String, Double, Long>) {
        val list = records.joinToString(",") { (path, position, updated) ->
            """{"path":${json(path)},"position":$position,"duration":1000.0,"updated":$updated}"""
        }
        Files.writeString(folder.resolve("history.json"), """{"version":1,"records":[$list]}""")
    }

    private fun json(text: String) = com.google.gson.JsonPrimitive(text).toString()

    @Test
    fun moveWritesTheMoveAndPointsTheSavedShareAtThePlace() {
        profiles.save(WindowsShareProfile(oldName, key, ""))
        assertNull(actions.move(key, place, oldName))
        assertEquals(listOf(ShareMove(key, place, 7L)), moveStore.load().moves)
        assertEquals(place, ShareMoves.moveOf(key)?.place)
        assertEquals(place, profile(oldName)?.primaryAddress)
    }

    @Test
    fun aNewServerEmptiesOtherAddresses() {
        profiles.save(WindowsShareProfile(oldName, key, "192.0.2.249"))
        assertNull(actions.move(key, place, oldName))
        assertEquals("", profile(oldName)?.alternateAddress)
    }

    @Test
    fun theSameServerKeepsThem() {
        profiles.save(WindowsShareProfile(oldName, key, "192.0.2.249"))
        assertNull(actions.move(key, """\\192.0.2.250\Media""", oldName))
        assertEquals("192.0.2.249", profile(oldName)?.alternateAddress)
    }

    @Test
    fun aMoveCreatesASavedShareWhenThereIsNone() {
        assertNull(actions.move(key, place, oldName))
        assertEquals(WindowsShareProfile(oldName, place, ""), profile(oldName))
    }

    @Test
    fun aRefusedMoveWritesNothing() {
        val taken = ShareMoves.moved("""\\192.0.2.9\Other""", place, 1L)
        moveStore.save(taken)
        ShareMoves.use(taken)
        assertNotNull(actions.move(key, place, oldName))
        assertEquals(taken.moves, moveStore.load().moves)
        assertNull(profile(oldName))
    }

    @Test
    fun joinCarriesOverHistoryKeepingTheNewer() {
        writeHistory(Triple("""$key\a.mp4""", 10.0, 100L), Triple("""$place\a.mp4""", 20.0, 200L), Triple("""$place\b.mp4""", 30.0, 150L))
        assertNull(actions.join(key, oldName, place, copySourceId))
        val records = history.load().associateBy { it.path.lowercase() }
        assertEquals(setOf("""$key\a.mp4""".lowercase(), """$key\b.mp4""".lowercase()), records.keys)
        assertEquals(200L, records.getValue("""$key\a.mp4""".lowercase()).updated)
        assertEquals(20.0, records.getValue("""$key\a.mp4""".lowercase()).position)
    }

    @Test
    fun joinCarriesOverWatchedMarks() {
        Files.writeString(folder.resolve("watched.json"), """{"version":1,"watched":[{"path":${json("""$place\c.mp4""".lowercase())},"at":5}]}""")
        assertNull(actions.join(key, oldName, place, copySourceId))
        assertEquals(setOf("""$key\c.mp4""".lowercase()), watched.load())
    }

    @Test
    fun joinDropsTheCopysEntriesAndSavedShare() {
        index.replaceSource(copySourceId, "SMB", copyName, listOf(FoundVideo(File("""$place\a.mp4"""), 1, 1)))
        profiles.save(WindowsShareProfile(oldName, key, ""))
        profiles.save(WindowsShareProfile(copyName, place, ""))
        assertNull(actions.join(key, oldName, place, copySourceId))
        assertTrue(index.load().none { it.sourceId == copySourceId })
        assertNull(profile(copyName))
        assertEquals(place, profile(oldName)?.primaryAddress)
    }

    @Test
    fun aJoinStoppedAfterTheMoveFinishesWhenRunAgain() {
        index.replaceSource(copySourceId, "SMB", copyName, listOf(FoundVideo(File("""$place\a.mp4"""), 1, 1)))
        writeHistory(Triple("""$place\a.mp4""", 20.0, 200L))
        assertNull(actions.move(key, place, oldName))
        assertNull(actions.join(key, oldName, place, copySourceId))
        assertEquals(listOf("""$key\a.mp4""".lowercase()), history.load().map { it.path.lowercase() })
        assertTrue(index.load().none { it.sourceId == copySourceId })
        assertEquals(listOf(ShareMove(key, place, 7L)), moveStore.load().moves)
    }

    /** Review I3: a share moved onto a server another saved share is on takes that server's other addresses. */
    @Test
    fun aMoveOntoAServerWithOtherAddressesKeepsThem() {
        profiles.save(WindowsShareProfile(mediaName, place, "198.51.100.6"))
        profiles.save(WindowsShareProfile(oldName, key, "192.0.2.249"))
        assertNull(actions.move(key, """$place\USB1""", oldName))
        assertEquals("198.51.100.6", profile(oldName)?.alternateAddress)
    }

    /** Review I2: moves the session couldn't read at start (an empty ShareMoves) are never written over. */
    @Test
    fun aMoveKeepsMovesItCouldNotReadAtStart() {
        moveStore.save(ShareMoveState(moves = listOf(other)))
        assertNull(actions.move(key, place, oldName))
        assertEquals(setOf(other, ShareMove(key, place, 7L)), moveStore.load().moves.toSet())
        assertEquals(other.place, ShareMoves.moveOf(other.key)?.place)
    }

    @Test
    fun aDeclineKeepsMovesItCouldNotReadAtStart() {
        moveStore.save(ShareMoveState(moves = listOf(other)))
        actions.decline(key, place)
        assertEquals(listOf(other), moveStore.load().moves)
    }

    /** Review M1: a "no" that can't be written holds until SkyWing closes, and nothing is thrown at the dialog. */
    @Test
    fun aDeclineThatCannotBeWrittenStillHolds() {
        moveStore.save(ShareMoveState())
        val file = folder.resolve("share-moves.json").toFile()
        file.setReadOnly()
        try {
            actions.decline(key, place)
            assertTrue(ShareMoves.isDeclined(key, place))
        } finally {
            file.setWritable(true)
        }
    }

    /** Review I6: a join whose history can't be read stops before the copy is removed, so opening it again finishes. */
    @Test
    fun aJoinWhoseHistoryCannotBeReadKeepsTheCopy() {
        index.replaceSource(copySourceId, "SMB", copyName, listOf(FoundVideo(File("""$place\a.mp4"""), 1, 1)))
        profiles.save(WindowsShareProfile(copyName, place, ""))
        Files.createDirectories(folder.resolve("history.json"))
        assertNotNull(actions.join(key, oldName, place, copySourceId))
        assertTrue(index.load().any { it.sourceId == copySourceId })
        assertNotNull(profile(copyName))
    }

    @Test
    fun declineIsRemembered() {
        actions.decline(key, place)
        assertTrue(ShareMoves.isDeclined(key, place))
        ShareMoves.use(ShareMoveState())
        assertTrue(key to place in moveStore.load().declined)
    }
}
