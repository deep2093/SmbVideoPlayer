package com.deepak.videolibrary.server

import com.skywing.client.connect.Address
import com.skywing.client.connect.ApiResult
import com.skywing.client.skywing.ChoiceReason
import com.skywing.client.skywing.DeviceVideo
import com.skywing.client.skywing.PlaybackApi
import com.skywing.client.skywing.PlaybackOption
import com.skywing.client.skywing.PlaybackOptions
import com.skywing.client.skywing.canShow
import com.skywing.client.skywing.chooseQuality
import com.skywing.client.skywing.startsWith
import com.skywing.client.skywing.withSound
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

/** What the person picked under Quality in the player; it lasts until the player is closed (D-151). */
sealed interface QualityPick {
    data object Auto : QualityPick
    data object Original : QualityPick

    /** One of the server's smaller copies, by the kit's name for it: 1080p, 720p. */
    data class Size(val quality: String) : QualityPick
}

/** What a film plays as: its own file, or one of the server's smaller copies. */
sealed interface StreamPlan {
    data object Original : StreamPlan

    /** [sound] is the server's number of the copy's sound; null from a server without a choice of sound (before API 1.7). */
    data class Converted(val url: HttpUrl, val name: String, val sound: Int? = null) : StreamPlan
}

/** The [plan] for a film and how it came about; it opened in the kit's [option]. [options] is null when the server gave no answer. */
data class PlannedStream(
    val plan: StreamPlan, val options: PlaybackOptions?, val reason: ChoiceReason?, val speedBps: Long?, val option: PlaybackOption? = null,
)

/** The two questions a choice needs, so tests can answer them. */
interface PlaybackCalls {
    suspend fun choices(itemId: String, via: Address): ApiResult<PlaybackOptions>
    suspend fun speed(via: Address): ApiResult<Long>

    /** How fast the link is by a film that is playing: newer than any test. */
    fun heard(bps: Long) {}
}

/** The kit's answers. */
class KitPlayback(private val api: PlaybackApi) : PlaybackCalls {
    override suspend fun choices(itemId: String, via: Address) = api.choices(itemId, via)
    override suspend fun speed(via: Address) = api.speed(via)
}

/** How long an answer holds: a film's sizes, a speed that was heard, and that a link was too slow for the speed test. As long as the kit keeps a speed. */
private const val HOLDS_MS = 10 * 60_000L

/**
 * [calls], but a film's sizes are asked for once in ten minutes: a film that starts again on a slow line would wait behind
 * its own old data for the answer. And a speed test that isn't through after [waitMs] is given up, and not repeated for ten
 * minutes: the kit keeps only speeds, and every film would wait for another test. The wait is a starting value: a link that
 * can't bring the test's 4 MiB in 8 s gets the lowest size anyway.
 */
class AskedOnce(private val calls: PlaybackCalls, private val now: () -> Long, private val waitMs: Long = 8_000) : PlaybackCalls by calls {
    @Volatile private var slowAt: Long? = null
    @Volatile private var heard: ApiResult.Ok<Long>? = null
    @Volatile private var heardAt = 0L
    private val sizes = ConcurrentHashMap<Pair<String, Address>, Pair<Long, ApiResult.Ok<PlaybackOptions>>>()

    override suspend fun choices(itemId: String, via: Address): ApiResult<PlaybackOptions> {
        sizes[itemId to via]?.let { (at, answer) -> if (now() - at < HOLDS_MS) return answer }
        return calls.choices(itemId, via).also { if (it is ApiResult.Ok) sizes[itemId to via] = now() to it }
    }

    override fun heard(bps: Long) {
        heardAt = now()
        heard = ApiResult.Ok(bps)
    }

    override suspend fun speed(via: Address): ApiResult<Long> {
        heard?.let { if (now() - heardAt < HOLDS_MS) return it }
        if (slowAt?.let { now() - it < HOLDS_MS } == true) return ApiResult.Unreachable
        return withTimeoutOrNull(waitMs) { calls.speed(via) } ?: ApiResult.Unreachable.also { slowAt = now() }
    }
}

/**
 * No question to ask first: at home on Auto, a picked Original, and a film whose copy has failed. With [originalShows] false
 * the film's own file showed no picture on this device, and Auto looks for a copy at home too (D-163).
 */
fun playsOriginalAtOnce(via: Address, pick: QualityPick, fellBack: Boolean, originalShows: Boolean = true): Boolean =
    fellBack || pick == QualityPick.Original || (via == Address.HOME && pick == QualityPick.Auto && originalShows)

/**
 * The stream for a film (D-141, D-152): what the server has, and, when it matters, how fast the link is. Whatever goes
 * wrong gives the original, never an error; cancelling stops the question under way. [choicesMs] is a starting value. With
 * [originalShows] false the original is only for a film without a copy. A copy has the sound at [sound], else it starts in
 * English as the full film does (D-160). With [staysFull] Auto opens the film at full size: a subtitle that was tapped is on,
 * and a copy has none (D-209).
 */
suspend fun planStream(
    itemId: String,
    via: Address,
    pick: QualityPick,
    device: DeviceVideo,
    calls: PlaybackCalls,
    choicesMs: Long = 6_000,
    originalShows: Boolean = true,
    sound: SoundPlace? = null,
    staysFull: Boolean = false,
): PlannedStream {
    val options = withTimeoutOrNull(choicesMs) { answer { calls.choices(itemId, via) } } ?: return PlannedStream(StreamPlan.Original, null, null, null)
    val sizes = options.sizesFor(device)
    if (sizes.isEmpty()) return PlannedStream(StreamPlan.Original, options, ChoiceReason.ONLY_ORIGINAL, null)
    val picked = when (pick) {
        QualityPick.Auto -> options.original.quality.takeIf { staysFull && originalShows }
        QualityPick.Original -> options.original.quality
        is QualityPick.Size -> pick.quality.takeIf { it in sizes }
    }
    val speed = if (picked == null && via != Address.HOME) answer { calls.speed(via) } else null
    val chosen = chooseQuality(options, via, speed, device, picked, originalShows)
    val plan = options.streamOf(chosen.option, options.sounds.numberAt(sound) ?: options.sounds.startsWith("en")?.index, device)
    return PlannedStream(plan, options, chosen.reason, speed, chosen.option)
}

/** [option] as a stream, a copy with the sound the server numbers [sound]. */
private fun PlaybackOptions.streamOf(option: PlaybackOption, sound: Int?, device: DeviceVideo): StreamPlan {
    val name = sizesFor(device)[option.quality] ?: return StreamPlan.Original
    return StreamPlan.Converted(if (sound == null) option.url else option.withSound(sound), name, sound)
}

/**
 * The sizes Auto may go on in while the film plays, largest first (D-168); null when it may not change this film: not on
 * Auto, at home, no answer from the server, or fewer than two sizes with a known bit rate.
 */
fun autoSizes(planned: PlannedStream, via: Address, pick: QualityPick, device: DeviceVideo, originalShows: Boolean): List<PlaybackOption>? {
    val options = planned.options?.takeIf { pick == QualityPick.Auto && via != Address.HOME } ?: return null
    val showable = listOfNotNull(options.original.takeIf { originalShows }) + options.converted
    return showable.filter { it.bitrate != null && device.canShow(it) }.sortedByDescending { it.bitrate }.takeIf { it.size >= 2 }
}

/** A speed at which Auto opens a film in [option]: the kit asks for ten sevenths of its bit rate. */
fun speedFor(option: PlaybackOption): Long = ((option.bitrate ?: 0) * 10 + 6) / 7

/** The sound a film plays as [plan]: a copy has one of the server's, for the film's own file the player knows it ([heard]). */
fun PlaybackOptions.soundOf(plan: StreamPlan, heard: SoundPlace?): SoundPlace? =
    if (plan is StreamPlan.Converted) plan.sound?.let { sounds.placeOf(it) } else heard

/**
 * [option] as a stream for a film that plays with the sound at [sound], which goes along (D-160). Null when it can't: the
 * player counts other sounds than the server, or an older server names none and the film has several. How many it has
 * nobody knows while a copy from such a server plays ([sound] is null then): the film's own file says so ([goesOnInItsFile]).
 */
fun PlaybackOptions.planWith(option: PlaybackOption, sound: SoundPlace?, device: DeviceVideo): StreamPlan? {
    val number = sounds.numberAt(sound)
    val known = if (sounds.isNotEmpty()) number != null else sound == null || sound.of == 1
    return if (known) streamOf(option, number, device) else null
}

/** A picked size the server gave no answer for: the film plays at full size, and the button must not say otherwise. */
fun missedItsPick(pick: QualityPick, planned: PlannedStream): Boolean = pick is QualityPick.Size && planned.options == null

private suspend fun <T : Any> answer(ask: suspend () -> ApiResult<T>): T? = try {
    (ask() as? ApiResult.Ok)?.value
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}

private val FRAMES = listOf("360p" to (640 to 360), "480p" to (854 to 480), "576p" to (1024 to 576), "720p" to (1280 to 720), "1080p" to (1920 to 1080))

/** The size people know: the smallest frame the picture fits in, so a wide film's 1920 by 800 is "1080p". */
fun sizeName(option: PlaybackOption): String {
    val width = option.width
    val height = option.height
    if (width == null || height == null) return option.quality
    return FRAMES.firstOrNull { (_, frame) -> width <= frame.first && height <= frame.second }?.first ?: option.quality
}

/** The copies [device] can show, in the server's order: the kit's name for each, and the one people see. Never two alike. */
private fun PlaybackOptions.sizesFor(device: DeviceVideo): Map<String, String> {
    val sizes = converted.filter { device.canShow(it) }
    val names = sizes.map(::sizeName)
    val alike = names.toSet().size < names.size
    return sizes.mapIndexed { index, size -> size.quality to if (alike) size.quality else names[index] }.toMap()
}

/** One line of the Quality list. */
data class QualityChip(val label: String, val pick: QualityPick, val selected: Boolean)

/**
 * The Quality list: Auto, Original, then each copy this device can show. Auto is chosen too when this film lacks the
 * picked size; it says what it plays ("Auto · 720p") once that is known, which at home it always is.
 */
fun qualityChips(
    options: PlaybackOptions?,
    pick: QualityPick,
    device: DeviceVideo,
    via: Address,
    planned: PlannedStream?,
    fellBack: Boolean = false,
    originalShows: Boolean = true,
): List<QualityChip> {
    val sizes = options?.sizesFor(device).orEmpty()
    val shown = shownPick(pick, fellBack)
    val chosen = if (shown is QualityPick.Size && shown.quality !in sizes) QualityPick.Auto else shown
    val plan = if (playsOriginalAtOnce(via, pick, fellBack, originalShows)) StreamPlan.Original else planned?.plan
    val size = if (chosen != QualityPick.Auto) null else when (plan) {
        is StreamPlan.Converted -> plan.name
        StreamPlan.Original -> "Original"
        null -> null
    }
    val lines = listOf((if (size == null) "Auto" else "Auto · $size") to QualityPick.Auto, "Original" to QualityPick.Original) +
        sizes.map { (quality, name) -> name to QualityPick.Size(quality) }
    return lines.map { (label, value) -> QualityChip(label, value, selected = value == chosen) }
}

/** The pick as the player shows it: a film whose picked copy failed plays its original. */
private fun shownPick(pick: QualityPick, fellBack: Boolean): QualityPick = if (fellBack && pick is QualityPick.Size) QualityPick.Original else pick

/** The words on the Quality button: "Auto" without a size (the owner, 2026-12-21), else what is chosen. */
fun qualityLabel(chips: List<QualityChip>): String = chips.firstOrNull { it.selected && it.pick != QualityPick.Auto }?.label ?: "Auto"

/** Why the list has no sizes; null when it has some, or before the server's answer. */
fun qualityNote(options: PlaybackOptions?, device: DeviceVideo): String? = when {
    options == null || options.sizesFor(device).isNotEmpty() -> null
    options.notConverted == "small" -> "Already small: full size only"
    options.notConverted == "server" -> "Update the server for smaller copies"
    else -> "Plays at full size only"
}

/** How long the player waits without a word. */
private const val QUIET_MS = 1_500L

/** What the player says while the film on screen loads: it is being chosen ([opening]), or its smaller copy is being made. */
fun waitingLine(opening: Boolean, planned: PlannedStream?, waitedMs: Long): String? = when {
    waitedMs < QUIET_MS -> null
    opening -> "Checking the connection…"
    planned?.plan is StreamPlan.Converted -> "Waiting for the smaller copy…"
    else -> null
}
