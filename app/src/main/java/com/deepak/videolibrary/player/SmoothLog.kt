package com.deepak.videolibrary.player

import java.util.Locale

/**
 * What "60" writes into Android's log about itself. Every line has the tag [TAG], begins with [WORD] and a second word
 * that says its kind, and goes on with `key=value` pairs: no spaces inside a value, a dot as the decimal point,
 * and never a film's name. A reader skips keys it doesn't know.
 */
internal object SmoothLog {
    const val TAG = "NativeSvp"
    const val WORD = "Smooth60"
    const val VERSION = 1

    /** The pairs of the line of [kind] inside [text], which may have more before it (a line of Android's log); null when it isn't one. */
    fun pairs(text: String, kind: String): Map<String, String>? {
        val start = text.indexOf("$WORD $kind ")
        if (start < 0) return null
        return text.substring(start).split(' ').drop(2).mapNotNull { pair ->
            val at = pair.indexOf('=')
            if (at <= 0) null else pair.substring(0, at) to pair.substring(at + 1)
        }.toMap()
    }

    /** A line of [kind] with its [pairs]. A space inside a value becomes a low line, so that a value stays one word. */
    fun line(kind: String, vararg pairs: Pair<String, Any>): String =
        "$WORD $kind v=$VERSION" + pairs.joinToString("") { " ${it.first}=${it.second.toString().replace(' ', '_')}" }

    /** The line for something the engine itself wrote: its own [words] after the kind, as they are. */
    fun engineLine(words: String): String = "$WORD $ENGINE $words"

    /** The engine's own words inside [text], a line of Android's log; null when it isn't such a line. */
    fun engineWords(text: String): String? = text.substringAfter("$WORD $ENGINE ", "").ifEmpty { null }

    private const val ENGINE = "engine"

    fun decimal(value: Double, places: Int): String = String.format(Locale.ROOT, "%.${places}f", value)

    /** Nanoseconds as milliseconds with one decimal. */
    fun msOf(ns: Long): String = decimal(ns / 1e6, 1)

    /** Microseconds as milliseconds with one decimal; a dash for "nothing to say". */
    fun ms(us: Long?): String = if (us == null) "-" else decimal(us / 1000.0, 1)

    /** [ms] read back; null for the dash and for anything that is no number. */
    fun us(ms: String?): Long? = ms?.toDoubleOrNull()?.let { Math.round(it * 1000.0) }

    /**
     * Why smoothing failed, as one word for the log, from the [detail] of the error. The error's own text is never
     * written: it could hold anything.
     */
    fun failureKind(detail: String): String = when {
        "Unsupported source frame rate" in detail -> "rate"
        "requires two decoded frames" in detail -> "oneframe"
        STUCK_MESSAGE in detail -> "stuck"
        "Textures are all in use" in detail -> "textures"
        "SDR only" in detail -> "sdr"
        "libraries are unavailable" in detail -> "nolibs"
        else -> "error"
    }

    /** Android's heat forecast as it is kept: null where the device gives none (Android answers "not a number" then, and when asked too often). */
    fun forecast(headroom: Float): Float? = headroom.takeUnless { it.isNaN() }

    /**
     * The app's memory in MB from Linux's own line about the process (`/proc/self/statm`): its second number is the
     * memory in use, counted in pages of [pageBytes]. 0 when the line can't be read.
     */
    fun rssMb(statm: String, pageBytes: Long): Int {
        val pages = statm.trim().split(' ').getOrNull(1)?.toLongOrNull() ?: return 0
        return (pages * pageBytes / (1024 * 1024)).toInt()
    }

    /** The device's free memory in MB from Linux's own table (`/proc/meminfo`, the line `MemAvailable`); 0 when it isn't there. */
    fun availMb(meminfo: String): Int {
        val line = meminfo.lineSequence().firstOrNull { it.startsWith("MemAvailable:") } ?: return 0
        return ((line.removePrefix("MemAvailable:").trim().substringBefore(' ').toLongOrNull() ?: 0L) / 1024).toInt()
    }

    /**
     * Clock speeds in MHz, one for each of [texts], with commas between: what Linux tells about a processor core or the
     * graphics chip, in Hz, kHz or MHz. One it doesn't tell (null) or that is no number is a dash; none at all is one dash.
     */
    fun mhz(texts: List<String?>): String {
        if (texts.isEmpty() || texts.all { it?.trim()?.toLongOrNull() == null }) return "-"
        return texts.joinToString(",") { text ->
            val value = text?.trim()?.toLongOrNull() ?: return@joinToString "-"
            when {
                value >= 10_000_000 -> value / 1_000_000 // Hz
                value >= 10_000 -> value / 1_000 // kHz
                else -> value
            }.toString()
        }
    }

    /** How much a counter of Media3 grew since [before]. It starts anew with a new decoder: then all of [now] is new. */
    fun since(before: Int, now: Int): Int = if (now >= before) now - before else now
}

/**
 * Lines about things that happen once (the engine opens, closes, says something), kept until the loop that writes the
 * report's file takes them. Noted on the smoothing's own threads, which must not wait for a file. Without a reader only
 * the newest [keep] stay; [said] counts all that were ever noted.
 */
internal class SmoothNotes(private val keep: Int = 64) {
    private val lines = java.util.ArrayDeque<String>()
    var said = 0
        @Synchronized get
        private set

    @Synchronized fun add(line: String) {
        if (said < Int.MAX_VALUE) said++
        lines.addLast(line)
        while (lines.size > keep) lines.removeFirst()
    }

    @Synchronized fun take(): List<String> = lines.toList().also { lines.clear() }
}

/**
 * Says when the quality level in use changes, and why. Whoever changes a limit names the reason with [because]; the
 * loop that writes the line a second shows the level in use with [seen] and gets a line when it is another one than
 * before. A limit that changed without changing the level in use says nothing, and its reason is forgotten.
 */
internal class LevelNote {
    private var last: Int? = null
    @Volatile private var why = OTHER

    fun because(why: String) { this.why = why }

    fun seen(level: Int): String? {
        val before = last
        val reason = why
        last = level
        why = OTHER
        return if (before == null || before == level) null else SmoothLog.line("level", "from" to before, "to" to level, "why" to reason)
    }

    private companion object {
        const val OTHER = "other"
    }
}

/** What the device says about itself, read now and then and written into every line a second. */
internal class DeviceNotes {
    /** Android's heat status, 0 (none) to 6. */
    @Volatile var heat = 0
    /** Android's heat forecast for ten seconds ahead (1.0: it will throttle hard); null where the device gives none. */
    @Volatile var headroom: Float? = null
    /** The app's memory in MB: all of it, and its native heap. */
    @Volatile var rssMb = 0
    @Volatile var nativeMb = 0
    /** The device's free memory in MB. */
    @Volatile var availMb = 0
    /** How fast each processor core and the graphics chip run now, in MHz; a dash where the device doesn't tell an app. */
    @Volatile var cpuMhz = "-"
    @Volatile var gpuMhz = "-"
}

/** What smoothing is set to on this device: the choices in the player's settings, and what the device check stored. */
internal data class SmoothSettings(
    val on: Boolean,
    /** 0 = 720p, 1 = 900p, 2 = 1080p, 3 = 1440p. */
    val quality: Int,
    /** 0 = Battery, 1 = Balanced, 2 = Quality. */
    val powerMode: Int,
    /** The device check's stored answer, "<highest level that kept up>|<its numbers>"; null when it has not run with this engine. */
    val check: String?,
    /** The graphics chip was given up for this app version after stalls (Snapdragon only), and how many were counted. */
    val gpuGivenUp: Boolean,
    val stalls: Int,
) {
    private val checked: Int? get() = check?.substringBefore('|')?.toIntOrNull()?.takeIf { it in 0..3 }

    /** For the head of the playback report. */
    fun reportLines(): List<String> = listOf(
        "Smoothing: ${onOff(on)}; quality ${NativeSvpTuning.LEVEL_NAMES[quality.coerceIn(0, 3)]}; " +
            "power mode ${POWER_MODES[powerMode.coerceIn(0, 2)]}",
        when (val level = checked) {
            null -> if (check == null) "Device check: none with this engine yet (1080p is allowed until then)" else "Device check: stored answer not understood. Stored: $check"
            else -> "Device check: allows up to ${NativeSvpTuning.LEVEL_NAMES[level]}. Stored: $check"
        },
        "Graphics chip given up for this version: ${if (gpuGivenUp) "yes" else "no"}; stalls counted: $stalls",
    )

    /** For Android's log: the numbers only. */
    fun line(): String = SmoothLog.line(
        "settings", "on" to bit(on), "quality" to quality, "powerMode" to powerMode,
        "checked" to (checked?.toString() ?: "-"), "gpuGivenUp" to bit(gpuGivenUp), "stalls" to stalls,
    )

    private fun onOff(value: Boolean) = if (value) "on" else "off"
    private fun bit(value: Boolean) = if (value) 1 else 0

    private companion object {
        val POWER_MODES = listOf("Battery", "Balanced", "Quality")
    }
}

/** What an engine was opened with: the size it works at and what it was asked to run on ("OpenCL" or "CPU"). */
internal data class EngineFacts(val width: Int, val height: Int, val backend: String)

/**
 * One line a second while "60" is on. The counts are for the stretch of [ms] milliseconds, not rates.
 * [waiting]: finished pictures that lie with Media3 and are neither shown nor thrown away yet.
 */
internal data class SmoothSecond(
    val ms: Long,
    /** The number of the newest opening of the engine; one more at each opening. */
    val run: Int,
    val state: Int,
    val playing: Boolean,
    val speed: Float,
    val posS: Double,
    val shown: Int,
    val engineOut: Int,
    val newPictures: Int,
    val inputs: Int,
    val dropped: Int,
    val waiting: Int,
    val level: Int,
    val cap: Int,
    val width: Int,
    val height: Int,
    val backend: String,
    /** How late the pictures are, as Media3 judges them. */
    val late: LateSecond = LateSecond(),
    /** How long the smoothing's own steps took. */
    val steps: StepSecond = StepSecond(),
    /** Messages the engine itself has written since the app's start, and lines of others in the process's error output. */
    val engineMsgs: Int = 0,
    val otherMsgs: Int = 0,
    /** Android's heat status and forecast, and the app's memory in MB (all of it; its native heap). */
    val heat: Int = 0,
    val headroom: Float? = null,
    val rssMb: Int = 0,
    val nativeMb: Int = 0,
    /** The device's free memory in MB, and the clock speeds of each processor core and of the graphics chip in MHz ("-": not told). */
    val availMb: Int = 0,
    val cpuMhz: String = "-",
    val gpuMhz: String = "-",
    /** The smoothing has asked Media3 for a film picture, and none has come yet. */
    val asks: Boolean = false,
    /** The film's own pictures that differed from the one before ([PictureMark]): few in a film that stands still. */
    val newInputs: Int = 0,
    /** The outputs the worker left out because their time had passed: no work was done for them. */
    val skipped: Int = 0,
    /** The outputs that would have come too late had none been left out, those left out among them: what the watch judges such a second by. */
    val lateWithout: Int = 0,
    /**
     * Where the pictures aimed within the screen's refresh ([AimWatch]): how many aimed at the refresh of the picture
     * before, how many came a whole picture's time or more late (on a screen of 60: left a refresh out), and how far
     * from a refresh they aimed in the middle, in ms ("-": not known). These are the times as the smoothing asks for
     * them. The player's library evens them out before it picks a refresh, so [wantSame] and [wantGaps] are no sign
     * that a picture was left out or stood twice on the screen: in no second did the screen's own record show what these had counted.
     */
    val wantSame: Int = 0,
    val wantGaps: Int = 0,
    val aimMs: String = "-",
    /** For how many textures the chip was not done with the showing yet when the worker wanted them again, and how long it waited in all ([TextureFences]). */
    val fences: FenceSecond = FenceSecond(),
) {
    fun line(): String = "${SmoothLog.WORD} $KIND v=${SmoothLog.VERSION} ms=$ms run=$run state=$state playing=${if (playing) 1 else 0} " +
        "speed=${SmoothLog.decimal(speed.toDouble(), 2)} pos=${SmoothLog.decimal(posS, 1)} shown=$shown engineOut=$engineOut " +
        "newPictures=$newPictures inputs=$inputs dropped=$dropped waiting=$waiting level=$level cap=$cap " +
        "size=${width}x$height backend=$backend " +
        "looks=${late.looks} lookMin=${SmoothLog.ms(late.lookMinUs)} pics=${late.pics} picMin=${SmoothLog.ms(late.picMinUs)} " +
        "picMed=${SmoothLog.ms(late.picMedUs)} late8=${late.late8} late25=${late.late25} forced=${late.forced} " +
        SmoothStep.entries.joinToString(" ") { "${it.key}Max=${SmoothLog.ms(steps[it].maxUs)} ${it.key}Sum=${SmoothLog.ms(steps[it].sumUs)}" } +
        " engineMsgs=$engineMsgs otherMsgs=$otherMsgs heat=$heat headroom=${headroom?.let { SmoothLog.decimal(it.toDouble(), 2) } ?: "-"} " +
        "rssMb=$rssMb nativeMb=$nativeMb availMb=$availMb cpuMhz=$cpuMhz gpuMhz=$gpuMhz asks=${if (asks) 1 else 0} newInputs=$newInputs skipped=$skipped lateWithout=$lateWithout " +
        "wantSame=$wantSame wantGaps=$wantGaps aim=$aimMs fenceLate=${fences.late} fenceWait=${SmoothLog.ms(fences.waitedUs)}"

    companion object {
        const val KIND = "sec"

        fun parse(text: String): SmoothSecond? {
            val pairs = SmoothLog.pairs(text, KIND) ?: return null
            fun int(key: String) = pairs[key]?.toIntOrNull() ?: 0
            val size = pairs["size"].orEmpty().split('x').mapNotNull { it.toIntOrNull() }
            return SmoothSecond(
                ms = pairs["ms"]?.toLongOrNull() ?: 0L,
                run = int("run"),
                state = int("state"),
                playing = pairs["playing"] == "1",
                speed = pairs["speed"]?.toFloatOrNull() ?: 0f,
                posS = pairs["pos"]?.toDoubleOrNull() ?: 0.0,
                shown = int("shown"),
                engineOut = int("engineOut"),
                newPictures = int("newPictures"),
                inputs = int("inputs"),
                dropped = int("dropped"),
                waiting = int("waiting"),
                level = int("level"),
                cap = int("cap"),
                width = size.getOrElse(0) { 0 },
                height = size.getOrElse(1) { 0 },
                backend = pairs["backend"] ?: "-",
                late = LateSecond(
                    looks = int("looks"), lookMinUs = SmoothLog.us(pairs["lookMin"]),
                    pics = int("pics"), picMinUs = SmoothLog.us(pairs["picMin"]), picMedUs = SmoothLog.us(pairs["picMed"]),
                    late8 = int("late8"), late25 = int("late25"), forced = int("forced"),
                ),
                steps = StepSecond(SmoothStep.entries.map {
                    StepTime(SmoothLog.us(pairs["${it.key}Max"]) ?: 0L, SmoothLog.us(pairs["${it.key}Sum"]) ?: 0L)
                }),
                engineMsgs = int("engineMsgs"),
                otherMsgs = int("otherMsgs"),
                heat = int("heat"),
                headroom = pairs["headroom"]?.toFloatOrNull(),
                rssMb = int("rssMb"),
                nativeMb = int("nativeMb"),
                availMb = int("availMb"),
                cpuMhz = pairs["cpuMhz"] ?: "-",
                gpuMhz = pairs["gpuMhz"] ?: "-",
                asks = pairs["asks"] == "1",
                newInputs = int("newInputs"),
                skipped = int("skipped"),
                lateWithout = int("lateWithout"),
                wantSame = int("wantSame"),
                wantGaps = int("wantGaps"),
                aimMs = pairs["aim"] ?: "-",
                fences = FenceSecond(int("fenceLate"), SmoothLog.us(pairs["fenceWait"]) ?: 0L),
            )
        }
    }
}
