package com.deepak.videolibrary.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi

/**
 * The colours a film is handed to Media3's picture effects with. Media3 takes a film that is not HDR only with the
 * ordinary SDR curve, and refuses the effects for one whose file names another (gamma 2.2, sRGB, the linear curve, or
 * a number it has no name for). Such a film is handed over with the ordinary curve, so that it goes through the
 * smoothing like every other film; its colour space and range stay its own. An HDR curve is never touched.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal object EffectColours {
    /**
     * The curve to hand a film over with, by what its file says ([space], [range], [transfer], in Media3's numbers).
     * The same number back means: as it is. Colours with a part missing are left alone too, since Media3 takes the
     * ordinary ones by itself then.
     */
    fun transferFor(space: Int, range: Int, transfer: Int): Int = when {
        transfer == C.COLOR_TRANSFER_ST2084 || transfer == C.COLOR_TRANSFER_HLG -> transfer
        space == Format.NO_VALUE || range == Format.NO_VALUE || transfer == Format.NO_VALUE -> transfer
        else -> C.COLOR_TRANSFER_SDR
    }
}
