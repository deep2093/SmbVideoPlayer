package com.skywing.desktop

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * M4 item 5: what opening or adding a share leads to: the offer of a new place, the join of a copy, finishing a join
 * stopped part-way, and the refusals (an old key, a same-named share elsewhere). Documentation addresses; the
 * listings are fakes.
 */
class ShareOffersTest {
    private val key = """\\192.0.2.250\USB"""
    private val place = """\\198.51.100.5\Media"""
    private val date = 1_650_000_000_000L

    @AfterTest
    fun cleanUp() {
        ShareMoves.use(ShareMoveState())
    }

    private fun share(root: String, name: String, count: Int = 5) =
        (1..count).map { WindowsMediaEntry("""$root\Films\$it.mp4""", "SMB:" + name.lowercase(), "SMB", name, 100L + it, date) }

    /** Lists [entries] of the share at [from] as if they were at [at]. */
    private fun lister(entries: List<WindowsMediaEntry>, from: String, at: String): (String) -> List<Listed>? {
        val folders = entries.groupBy({ (at + it.path.substring(from.length)).substringBeforeLast('\\').lowercase() }) {
            Listed(it.path.substringAfterLast('\\'), it.size, it.modified)
        }
        return { folder -> folders[folder.lowercase()].orEmpty() }
    }

    private val noListing: (String) -> List<Listed>? = { error("nothing should be listed") }

    @Test
    fun anOldKeyIsRefused() {
        val old = share(key, "Old USB")
        assertNull(ShareOffers.refusal(key, old))
        ShareMoves.use(ShareMoves.moved(key, place, 1L))
        assertEquals("""$key is where Old USB used to be; it now lives at $place.""", ShareOffers.refusal(key, old))
        assertNull(ShareOffers.refusal(place, old))
    }

    @Test
    fun anUnknownShareThatMatchesIsOffered() {
        val old = share(key, "Old USB")
        assertEquals(OpenedShare.Offer(key, "Old USB", MatchResult(5, 5)), ShareOffers.opened(place, old, lister(old, key, place)))
    }

    @Test
    fun anUnknownShareThatDoesNotMatchIsLeftAlone() {
        val old = share(key, "Old USB")
        assertEquals(OpenedShare.Nothing, ShareOffers.opened(place, old) { emptyList() })
    }

    @Test
    fun aDeclinedPairIsNotOfferedAgain() {
        val old = share(key, "Old USB")
        ShareMoves.use(ShareMoves.declining(key, place))
        assertEquals(OpenedShare.Nothing, ShareOffers.opened(place, old, lister(old, key, place)))
    }

    @Test
    fun aCopyThatMatchesAnOldShareIsOfferedAJoin() {
        val old = share(key, "Old USB")
        val copy = share(place, "New USB")
        assertEquals(
            OpenedShare.Join(key, "Old USB", "SMB:new usb", "New USB", MatchResult(5, 5)),
            ShareOffers.opened(place, old + copy, lister(old, key, place)),
        )
    }

    @Test
    fun aHalfJoinedCopyIsFinished() {
        val old = share(key, "Old USB")
        val copy = share(place, "New USB")
        ShareMoves.use(ShareMoves.moved(key, place, 1L))
        assertEquals(OpenedShare.FinishJoin(key, "Old USB", "SMB:new usb"), ShareOffers.opened(place, old + copy, noListing))
    }

    @Test
    fun aPlaceIsLeftAlone() {
        val old = share(key, "Old USB")
        ShareMoves.use(ShareMoves.moved(key, place, 1L))
        assertEquals(OpenedShare.Nothing, ShareOffers.opened(place, old, noListing))
    }

    @Test
    fun addingASameNameShareElsewhereIsRefused() {
        val old = share(key, "Films")
        assertEquals(
            OpenedShare.Refuse("A share named Films is already in the library at $key. Use another name, or Change address if it's the same drive."),
            ShareOffers.beforeAdd(place, "Films", old) { emptyList() },
        )
    }

    @Test
    fun addingAMatchingShareOffersInstead() {
        val old = share(key, "Old USB")
        assertEquals(OpenedShare.Offer(key, "Old USB", MatchResult(5, 5)), ShareOffers.beforeAdd(place, "Media", old, lister(old, key, place)))
    }

    @Test
    fun addingAMovedSharesPlaceUnderAnotherNameIsRefused() {
        val old = share(key, "Old USB")
        ShareMoves.use(ShareMoves.moved(key, place, 1L))
        assertEquals(OpenedShare.Refuse("""$place is already in the library as Old USB."""), ShareOffers.beforeAdd(place, "Media", old, noListing))
        assertEquals(OpenedShare.Nothing, ShareOffers.beforeAdd(place, "Old USB", old, noListing))
    }

    @Test
    fun aCheckCountsTheSampleFoundThere() {
        val old = share(key, "Old USB")
        assertEquals(PlaceCheck("5 of 5 sample videos found there.", reached = true, clears = true), ShareOffers.placeCheck("Old USB", key, place, old, lister(old, key, place)))
    }

    @Test
    fun aCheckWithNoneFoundSaysSo() {
        val old = share(key, "Old USB")
        assertEquals(PlaceCheck("None of Old USB's videos were found there.", reached = true, clears = false), ShareOffers.placeCheck("Old USB", key, place, old) { emptyList() })
    }

    @Test
    fun aShareWithTooFewVideosIsNotCompared() {
        val old = share(key, "Old USB", count = 2)
        assertEquals(PlaceCheck("Old USB has too few videos to compare.", reached = true, clears = false), ShareOffers.placeCheck("Old USB", key, place, old, noListing))
    }

    /** Review I7: Check says when Save would join another library share, before the owner saves. */
    @Test
    fun aCheckAtAnotherLibraryShareSaysSaveJoinsThem() {
        val old = share(key, "Old USB")
        val copy = share(place, "New USB")
        assertEquals("New USB", ShareOffers.placeCheck("Old USB", key, place, old + copy, lister(old, key, place)).joins)
        assertNull(ShareOffers.placeCheck("Old USB", key, place, old, lister(old, key, place)).joins)
        assertEquals("SMB:new usb" to "New USB", ShareOffers.copyAt(place, key, old + copy))
    }

    /** Review M7: Update library on a share opened at one of its own folders isn't refused as a same-named share. */
    @Test
    fun updatingAShareOpenedAtAFolderOfItIsNotRefused() {
        val films = share(key, "Films")
        assertEquals(OpenedShare.Nothing, ShareOffers.beforeAdd("""$key\Films""", "Films", films) { emptyList() })
    }

    @Test
    fun aShareWithTheSameShareNameIsTriedFirst() {
        val others = (1..6).flatMap { share("""\\192.0.2.${it + 10}\Disk$it""", "Disk $it") }
        val usb = share(key, "Old USB", count = 3)
        val asked = mutableListOf<String>()
        val opened = """\\198.51.100.5\USB"""
        val list = lister(usb, key, opened)
        val result = ShareOffers.opened(opened, others + usb) { folder -> asked += folder; list(folder) }
        assertEquals(OpenedShare.Offer(key, "Old USB", MatchResult(3, 3)), result)
        assertEquals(5, asked.size)
    }
}
