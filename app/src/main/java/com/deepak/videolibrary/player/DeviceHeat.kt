package com.deepak.videolibrary.player

import android.content.Context
import android.os.PowerManager
import java.io.File
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/**
 * How warm the device is, for the smoothing's size: Android's heat status, and how far the graphics chip is held back
 * where the device tells an app. The rule itself is [SmoothingWatch.allowedByHeat].
 */
internal object DeviceHeat {
    /** Where a Snapdragon's graphics chip tells the clock it is allowed at most right now, and the clocks it has. */
    private val ALLOWED = listOf("/sys/class/kgsl/kgsl-3d0/max_gpuclk", "/sys/class/kgsl/kgsl-3d0/devfreq/max_freq")
    private val STEPS = listOf("/sys/class/kgsl/kgsl-3d0/gpu_available_frequencies", "/sys/class/kgsl/kgsl-3d0/devfreq/available_frequencies")

    /** A share under this is no clock a chip is held at: the two files count in different units. */
    private const val NO_SHARE = 0.02f

    /**
     * How much of its top clock the graphics chip is allowed: the lowest of the [allowed] clocks over the highest of
     * its [steps], each the text of a file, or null where the device doesn't let an app read it. Null where either
     * is missing or makes no sense: then the device doesn't tell.
     *
     * The top clock is the highest the chip has, not the highest a power-saving profile allows. In a profile that
     * holds the chip at 902 of 1,300 MHz (Samsung's "Light") the share is 0.69 all the time, cool or warm, which is
     * under [SmoothingWatch.WARM_BEGINS].
     */
    fun share(allowed: List<String?>, steps: List<String?>): Float? {
        val limit = allowed.mapNotNull { it?.trim()?.toLongOrNull() }.filter { it > 0 }.minOrNull() ?: return null
        val top = steps.flatMap { it.orEmpty().trim().split(Regex("\\s+")) }.mapNotNull { it.toLongOrNull() }.maxOrNull() ?: return null
        if (top <= 0) return null
        return (limit.toFloat() / top).coerceAtMost(1f).takeIf { it >= NO_SHARE }
    }

    /**
     * The note for a size that heat has made smaller, to the level named [level]. At a heat [status] of 0 the device
     * is not warm: its graphics chip is held back to save power, and the note says that.
     */
    fun note(status: Int, level: String): String =
        if (status == 0) "Phone saves power; smoothing lowered to $level" else "Phone is warm; smoothing lowered to $level"

    /**
     * Why the device check has to wait, or null when it may run: its answer stays for good, so it isn't measured while
     * the device is warm or its graphics chip is held back. Held back at a heat status of 0, it is to save power.
     */
    fun notNow(now: Reading): String? = when {
        now.status >= 1 -> "This device is warm. Let it cool down, then start the check."
        now.chipShare != null && now.chipShare < SmoothingWatch.WARM_BEGINS ->
            "This device saves power and holds its graphics chip back. Turn that off, then start the check."
        else -> null
    }

    /** [share] as the device tells it now: a few small reads of the system's own files. */
    fun chipShare(): Float? = share(ALLOWED.map(::text), STEPS.map(::text))

    /** Android's heat status, and the chip's [share]; null where the device doesn't tell. */
    class Reading(val status: Int, val chipShare: Float?)

    /** How warm the device is now. */
    fun now(context: Context): Reading =
        Reading(runCatching { context.getSystemService(PowerManager::class.java)?.currentThermalStatus }.getOrNull() ?: 0, chipShare())

    private fun text(path: String): String? = runCatching { File(path).readText() }.getOrNull()
}

/** The moments in which a change of the smoothing's size is not seen, and whether a film has had its note about warmth. */
internal class HeatMoments {
    @Volatile private var playing = false
    private var warmSaid = false

    /** The level the film is worked in now, as the player's screen has it. */
    @Volatile var level = 3

    /** The device is warm now ([SmoothingWatch.warm]): which of the kept sizes counts, and where one is kept ([KeptSizes]). */
    @Volatile var warm = false

    /** The same for the device as it is now. */
    fun opened(context: Context, powerMode: Int): Int = opened(DeviceHeat.now(context), powerMode)

    /** A player opens on a device that is as warm as [now] says: what heat allows, so that a film's first picture is worked in that size already. */
    fun opened(now: DeviceHeat.Reading, powerMode: Int): Int {
        warm = SmoothingWatch.warm(now.status, now.chipShare, before = false)
        return SmoothingWatch.allowedByHeat(powerMode, now.status, now.chipShare, 3)
    }

    @Volatile private var filmWidth = 0
    @Volatile private var filmHeight = 0
    private var forecastAt = 0L
    private val came = Channel<Unit>(Channel.CONFLATED)

    /** The film's own size, once its track has told it. */
    fun film(width: Int, height: Int) {
        filmWidth = width
        filmHeight = height
    }

    /**
     * Whether heat's cap of [cap] makes the size that plays smaller, which is when its note is due. Not on the
     * processor's engine ([onChip] false), which plays its own size. And not for a film that is no larger than the
     * capped size: levels that give this film the same size are no change. While the film's size isn't known, the
     * levels decide.
     */
    fun smaller(cap: Int, onChip: Boolean): Boolean {
        if (!onChip || cap >= level) return false
        if (filmWidth <= 0 || filmHeight <= 0) return true
        return SmoothingWatch.pixelsAt(cap, filmWidth, filmHeight) < SmoothingWatch.pixelsAt(level, filmWidth, filmHeight)
    }

    /** Whether Android's heat forecast is due: every ten seconds at most, however often the heat loop turns. */
    fun forecastDue(nowMs: Long): Boolean {
        if (forecastAt != 0L && nowMs - forecastAt < 10_000L) return false
        forecastAt = nowMs
        return true
    }

    /** The film plays, or stands still. */
    fun playing(now: Boolean) {
        playing = now
        if (!now) came.trySend(Unit)
    }

    /** The film jumped to another place. */
    fun jumped() { came.trySend(Unit) }

    /** Another film begins; it may have a note about warmth of its own. */
    fun newFilm() {
        warmSaid = false
        came.trySend(Unit)
    }

    /** Whether the note about warmth is due: once for a film. */
    fun sayWarm(): Boolean = !warmSaid.also { warmSaid = true }

    /**
     * Waits [ms], or less when a film starts, jumps or stops meanwhile, and says whether now is a moment in which a
     * change of size is not seen: one of those has just come, or the film stands still.
     */
    suspend fun await(ms: Long): Boolean = (withTimeoutOrNull(ms) { came.receive() } != null) || !playing
}
