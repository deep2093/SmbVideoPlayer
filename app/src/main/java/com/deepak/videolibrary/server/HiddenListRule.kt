package com.deepak.videolibrary.server

import com.deepak.videolibrary.data.HiddenItem
import com.deepak.videolibrary.data.HiddenPresence

/**
 * The hides Settings' Hidden list shows (D-134). A library that isn't attached shows them all, as before: Unhide there
 * removes the row for good. An attached library leaves out a file or folder hide whose target it no longer has while
 * the server [covers] the path: the server keeps such a hide for 90 days in case the film comes back (D-117), and Unhide
 * can't reach the server for a film the library can no longer name. A hide outside the server's folders, and every group
 * and match hide, still shows.
 */
fun hiddenListShown(rows: List<HiddenPresence>, attached: Boolean, covers: (String) -> Boolean): List<HiddenItem> =
    rows.filter { row -> !attached || row.present || row.item.kind !in TARGET_KINDS || !covers(row.item.target) }
        .map { it.item }

private val TARGET_KINDS = setOf("FILE", "DIRECTORY")
