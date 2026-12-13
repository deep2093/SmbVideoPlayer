package com.deepak.videolibrary.server

import com.skywing.api.SpriteIndex

/** One still in the server's sheets: which sheet, and its place in it (Phase 3B, D-108). */
data class StillSpot(val sheet: Int, val left: Int, val top: Int, val width: Int, val height: Int)

/** The still for [positionMs]: one every `intervalMs`, the last one past the end; null when there are none. */
fun stillSpot(index: SpriteIndex, positionMs: Long): StillSpot? {
    if (index.count <= 0 || index.intervalMs <= 0 || index.columns <= 0 || index.rows <= 0) return null
    val i = minOf(index.count - 1L, positionMs.coerceAtLeast(0) / index.intervalMs).toInt()
    val perSheet = index.columns * index.rows
    val j = i % perSheet
    return StillSpot(i / perSheet, (j % index.columns) * index.width, (j / index.columns) * index.height, index.width, index.height)
}
