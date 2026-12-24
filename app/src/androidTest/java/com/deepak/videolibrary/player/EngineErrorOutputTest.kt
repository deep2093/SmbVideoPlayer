package com.deepak.videolibrary.player

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * What is written to the process's error output, as the smoothing engine does, arrives as lines while smoothing is on;
 * whoever writes there is never held up; and when smoothing ends, the error output leads where it led before. On a real
 * process of Android, which the PC's own tests can't show.
 */
class EngineErrorOutputTest {
    private val lines = LinkedBlockingQueue<String>()

    /**
     * Writes to the process's error output itself, as native code does. (Java's FileDescriptor.err is a copy made at the
     * process's start and leads past any later change.)
     */
    private fun write(text: String) =
        ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.fromFd(OsConstants.STDERR_FILENO)).use { it.write(text.toByteArray()) }

    private fun leadsTo(): String = Os.readlink("/proc/self/fd/${OsConstants.STDERR_FILENO}")
    private fun openFiles(): Int = File("/proc/self/fd").list()?.size ?: 0
    private fun start() = EngineErrorOutput.start { lines.add(it) }

    /** Ending more often than it was begun does nothing. */
    @After fun end() = repeat(4) { EngineErrorOutput.stop() }

    @Test fun theEnginesLineArrivesAndSomebodyElsesDoesNot() {
        start()
        val othersBefore = EngineErrorOutput.others
        write("somebody else's line\nopen-svpflow: a line for the test\n")
        assertEquals("open-svpflow: a line for the test", lines.poll(5, TimeUnit.SECONDS))
        assertEquals(othersBefore + 1, EngineErrorOutput.others)
        assertNull(lines.poll(300, TimeUnit.MILLISECONDS))
    }

    /** A pipe holds 64 KB. Two megabytes written in one go only get through if somebody keeps reading. */
    @Test fun aWriterIsNotHeldUp() {
        start()
        val othersBefore = EngineErrorOutput.others
        val line = "a line of somebody else, sixty-four bytes long with its line end.\n"
        val writer = Thread { write(line.repeat(32_000)) }.apply { start() }
        writer.join(20_000)
        assertTrue("the writer still waits after 20 s", !writer.isAlive)
        val end = SystemClock.elapsedRealtime() + 5_000
        while (EngineErrorOutput.others < othersBefore + 32_000 && SystemClock.elapsedRealtime() < end) Thread.sleep(20)
        assertEquals(othersBefore + 32_000, EngineErrorOutput.others)
    }

    @Test fun whenSmoothingEndsTheErrorOutputLeadsWhereItLedBefore() {
        val before = leadsTo()
        start()
        assertNotEquals(before, leadsTo())
        EngineErrorOutput.stop()
        assertEquals(before, leadsTo())
        write("open-svpflow: nobody reads this any more\n")
        assertNull(lines.poll(300, TimeUnit.MILLISECONDS))
    }

    @Test fun itBeginsAgainAfterAnEnd() {
        start(); EngineErrorOutput.stop()
        start()
        write("open-svpflow: the second time\n")
        assertEquals("open-svpflow: the second time", lines.poll(5, TimeUnit.SECONDS))
    }

    /** Two players' screens can overlap for a moment: the one that leaves must not end it for the one that stays. */
    @Test fun twoUsersEndItOnlyTogether() {
        val before = leadsTo()
        start(); start()
        EngineErrorOutput.stop()
        write("open-svpflow: one user is left\n")
        assertEquals("open-svpflow: one user is left", lines.poll(5, TimeUnit.SECONDS))
        EngineErrorOutput.stop()
        assertEquals(before, leadsTo())
    }

    @Test fun manyBeginningsAndEndsLeaveNothingOpen() {
        start(); EngineErrorOutput.stop()
        Thread.sleep(300)
        val before = openFiles()
        repeat(50) { start(); EngineErrorOutput.stop() }
        val end = SystemClock.elapsedRealtime() + 5_000
        while (openFiles() > before + 2 && SystemClock.elapsedRealtime() < end) Thread.sleep(50) // the readers end by themselves
        assertTrue("${openFiles()} files open, $before before", openFiles() <= before + 2)
    }
}
