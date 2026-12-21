package com.deepak.videolibrary.player

/**
 * What a player that gives way leaves to the next one, when the player is built again: for another size, for smoothing, or
 * at the server's other address (Phase 5B). For the main thread.
 */
class PlayerHandover {
    /** The film and the moment the next player starts at; null: it starts as the first one did, at its film's saved place. */
    var point: Pair<Int, Long>? = null
        private set

    /** The next player waits for play: the film was paused. */
    var paused = false
        private set

    private var placeWaits = false

    /** Another film came up: it stands at 0 until its saved place has been read. */
    fun filmChanged() {
        placeWaits = true
    }

    fun placeRead() {
        placeWaits = false
    }

    /**
     * The player gives way at [at]. A first player that is not [placed] yet stands at 0 only because its film's place is
     * still being read, so that is no place to carry on from; and one that is not placed isn't playing yet, which is no
     * pause. Without [keepPause] the next one plays. True: the film's saved place must be read again, for the next player.
     */
    fun giveWay(placed: Boolean, at: Pair<Int, Long>, playing: Boolean, keepPause: Boolean): Boolean {
        if (placed || point != null) point = at
        paused = keepPause && if (placed) !playing else paused
        return placeWaits
    }

    /** The next player is at its place. */
    fun taken() {
        point = null
        paused = false
    }
}
