package com.deepak.videolibrary.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.view.Display
import com.skywing.client.skywing.DeviceVideo

/** One HEVC decoder of this device: whether it is a chip's own, and the profiles it takes. */
data class DecoderFact(val hardware: Boolean, val hevcProfiles: Set<Int>)

private val MAIN10 = setOf(CodecProfileLevel.HEVCProfileMain10, CodecProfileLevel.HEVCProfileMain10HDR10, CodecProfileLevel.HEVCProfileMain10HDR10Plus)

/**
 * What the kit asks before it offers a size (D-147). A software decoder doesn't count: it is too slow for a film. Dolby Vision
 * needs a [dolbyDecoder] and a screen for it.
 */
fun deviceVideoOf(decoders: List<DecoderFact>, hdrTypes: Set<Int>, dolbyDecoder: Boolean): DeviceVideo = DeviceVideo(
    hevcMain10 = decoders.any { it.hardware && it.hevcProfiles.any(MAIN10::contains) },
    hdr10 = Display.HdrCapabilities.HDR_TYPE_HDR10 in hdrTypes,
    hlg = Display.HdrCapabilities.HDR_TYPE_HLG in hdrTypes,
    dolbyVision = dolbyDecoder && Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in hdrTypes,
)

/** This device, asked: its HEVC decoders and its own screen. It takes a while the first time, so never on the main thread. */
fun readDeviceVideo(context: Context): DeviceVideo {
    val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .filter { !it.isEncoder && it.supportedTypes.any { type -> type.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) } }
        .map { DecoderFact(it.isHardwareAccelerated, it.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).profileLevels.map { level -> level.profile }.toSet()) }
    val screen = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
    @Suppress("DEPRECATION")
    val hdr = if (Build.VERSION.SDK_INT >= 34) screen?.mode?.supportedHdrTypes else screen?.hdrCapabilities?.supportedHdrTypes
    return deviceVideoOf(decoders, hdr?.toSet().orEmpty(), hasDolbyVisionDecoder())
}
