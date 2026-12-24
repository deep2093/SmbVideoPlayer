package com.deepak.videolibrary.player

import android.system.Os
import android.system.OsConstants
import java.io.FileInputStream

/**
 * Picks the engine's own lines out of the process's error output, which comes as bytes in any pieces. The engine says
 * there when it leaves the graphics chip. Lines of anybody else in the process are only counted ([others]) and never
 * repeated: they could name a film or an address, and what is handed on here ends in a report the owner may share.
 */
internal class EngineWords {
    private val line = StringBuilder()
    private var cut = false // the line being read was longer than LONGEST
    private var reasonFollows = false // the line before said that the engine's code gave up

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
            val gaveUp = PANIC in text
            if (text.startsWith(OWN) || gaveUp || reasonFollows) (said ?: ArrayList<String>().also { said = it }).add(text)
            else if (others < Int.MAX_VALUE) others++
            reasonFollows = gaveUp
        }
        return said ?: emptyList()
    }

    companion object {
        /** How every message of the engine begins. */
        const val OWN = "open-svpflow:"
        /** How Rust code says that it gave up; the reason stands in the line after it. */
        const val PANIC = "panicked at"
        /** A longer line is cut here. */
        const val LONGEST = 300

        /** Whether the [n]th line is worth a line in Android's log: all of the first 200, then every 50th. */
        fun worthWriting(n: Int): Boolean = n <= 200 || n % 50 == 0
    }
}

/**
 * Sends the process's error output through a pipe to a small thread that hands the engine's lines on. On Android an
 * app's error output leads nowhere, so nothing is taken from anybody. The engine never waits for this: the thread does
 * nothing but read, and should it ever end, the error output leads nowhere again, so that the pipe can't fill.
 */
internal object EngineErrorOutput {
    private var started = false
    private val words = EngineWords()

    /** Lines of other writers in the process: counted, never repeated. */
    val others: Int get() = words.others

    /** Once per process, and never an error: where it can't be done, the engine's lines stay unread as before. */
    @Synchronized
    fun start(onLine: (String) -> Unit) {
        if (started) return
        started = true
        runCatching {
            // The error output as it is now, to put it back. (Java's FileDescriptor.err is a copy made at the process's start, not the output itself.)
            val before = android.os.ParcelFileDescriptor.fromFd(OsConstants.STDERR_FILENO)
            val pipe = Os.pipe()
            val reader = Thread({
                try {
                    FileInputStream(pipe[0]).use { input ->
                        val bytes = ByteArray(4096)
                        while (true) {
                            val length = input.read(bytes)
                            if (length < 0) break
                            words.feed(bytes, length).forEach { runCatching { onLine(it) } }
                        }
                    }
                } catch (e: Throwable) {
                    android.util.Log.w(SmoothLog.TAG, "${SmoothLog.WORD} engine-words ended: $e")
                } finally {
                    runCatching { Os.dup2(before.fileDescriptor, OsConstants.STDERR_FILENO) }
                }
            }, "SkyWing-engine-words").apply { isDaemon = true }
            Os.dup2(pipe[1], OsConstants.STDERR_FILENO)
            Os.close(pipe[1])
            // From here on somebody has to read. If the reader can't start, the error output leads nowhere again at once.
            try { reader.start() } catch (e: Throwable) { runCatching { Os.dup2(before.fileDescriptor, OsConstants.STDERR_FILENO) }; throw e }
        }.onFailure { android.util.Log.w(SmoothLog.TAG, "${SmoothLog.WORD} engine-words unavailable: $it") }
    }
}
