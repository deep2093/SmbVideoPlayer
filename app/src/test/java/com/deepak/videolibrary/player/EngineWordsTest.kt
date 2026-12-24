package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The engine writes its few messages to the process's error output. They come as bytes in any pieces; its own lines are
 * handed on, and lines of anybody else in the process are only counted: they could name a film or an address.
 */
class EngineWordsTest {
    private val words = EngineWords()
    private fun feed(text: String): List<String> = text.toByteArray().let { words.feed(it, it.size) }

    @Test fun aWholeLineOfTheEngineIsHandedOn() =
        assertEquals(listOf("open-svpflow: GPU renderer active on Mali-G715"), feed("open-svpflow: GPU renderer active on Mali-G715\n"))

    @Test fun aLineThatComesInTwoPiecesIsOneLine() {
        assertEquals(emptyList<String>(), feed("open-svpflow: not enough GPU mem"))
        assertEquals(listOf("open-svpflow: not enough GPU memory, using the CPU render"), feed("ory, using the CPU render\n"))
    }

    @Test fun twoLinesInOnePieceAreTwo() = assertEquals(
        listOf("open-svpflow: GPU render failed, using the CPU render", "open-svpflow: not enough GPU memory, using the CPU render"),
        feed("open-svpflow: GPU render failed, using the CPU render\r\nopen-svpflow: not enough GPU memory, using the CPU render\n"),
    )

    @Test fun somebodyElsesLineIsCountedAndNotRepeated() {
        assertEquals(emptyList<String>(), feed("opening /storage/films/a film.mkv failed\nand another line\n"))
        assertEquals(2, words.others)
    }

    /**
     * When the engine's own code gives up, it says where in one line and why in the next. Only the place is handed on, as
     * file and line: the path before it belongs to the machine that built the engine, and the next line could be anybody's.
     */
    @Test fun whenTheEnginesCodeGivesUpOnlyThePlaceIsHandedOn() {
        val said = feed("thread 'worker' (4711) panicked at /home/builder/open-svpflow/crates/svpflow2/src/gpu.rs:962:17:\ncalled `Option::unwrap()` on a `None` value\n")
        assertEquals(listOf("open-svpflow: panicked at gpu.rs:962:17"), said)
        assertEquals(1, words.others)
    }

    @Test fun aPlaceWithoutAPathOrWithWindowsPathsIsCutTheSameWay() {
        assertEquals(listOf("open-svpflow: panicked at lib.rs:7:1"), feed("thread 'main' panicked at lib.rs:7:1:\n"))
        assertEquals(listOf("open-svpflow: panicked at gpu.rs:5:9"), feed("thread 'x' panicked at C:\\Users\\somebody\\src\\gpu.rs:5:9:\n"))
    }

    /** Somebody else's line that only holds those words names no place in Rust code: it is counted like any other. */
    @Test fun thoseWordsWithoutAPlaceInTheCodeAreSomebodyElses() {
        assertEquals(emptyList<String>(), feed("something panicked at a film name here.mkv:12\n"))
        assertEquals(1, words.others)
    }

    @Test fun aLineWithoutAnEndStaysSmallAndIsCutShort() {
        val long = "open-svpflow: " + "x".repeat(100_000)
        assertEquals(emptyList<String>(), feed(long))
        assertEquals(true, words.held <= EngineWords.LONGEST)
        val said = feed("\n")
        assertEquals(1, said.size)
        assertEquals(EngineWords.LONGEST, said[0].length)
        assertEquals(listOf("open-svpflow: next"), feed("open-svpflow: next\n"))
    }

    @Test fun emptyLinesAreNothing() {
        assertEquals(emptyList<String>(), feed("\n\r\n\n"))
        assertEquals(0, words.others)
    }

    @Test fun bytesThatAreNoTextDoNoHarm() {
        val bytes = byteArrayOf(-1, -2, 0, 10) + "open-svpflow: still here\n".toByteArray()
        assertEquals(listOf("open-svpflow: still here"), words.feed(bytes, bytes.size))
        assertEquals(1, words.others)
    }

    @Test fun onlyTheGivenLengthIsRead() {
        val bytes = "open-svpflow: one\nopen-svpflow: two\n".toByteArray()
        assertEquals(listOf("open-svpflow: one"), words.feed(bytes, 18))
    }

    /** A flood must not fill Android's log: after the first 200 lines only every 50th is written. */
    @Test fun aFloodIsThinnedOut() {
        assertEquals(true, EngineWords.worthWriting(1))
        assertEquals(true, EngineWords.worthWriting(200))
        assertEquals(false, EngineWords.worthWriting(201))
        assertEquals(true, EngineWords.worthWriting(250))
    }
}
