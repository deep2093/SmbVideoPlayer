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

        /**
         * Whether a film steps aside because its file names about 60 pictures a second or more. Only by the rate of
         * its OWN picture track ([ownRate]); null while a report shows none of this film, and nothing is concluded
         * then: when the player moves on in a list it still holds the picture format of the film before.
         */
        fun alreadySmooth(ownRate: Float?): Boolean = ownRate != null && ownRate >= SmoothingBeat.SMOOTH_ALREADY

        /** Said at a tap on "60" in a film that stepped aside because it has about 60 pictures a second or more. */
        const val ALREADY_SMOOTH = "This video is already smooth"

        /** Said at a tap on "60" in a film whose rate the engine can't take. */
        const val NO_RATE = "60 fps smooth isn't available for this video"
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
        /** An HDR or Dolby Vision film, or one that stepped aside: only the note, every time; the choice for other films stays. */
        data class Say(val text: String) : Tap
    }

    /**
     * A tap on "60": by the film's [kind], once that is [known] for the film that plays now, and by why smoothing
     * stepped [aside] for it ("fast": it has about 60 pictures a second already; "rate": the engine can't take its
     * rate; null: it didn't).
     */
    fun atTap(kind: NoSixty?, known: Boolean, aside: String? = null): Tap = when {
        !known -> Tap.Wait
        kind != null -> Tap.Say(kind.note)
        aside == "fast" -> Tap.Say(NoSixty.ALREADY_SMOOTH)
        aside == "rate" -> Tap.Say(NoSixty.NO_RATE)
        else -> Tap.Toggle
    }
}

/**
 * What the player knows of the films it has played, each by its own track list. A film once known as HDR or Dolby
 * Vision stays one: its smaller copies play in regular mode too, also when their own picture is not HDR, so that "60"
 * does not come and go when the size changes during the film. A copy that plays before the film itself was seen is
 * judged by its own picture.
 */
internal class FilmPictures {
    /** What a film's own selected picture track says. */
    data class Track(val dolbyVision: Boolean, val hdr: Boolean)

    private val kinds = HashMap<String, NoSixty>()
    private val told = HashSet<String>()
    private val asides = HashMap<String, String>()
    private val note = NoSixtyNote()

    /**
     * [film]'s track list came. [own] is its own selected picture track, null while it has selected none: when the
     * player moves on in a list, its first report about the next film has none yet, and nothing is known or said
     * then. [noPicture]: the film has no picture track at all. The note to show, if one is due.
     */
    fun tracks(film: String, own: Track?, noPicture: Boolean, sixtyOn: Boolean, floating: Boolean): String? {
        if (own == null) {
            if (noPicture) told += film
            return null
        }
        NoSixty.of(own.dolbyVision, own.hdr)?.let { kinds.getOrPut(film) { it } }
        told += film
        return note.atStart(film, kinds[film], sixtyOn, floating)
    }

    /** Whether [film] has told its picture. */
    fun known(film: String): Boolean = film in told

    /** [film]'s kind as far as it is known; null for a film that can go through "60". */
    fun kind(film: String): NoSixty? = kinds[film]

    /** Smoothing stepped aside for [film], because of [why] ("fast" or "rate"). The first reason stays. */
    fun aside(film: String, why: String) {
        asides.getOrPut(film) { why }
    }

    /** A tap on "60" while [film] plays. */
    fun tap(film: String): NoSixtyNote.Tap = note.atTap(kinds[film], known(film), asides[film])
}
