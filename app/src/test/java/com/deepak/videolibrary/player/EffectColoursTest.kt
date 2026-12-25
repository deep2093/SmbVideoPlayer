package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The colours a film is handed to Media3's picture effects with. Media3 1.6.1 takes a film that is not HDR only with
 * the ordinary SDR curve; a file can also name gamma 2.2 or sRGB. Such a film goes through the smoothing as an
 * ordinary one. An HDR film is never made ordinary.
 */
class EffectColoursTest {
    private companion object {
        const val NONE = -1
        const val LINEAR = 1
        const val SRGB = 2
        const val SDR = 3
        const val ST2084 = 6
        const val HLG = 7
        const val GAMMA_2_2 = 10
        val SPACES = listOf(NONE, 1 /* BT.709 */, 2 /* BT.601 */, 6 /* BT.2020 */, 99)
        val RANGES = listOf(NONE, 1 /* full */, 2 /* limited */, 99)
        /** Every curve a film that is not HDR can come with: the ones Media3 names, none, and numbers it has no name for. */
        val PLAIN = listOf(NONE, LINEAR, SRGB, SDR, GAMMA_2_2, 4, 5, 8, 99)
    }

    /**
     * What Media3 1.6.1's effects take of a film that is not HDR, as its own classes have it: colours with a part
     * missing are replaced by the ordinary ones (PlaybackVideoGraphWrapper.getAdjustedInputColorInfo); the linear curve
     * is refused (DefaultVideoFrameProcessor.checkColors); and what goes in comes out, which must be the SDR curve
     * (DefaultShaderProgram.createWithSampler).
     */
    private fun media3Takes(space: Int, range: Int, transfer: Int): Boolean =
        space == NONE || range == NONE || transfer == NONE || transfer == SDR

    @Test fun theOrdinaryCurveStaysAsItIs() =
        assertEquals(SDR, EffectColours.transferFor(space = 1, range = 2, transfer = SDR))

    @Test fun gammaTwoPointTwoIsHandedOverAsOrdinary() =
        assertEquals(SDR, EffectColours.transferFor(space = 1, range = 2, transfer = GAMMA_2_2))

    @Test fun sRgbIsHandedOverAsOrdinary() =
        assertEquals(SDR, EffectColours.transferFor(space = 1, range = 2, transfer = SRGB))

    @Test fun theLinearCurveIsHandedOverAsOrdinary() =
        assertEquals(SDR, EffectColours.transferFor(space = 1, range = 2, transfer = LINEAR))

    @Test fun aNumberMedia3HasNoNameForIsHandedOverAsOrdinary() {
        for (transfer in listOf(4, 5, 8, 99)) assertEquals("$transfer", SDR, EffectColours.transferFor(space = 1, range = 2, transfer = transfer))
    }

    /** Media3 takes the ordinary colours by itself when a file names none, or not all three parts. */
    @Test fun coloursWithAPartMissingAreLeftToMedia3() {
        assertEquals(NONE, EffectColours.transferFor(space = 1, range = 2, transfer = NONE))
        assertEquals(GAMMA_2_2, EffectColours.transferFor(space = NONE, range = 2, transfer = GAMMA_2_2))
        assertEquals(SRGB, EffectColours.transferFor(space = 1, range = NONE, transfer = SRGB))
    }

    @Test fun anHdrCurveIsNeverMadeOrdinary() {
        for (transfer in listOf(ST2084, HLG)) for (space in SPACES) for (range in RANGES) {
            assertEquals("space $space range $range", transfer, EffectColours.transferFor(space, range, transfer))
        }
    }

    /** Whatever a file that is not HDR says about its colours: BT.601, BT.2020 without HDR, full range, none named. */
    @Test fun whateverAFilmThatIsNotHdrNamesMedia3TakesWhatIsHandedOver() {
        var changed = 0
        for (space in SPACES) for (range in RANGES) for (transfer in PLAIN) {
            val handed = EffectColours.transferFor(space, range, transfer)
            assertTrue("space $space range $range transfer $transfer handed over as $handed", media3Takes(space, range, handed))
            assertTrue("an HDR curve was made up for $transfer", handed != ST2084 && handed != HLG)
            if (handed != transfer) changed++
        }
        assertTrue("nothing was ever changed", changed > 0)
    }

    /** Only the curve is touched; the film's colour space and range are its own. */
    @Test fun aFilmThatMedia3TakesAsItIsIsNotTouched() {
        for (space in SPACES) for (range in RANGES) assertEquals(SDR, EffectColours.transferFor(space, range, SDR))
    }
}
