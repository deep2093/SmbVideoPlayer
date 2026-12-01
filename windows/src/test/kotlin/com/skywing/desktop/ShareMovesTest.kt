package com.skywing.desktop

import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * M4 item 5: a share that moved keeps everything filed under its first `\\host\share` (its key); [ShareMoves] says
 * where it lives now (its place). Documentation addresses only; nothing here touches a network.
 */
class ShareMovesTest {
    private val key = """\\192.0.2.250\USB"""
    private val place = """\\198.51.100.5\Media\USB1"""

    @AfterTest
    fun forgetMoves() {
        ShareMoves.use(ShareMoveState())
        ShareHosts.remember("198.51.100.5", "198.51.100.5")
        ShareHosts.register("""\\198.51.100.5\Media""", "")
    }

    private fun moveKeyToPlace() = ShareMoves.use(ShareMoves.moved(key, place, 1L))

    @Test
    fun aKeyPathIsReachedAtItsPlace() {
        moveKeyToPlace()
        assertEquals("""$place\Films\a.mp4""", ShareMoves.placeOf("""$key\Films\a.mp4"""))
    }

    @Test
    fun aPlacePathIsFiledUnderItsKey() {
        moveKeyToPlace()
        assertEquals("""$key\Films\a.mp4""", ShareMoves.keyOf("""\\198.51.100.5\MEDIA\usb1\Films\a.mp4"""))
    }

    @Test
    fun caseAndTrailingSlashStillMatch() {
        ShareMoves.use(ShareMoves.moved("""$key\""", place, 1L))
        assertEquals("""$place\a.mp4""", ShareMoves.placeOf("""\\192.0.2.250\usb\a.mp4"""))
    }

    @Test
    fun onlyWholePartsMatch() {
        moveKeyToPlace()
        assertEquals("""\\192.0.2.250\USB2\a.mp4""", ShareMoves.placeOf("""\\192.0.2.250\USB2\a.mp4"""))
        assertEquals("""\\198.51.100.5\Media\USB10\a.mp4""", ShareMoves.keyOf("""\\198.51.100.5\Media\USB10\a.mp4"""))
    }

    @Test
    fun movingAKeyToItsOwnRootRemovesTheMove() {
        moveKeyToPlace()
        assertTrue(ShareMoves.moved(key, key, 2L).moves.isEmpty())
    }

    @Test
    fun aSecondKeyCannotTakeAPlaceInUse() {
        moveKeyToPlace()
        assertNotNull(ShareMoves.refusal("""\\192.0.2.9\Old""", place))
        assertNull(ShareMoves.refusal("""\\192.0.2.9\Old""", """\\203.0.113.4\X"""))
    }

    @Test
    fun aKeyCannotBeInsideAnotherKeysPlace() {
        moveKeyToPlace()
        assertNotNull(ShareMoves.refusal("""$place\Sub""", """\\203.0.113.4\X"""))
    }

    @Test
    fun movingAKeyAgainToItsOwnPlaceIsAllowed() {
        moveKeyToPlace()
        assertNull(ShareMoves.refusal(key, place))
    }

    @Test
    fun theStoreRoundTrips() {
        val folder = Files.createTempDirectory("skywing-moves-")
        try {
            val store = ShareMoveStore(folder.resolve("share-moves.json"))
            val state = ShareMoveState(listOf(ShareMove(key, place, 42L)), listOf("""\\192.0.2.9\Old""" to """\\203.0.113.4\X"""))
            store.save(state)
            assertEquals(state, store.load())
        } finally {
            folder.toFile().deleteRecursively()
        }
    }

    @Test
    fun aMissingOrBrokenStoreMeansNoMoves() {
        val folder = Files.createTempDirectory("skywing-moves-")
        try {
            val file = folder.resolve("share-moves.json")
            assertEquals(ShareMoveState(), ShareMoveStore(file).load())
            Files.writeString(file, "{")
            assertEquals(ShareMoveState(), ShareMoveStore(file).load())
        } finally {
            folder.toFile().deleteRecursively()
        }
    }

    @Test
    fun otherPlacesAreRecognised() {
        moveKeyToPlace()
        assertTrue(ShareMoves.isOtherPlace(place, """\\203.0.113.4\X"""))
        assertFalse(ShareMoves.isOtherPlace(place, key))
        assertFalse(ShareMoves.isOtherPlace("""\\198.51.100.5\Media""", """\\203.0.113.4\X"""))
    }

    @Test
    fun aMovedShareIsReachedThroughThePlacesOtherAddress() {
        moveKeyToPlace()
        ShareHosts.register("""\\198.51.100.5\Media""", "198.51.100.6")
        ShareHosts.remember("198.51.100.5", "198.51.100.6")
        val reached = ShareHosts.reachable("""$key\Films\a.mp4""")
        assertEquals("""\\198.51.100.6\Media\USB1\Films\a.mp4""", reached)
        assertEquals("""$key\Films\a.mp4""", ShareHosts.canonical(reached))
    }

    @Test
    fun thumbnailsOfAMovedVideoKeepTheirName() {
        moveKeyToPlace()
        assertEquals(ThumbnailStore.keyOf("""$key\Films\a.mp4""", 7L), ThumbnailStore.keyOf("""$place\Films\a.mp4""", 7L))
    }

    @Test
    fun pathsOfAShareThatDidNotMoveAreUnchanged() {
        moveKeyToPlace()
        val other = """\\203.0.113.4\X\a.mp4"""
        assertEquals(other, ShareHosts.reachable(other))
        assertEquals(other, ShareHosts.canonical(other))
    }

    @Test
    fun declinedPairsAreRemembered() {
        ShareMoves.use(ShareMoves.declining(key, place))
        assertTrue(ShareMoves.isDeclined("""\\192.0.2.250\usb\""", place))
        assertFalse(ShareMoves.isDeclined(key, """\\203.0.113.4\X"""))
    }
}
