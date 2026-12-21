package com.deepak.videolibrary.player

import android.media.AudioManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Calls (owner, 2026-12-21: "When call come its pause it automatically", "When call end if i never resume playing it should stay pause"). */
class PlayerFocusTest {
    @Test fun aCallPausesTheFilm() = assertTrue(pausesFor(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT))

    @Test fun anotherAppPlayingPausesIt() = assertTrue(pausesFor(AudioManager.AUDIOFOCUS_LOSS))

    @Test fun aShortPingChangesNothing() = assertFalse(pausesFor(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK))

    @Test fun theEndOfACallStartsNothing() = assertFalse(pausesFor(AudioManager.AUDIOFOCUS_GAIN))
}
