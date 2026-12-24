package com.deepak.videolibrary.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.EbmlProcessor
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.DefaultSubtitleParserFactory

// What Matroska calls the parts of a file's index and of its tracks.
private const val TRACK_ENTRY = 0xAE
private const val VIDEO = 1
private const val CUES = 0x1C53BB6B
private const val CUE_POINT = 0xBB
private const val CUE_TIME = 0xB3
private const val CUE_TRACK_POSITIONS = 0xB7
private const val CUE_TRACK = 0xF7
private const val CUE_CLUSTER_POSITION = 0xF1

/** Every film's own file, from the server, the drive or the phone: where its index leads to, a picture begins (D-211). */
@OptIn(UnstableApi::class)
internal fun filmFileFactory(data: DataSource.Factory): ProgressiveMediaSource.Factory {
    val usual = DefaultExtractorsFactory()
    return ProgressiveMediaSource.Factory(data, object : ExtractorsFactory {
        override fun createExtractors() = usual.createExtractors().withPictureIndex()
        override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>) = usual.createExtractors(uri, responseHeaders).withPictureIndex()
    })
}

@OptIn(UnstableApi::class)
private fun Array<Extractor>.withPictureIndex(): Array<Extractor> = map { if (it is MatroskaExtractor) PictureIndexExtractor() else it }.toTypedArray()

/**
 * An MKV file's index may have an entry for every subtitle, and Media3 (1.6.1) takes each for a place where a picture begins. After
 * a jump there, an opening or a cut of Auto's, one picture from seconds ahead stood until the film had come to it. This reader tells
 * Media3 only the entries of the film's picture; all of them when there is none, or when the index comes before the tracks.
 */
@OptIn(UnstableApi::class)
private class PictureIndexExtractor : MatroskaExtractor(DefaultSubtitleParserFactory()) {
    private class Entry(val time: Long, val track: Long, val position: Long)

    private var picture: Long? = null
    private val index = ArrayList<Entry>()
    private var time = 0L
    private var track = 0L
    private var position: Long? = null

    override fun getElementType(id: Int) = if (id == CUE_TRACK) EbmlProcessor.ELEMENT_TYPE_UNSIGNED_INT else super.getElementType(id)

    override fun startMasterElement(id: Int, contentPosition: Long, contentSize: Long) {
        if (id == CUES) index.clear()
        if (id == CUE_TRACK_POSITIONS) {
            track = 0
            position = null
        }
        super.startMasterElement(id, contentPosition, contentSize)
    }

    override fun integerElement(id: Int, value: Long) {
        when (id) {
            CUE_TIME -> time = value
            CUE_TRACK -> track = value
            CUE_CLUSTER_POSITION -> position = value
            else -> super.integerElement(id, value)
        }
    }

    override fun endMasterElement(id: Int) {
        if (id == TRACK_ENTRY) getCurrentTrack(id).let { if (it.type == VIDEO && picture == null) picture = it.number.toLong() }
        if (id == CUE_TRACK_POSITIONS) position?.let { index += Entry(time, track, it) }
        if (id == CUES) {
            for (entry in index.filter { it.track == picture }.ifEmpty { index }.distinctBy { it.time }) {
                super.startMasterElement(CUE_POINT, 0, 0)
                super.integerElement(CUE_TIME, entry.time)
                super.integerElement(CUE_CLUSTER_POSITION, entry.position)
            }
            index.clear()
        }
        super.endMasterElement(id)
    }
}
