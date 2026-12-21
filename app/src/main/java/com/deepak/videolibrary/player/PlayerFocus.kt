package com.deepak.videolibrary.player

import android.media.AudioManager

/**
 * Whether a change of who may make sound pauses the film (owner, 2026-12-21). A call does, and so does another app that
 * starts playing. A short ping doesn't. Nothing here starts the film again: after a call it stays paused until play is
 * pressed. Play during the call plays it, because the players ask for the sound but go on when it is refused.
 */
fun pausesFor(focusChange: Int): Boolean =
    focusChange == AudioManager.AUDIOFOCUS_LOSS || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
