package com.skywing.desktop

import com.skywing.desktop.network.DriveFinder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Find drives (design 5.2): port 445 on the PC's own /24, only when pressed. Documentation addresses only. */
@OptIn(ExperimentalCoroutinesApi::class)
class DriveFinderTest {
    @Test
    fun aBigNetworkIsProbedAsItsOwn24Only() {
        val candidates = DriveFinder.candidates("192.0.2.77", 16)
        assertEquals(253, candidates.size)
        assertTrue(candidates.all { it.startsWith("192.0.2.") }, "only the PC's own /24")
        assertTrue("192.0.2.77" !in candidates, "never the PC itself")
        assertEquals("192.0.2.1", candidates.first())
        assertEquals("192.0.2.254", candidates.last())
    }

    @Test
    fun aSmallNetworkStillProbesItsWhole24AndABadAddressNothing() {
        assertEquals(253, DriveFinder.candidates("198.51.100.9", 28).size)
        assertEquals(emptyList(), DriveFinder.candidates("not an address", 24))
        assertEquals(emptyList(), DriveFinder.candidates("192.0.2.300", 24))
    }

    @Test
    fun findListsWhatAnswersInOrder() = runTest {
        val candidates = DriveFinder.candidates("192.0.2.77", 24)
        val drives = setOf("192.0.2.250", "192.0.2.5", "192.0.2.249")
        // The later an address, the sooner it answers, so the answers arrive out of order.
        val found = DriveFinder.find(candidates) { address ->
            delay(250L - address.substringAfterLast('.').toLong())
            address in drives
        }
        assertEquals(listOf("192.0.2.5", "192.0.2.249", "192.0.2.250"), found)
    }

    @Test
    fun findProbes32AtATimeAndGivesEachProbe300Ms() = runTest {
        var running = 0
        var most = 0
        val found = DriveFinder.find(DriveFinder.candidates("192.0.2.77", 24)) { address ->
            running++
            most = maxOf(most, running)
            try {
                // .10 answers just in time; .20 answers too late to count.
                delay(if (address == "192.0.2.20") 400 else 290)
                address == "192.0.2.10" || address == "192.0.2.20"
            } finally {
                running--
            }
        }
        assertEquals(32, most)
        assertEquals(listOf("192.0.2.10"), found)
        // 253 addresses, 32 at a time: 8 rounds of at most 300 ms.
        assertTrue(currentTime <= 8 * 300, "took $currentTime ms")
    }
}
