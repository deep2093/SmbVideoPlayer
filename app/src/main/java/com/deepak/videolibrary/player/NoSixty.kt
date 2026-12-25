package com.deepak.videolibrary.player

/**
 * A kind of film that never goes through "60" and plays in regular mode: Dolby Vision, and HDR of every other kind
 * (HDR10, HDR10+ and HLG). Only these two names, so that the name the player shows is always true.
 */
internal enum class NoSixty(val note: String) {
    DOLBY_VISION("Dolby Vision: 60 fps smooth isn't available"),
    HDR("HDR video: 60 fps smooth isn't available");

    companion object {
        /** By what the film's picture track says; null for a film that can go through "60". */
        fun of(dolbyVision: Boolean, hdr: Boolean): NoSixty? = when {
            dolbyVision -> DOLBY_VISION
            hdr -> HDR
            else -> null
        }

        /**
         * Whether a film goes through "60": the choice is on, it is no film of such a [kind], it has no more than 60
         * pictures a second, and the engine has not failed on it.
         */
        fun smooths(sixtyOn: Boolean, kind: NoSixty?, aboveSixty: Boolean, failedOnIt: Boolean): Boolean =
            sixtyOn && kind == null && !aboveSixty && !failedOnIt
    }
}

/**
 * When the note about such a film comes: by itself once for each opened film, while "60" is on and the player is not
 * in the small floating window; and at every tap on "60" in such a film.
 */
internal class NoSixtyNote {
    private var film: String? = null
    private var told = false

    /**
     * A film's picture track is known. The same [film] tells it again after a jump, a turned screen and a change of
     * its size, and gets no second note; another film, or this one opened again after another, does.
     */
    fun atStart(film: String, kind: NoSixty?, sixtyOn: Boolean, floating: Boolean): String? {
        if (film != this.film) { this.film = film; told = false }
        if (kind == null || !sixtyOn || told) return null
        told = true
        return if (floating) null else kind.note
    }

    /** What a tap on "60" does in the film that plays. */
    sealed interface Tap {
        /** The film has not told its picture yet: nothing, for that moment. */
        data object Wait : Tap
        /** A film that can go through "60": the choice is turned over. */
        data object Toggle : Tap
        /** An HDR or Dolby Vision film: only the note, every time; the choice for other films stays. */
        data class Say(val text: String) : Tap
    }

    /** A tap on "60": by the film's [kind], once that is [known] for the film that plays now. */
    fun atTap(kind: NoSixty?, known: Boolean): Tap = when {
        !known -> Tap.Wait
        kind != null -> Tap.Say(kind.note)
        else -> Tap.Toggle
    }
}
