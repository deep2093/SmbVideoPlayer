package com.deepak.videolibrary.player

import android.media.MediaCodecList
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.NalUnitUtil

private val CODECS = Regex("(?:dvhe|dvh1|dvav|dva1|dav1)\\.(\\d+).*")

/** The profile in Media3's codecs text ("dvhe.07.06" is 7); null for other formats. */
@OptIn(UnstableApi::class)
fun dolbyVisionProfile(format: Format): Int? {
    if (format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION) return null
    return format.codecs?.let(CODECS::matchEntire)?.groupValues?.get(1)?.toIntOrNull()
}

/**
 * The ordinary HEVC picture inside a profile 7 [format], for a device that can't play it as Dolby Vision; else null. Media3
 * finds the one inside profile 8 by itself, and gives up on profile 7. The film's second layer and Dolby Vision's data stay
 * in the stream; a decoder for HEVC skips them.
 */
@OptIn(UnstableApi::class)
fun hevcInside(format: Format): Format? {
    if (dolbyVisionProfile(format) != 7) return null
    return withBaseColours(format).buildUpon().setSampleMimeType(MimeTypes.VIDEO_H265).setCodecs(null).build()
}

/**
 * [format] with its base picture's colours when the container names none: from the stream's own header, else the profile's
 * usual ones. Without them the picture can reach the screen as plain SDR and look washed out. Profile 8 alone doesn't tell:
 * 8.4 is an HLG picture, 8.2 an SDR one. Profile 4's is SDR and needs no tag; profile 5 has no such picture. Profile 10 is AV1,
 * whose header isn't read here.
 */
@OptIn(UnstableApi::class)
fun withBaseColours(format: Format): Format {
    val profile = dolbyVisionProfile(format) ?: return format
    val named = format.colorInfo
    if (named != null && named.colorTransfer != Format.NO_VALUE) return format
    val base = when (profile) {
        7, 8 -> coloursOf(format) ?: HDR10
        10 -> HDR10
        else -> return format
    }
    val colours = (named?.buildUpon() ?: ColorInfo.Builder())
        .setColorSpace(base.colorSpace).setColorRange(base.colorRange).setColorTransfer(base.colorTransfer).build()
    return format.buildUpon().setColorInfo(colours).build()
}

/** Whether this device has a decoder for Dolby Vision, of whatever profile. */
fun hasDolbyVisionDecoder(): Boolean = runCatching {
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .any { !it.isEncoder && it.supportedTypes.any { type -> type.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true) } }
}.getOrDefault(false)

@OptIn(UnstableApi::class)
private val HDR10: ColorInfo = ColorInfo.Builder()
    .setColorSpace(C.COLOR_SPACE_BT2020).setColorRange(C.COLOR_RANGE_LIMITED).setColorTransfer(C.COLOR_TRANSFER_ST2084).build()

/** The colours in an HEVC stream's own header (its sequence parameter set); null when it names none or can't be read. */
@OptIn(UnstableApi::class)
private fun coloursOf(format: Format): ColorInfo? = runCatching {
    format.initializationData.firstNotNullOfOrNull { data ->
        val starts = (0..data.size - 4).filter { data[it] == 0.toByte() && data[it + 1] == 0.toByte() && data[it + 2] == 1.toByte() }.map { it + 3 }
        val at = starts.firstOrNull { NalUnitUtil.getH265NalUnitType(data, it - 3) == NalUnitUtil.H265_NAL_UNIT_TYPE_SPS } ?: return@firstNotNullOfOrNull null
        val end = starts.firstOrNull { it > at }?.let { it - 3 } ?: data.size
        val header = NalUnitUtil.parseH265SpsNalUnit(data, at, end, null)
        if (header.colorTransfer == Format.NO_VALUE) return@firstNotNullOfOrNull null
        ColorInfo.Builder().setColorSpace(header.colorSpace).setColorRange(header.colorRange).setColorTransfer(header.colorTransfer).build()
    }
}.getOrNull()
