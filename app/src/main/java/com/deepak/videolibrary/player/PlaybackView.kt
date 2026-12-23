package com.deepak.videolibrary.player

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.accessibility.CaptioningManager
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.deepak.videolibrary.R

/**
 * The view the main player shows its films and their subtitles in. Subtitles are white words with a thin dark edge, so that they
 * can be read on a bright picture too, and nothing behind them (D-179). What the film's file asks for itself stays as it is.
 */
@OptIn(UnstableApi::class)
fun playbackView(context: Context): PlayerView {
    val view = LayoutInflater.from(context).inflate(R.layout.playback_view_hdr, null) as PlayerView
    // With captions switched on in Android's own settings the view has the look that is set up there, and keeps it.
    if (context.getSystemService(CaptioningManager::class.java)?.isEnabled != true) {
        view.subtitleView?.setStyle(
            CaptionStyleCompat(Color.WHITE, Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null),
        )
    }
    return view
}
