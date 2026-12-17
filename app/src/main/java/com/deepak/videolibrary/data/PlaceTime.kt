package com.deepak.videolibrary.data

/** Up to here a row's time ahead of this clock is the other device's clock, not a wrong one: the kit corrects the rest. */
private const val CLOCKS_APART_MS = 10_000L

/**
 * The time of a save or a removal made at [now] (D-125): the device's clock, or 1 ms after the newest of the film's times
 * so far ([rowTimes]) when that one is at most 10 s ahead. The server lets the newest time win, so what was done last here
 * also counts as the last when the other device's clock runs a few seconds ahead.
 */
fun placeTime(now: Long, vararg rowTimes: Long): Long {
    val newest = rowTimes.maxOrNull() ?: return now
    return if (newest - now in 0..CLOCKS_APART_MS) newest + 1 else now
}
