package com.deepak.videolibrary.data

import androidx.room.Embedded

/** A hide and whether the library still has its file or folder (D-134); group and match hides always count as present. */
data class HiddenPresence(
    @Embedded val item: HiddenItem,
    val present: Boolean,
)
