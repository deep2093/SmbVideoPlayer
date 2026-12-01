package com.skywing.desktop

import com.skywing.desktop.artwork.LookupTiming
import com.skywing.desktop.artwork.PORTRAIT_LOOKUP_MARK
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Small batch (owner, 2026-12-01: "Check why internet portrait takes too long on window app but on android it didn't
 * take that long"). Both apps look up one name at a time with a 1.2 s pause, so each step is measured before anything
 * changes: one perf-log line per name, with times and sizes only.
 */
class PortraitLookupTimingTest {
    @Test fun oneLookupIsLoggedAsTimesAndSizesOnly() {
        val timing = LookupTiming().apply {
            searchMs = 420
            downloadMs = 310
            bytes = 2_400_000
            decodeMs = 55
            saveMs = 90
        }
        assertEquals(
            "1000\tmark\tportrait lookup\tsearch_ms=420\tdownload_ms=310\tkb=2343\tdecode_ms=55\tsave_ms=90\tpause_ms=1200",
            perfMarkLine(1000, PORTRAIT_LOOKUP_MARK, timing.values(pauseMs = 1200).toMap()),
        )
    }

    @Test fun aNameAlreadySearchedCostsNoSearchAndNoPause() {
        assertEquals(
            listOf("search_ms" to 0L, "download_ms" to 0L, "kB" to 0L, "decode_ms" to 0L, "save_ms" to 0L, "pause_ms" to 0L),
            LookupTiming().values(pauseMs = 0).toList(),
        )
    }
}
