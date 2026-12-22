package com.deepak.videolibrary.player

import android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain
import android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
import android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
import android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus
import android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION
import android.view.Display.HdrCapabilities.HDR_TYPE_HDR10
import android.view.Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS
import android.view.Display.HdrCapabilities.HDR_TYPE_HLG
import com.skywing.client.skywing.DeviceVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What this device can show, which decides the sizes it is offered (Phase 5B, D-147). */
class DeviceVideoFactsTest {
    private fun main10(vararg decoders: DecoderFact) = deviceVideoOf(decoders.toList(), emptySet(), dolbyDecoder = false).hevcMain10

    @Test fun aHardwareMain10DecoderCounts() = assertTrue(main10(DecoderFact(hardware = true, setOf(HEVCProfileMain, HEVCProfileMain10))))

    @Test fun aSoftwareDecoderDoesNot() = assertFalse(main10(DecoderFact(hardware = false, setOf(HEVCProfileMain10))))

    @Test fun anHdr10ProfileMeansMain10Too() {
        assertTrue(main10(DecoderFact(hardware = true, setOf(HEVCProfileMain10HDR10))))
        assertTrue(main10(DecoderFact(hardware = true, setOf(HEVCProfileMain10HDR10Plus))))
    }

    @Test fun mainProfileAloneIsNotEnough() = assertFalse(main10(DecoderFact(hardware = true, setOf(HEVCProfileMain))))

    @Test fun hdr10AndHlgComeFromTheScreen() {
        assertEquals(DeviceVideo(hevcMain10 = false, hdr10 = true, hlg = false), deviceVideoOf(emptyList(), setOf(HDR_TYPE_HDR10), dolbyDecoder = false))
        assertEquals(DeviceVideo(hevcMain10 = false, hdr10 = false, hlg = true), deviceVideoOf(emptyList(), setOf(HDR_TYPE_HLG), dolbyDecoder = false))
    }

    @Test fun hdr10PlusAloneIsNotHdr10() =
        assertEquals(DeviceVideo(false, false, false), deviceVideoOf(emptyList(), setOf(HDR_TYPE_HDR10_PLUS, HDR_TYPE_DOLBY_VISION), dolbyDecoder = false))

    /** A screen that takes it without a decoder shows nothing, and a decoder alone shows it on no screen of its own. */
    @Test fun dolbyVisionNeedsDecoderAndScreen() {
        fun dolby(decoder: Boolean, vararg types: Int) = deviceVideoOf(emptyList(), types.toSet(), dolbyDecoder = decoder).dolbyVision
        assertTrue(dolby(true, HDR_TYPE_DOLBY_VISION))
        assertFalse(dolby(false, HDR_TYPE_DOLBY_VISION))
        assertFalse(dolby(true, HDR_TYPE_HDR10))
    }

    @Test fun nothingGivesNothing() = assertEquals(DeviceVideo(false, false, false), deviceVideoOf(emptyList(), emptySet(), dolbyDecoder = false))
}
