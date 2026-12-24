package com.deepak.videolibrary.player

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import java.io.FileDescriptor
import java.io.FileInputStream

/**
 * Picks the engine's own lines out of the process's error output, which comes as bytes in any pieces. The engine says
 * there when it leaves the graphics chip. Lines of anybody else in the process are only counted ([others]) and never
 * repeated: they could name a film or an address, and what is handed on here ends in a report the owner may share.
 */
internal class EngineWords {
    private val line = StringBuilder()
    private var cut = false // the line being read was longer than LONGEST

    /** Lines that were not the engine's. */
    @Volatile var others = 0
        private set

    /** How much of an unfinished line is held. */
    internal val held: Int get() = line.length

    /** The engine's lines that the first [length] of [bytes] have finished. */
    fun feed(bytes: ByteArray, length: Int): List<String> {
        var said: MutableList<String>? = null
        for (i in 0 until minOf(length, bytes.size)) {
            val c = (bytes[i].toInt() and 0xFF).toChar() // byte by byte: the engine's words are plain ASCII
            if (c != '\n') {
                if (line.length < LONGEST) line.append(c) else cut = true
                continue
            }
            val text = line.toString().trimEnd('\r')
            line.setLength(0); cut = false
            if (text.isBlank()) continue
            val own = if (text.startsWith(OWN)) text else GAVE_UP.find(text)?.let { "$OWN panicked at ${it.groupValues[1]}" }
            if (own != null) (said ?: ArrayList<String>().also { said = it }).add(own)
            else if (others < Int.MAX_VALUE) others++
        }
        return said ?: emptyList()
    }

    companion object {
        /** How every message of the engine begins. */
        const val OWN = "open-svpflow:"
        /**
         * How Rust code says that it gave up, and where: only the engine is Rust. Of the place the file's name and the
         * line are kept; the path before it belongs to the machine that built the engine, and the reason stands in a
         * line of its own, which could be anybody's.
         */
        private val GAVE_UP = Regex("""panicked at (?:\S*[/\\])?([\w.-]+\.rs:\d+(?::\d+)?)""")
        /** A longer line is cut here. */
        const val LONGEST = 300

        /** Whether the [n]th line is worth a line in Android's log: all of the first 200, then every 50th. */
        fun worthWriting(n: Int): Boolean = n <= 200 || n % 50 == 0
    }
}

/**
 * While smoothing is on, the process's error output goes through a pipe to a small thread that hands the engine's lines
 * on. On Android an app's error output leads nowhere, so nothing is taken from anybody, and when smoothing ends it leads
 * there again.
 *
 * Nobody who writes there ever waits for this: the thread does nothing but read, and whenever it is not reading (it
 * could not start, it ended, smoothing is off) the error output is back where it was, so that the pipe can't fill.
 */
internal object EngineErrorOutput {
    /** One stretch of reading: where the error output led before it. */
    private class Run(val before: ParcelFileDescriptor)

    private var run: Run? = null
    private var users = 0
    private val words = EngineWords()

    /** Lines of other writers in the process: counted, never repeated. */
    val others: Int get() = words.others

    /** One more user (a player's screen with smoothing on). Never an error: where it can't be done, the engine's lines stay unread as before. */
    @Synchronized
    fun start(onLine: (String) -> Unit) {
        users++
        if (run != null) return
        runCatching {
            // The error output as it is now. (Java's FileDescriptor.err is a copy made at the process's start, not the output itself.)
            val mine = Run(ParcelFileDescriptor.fromFd(OsConstants.STDERR_FILENO))
            var readEnd: FileDescriptor? = null
            var turned = false
            try {
                val pipe = Os.pipe()
                readEnd = pipe[0]
                val reader = Thread({ read(pipe[0], mine, onLine) }, "SkyWing-engine-words").apply { isDaemon = true }
                Os.dup2(pipe[1], OsConstants.STDERR_FILENO)
                turned = true // from here on somebody has to read, or it is put back
                Os.close(pipe[1])
                run = mine
                reader.start()
            } catch (e: Throwable) {
                run = null
                if (turned) putBack(mine)
                runCatching { mine.before.close() }
                readEnd?.let { runCatching { Os.close(it) } }
                throw e
            }
        }.onFailure { android.util.Log.w(SmoothLog.TAG, "${SmoothLog.WORD} engine-words unavailable: $it") }
    }

    /** One user fewer. With the last one the error output leads where it led before; the reader then comes to the pipe's end by itself. */
    @Synchronized
    fun stop() {
        if (users > 0) users--
        if (users > 0) return
        val mine = run ?: return
        run = null
        putBack(mine)
        runCatching { mine.before.close() }
    }

    private fun read(readEnd: FileDescriptor, mine: Run, onLine: (String) -> Unit) {
        try {
            val input = FileInputStream(readEnd)
            val bytes = ByteArray(4096)
            while (true) {
                val length = input.read(bytes)
                if (length < 0) break // nobody holds the writing end any more: smoothing has ended
                words.feed(bytes, length).forEach { runCatching { onLine(it) } }
            }
        } catch (e: Throwable) {
            android.util.Log.w(SmoothLog.TAG, "${SmoothLog.WORD} engine-words ended: $e")
        } finally {
            // Ended while its stretch still runs: nobody reads now, so the error output must not stay on the pipe.
            synchronized(this) {
                if (run === mine) {
                    run = null
                    putBack(mine)
                    runCatching { mine.before.close() }
                }
            }
            runCatching { Os.close(readEnd) }
        }
    }

    /** The error output leads where it led before; if that can't be done, nowhere, which is where an app's error output leads on Android. */
    private fun putBack(mine: Run) {
        runCatching { Os.dup2(mine.before.fileDescriptor, OsConstants.STDERR_FILENO) }.onFailure {
            runCatching {
                val nowhere = Os.open("/dev/null", OsConstants.O_WRONLY, 0)
                try { Os.dup2(nowhere, OsConstants.STDERR_FILENO) } finally { Os.close(nowhere) }
            }
        }
    }
}
