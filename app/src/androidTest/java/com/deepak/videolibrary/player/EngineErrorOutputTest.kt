package com.deepak.videolibrary.player

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.OsConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * What is written to the process's error output, as the smoothing engine does, arrives as lines; and whoever writes
 * there is never held up. On a real process of Android, which the PC's own tests can't show.
 */
class EngineErrorOutputTest {
    /**
     * Writes to the process's error output itself, as native code does. (Java's FileDescriptor.err is a copy made at the
     * process's start and leads past any later change.)
     */
    private fun write(text: String) =
        ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.fromFd(OsConstants.STDERR_FILENO)).use { it.write(text.toByteArray()) }

    @Test fun theEnginesLineArrivesAndSomebodyElsesDoesNot() {
        EngineErrorOutput.start { lines.add(it) }
        val othersBefore = EngineErrorOutput.others
        write("somebody else's line\nopen-svpflow: a line for the test\n")
        assertEquals("open-svpflow: a line for the test", lines.poll(5, TimeUnit.SECONDS))
        assertEquals(othersBefore + 1, EngineErrorOutput.others)
        assertNull(lines.poll(300, TimeUnit.MILLISECONDS))
    }

    /** A pipe holds 64 KB. Two megabytes written in one go only get through if somebody keeps reading. */
    @Test fun aWriterIsNotHeldUp() {
        EngineErrorOutput.start { lines.add(it) }
        val othersBefore = EngineErrorOutput.others
        val line = "a line of somebody else, sixty-four bytes long with its line end.\n"
        val start = SystemClock.elapsedRealtime()
        val writer = Thread { write(line.repeat(32_000)) }.apply { start() }
        writer.join(20_000)
        assertTrue("the writer still waits after 20 s", !writer.isAlive)
        val end = SystemClock.elapsedRealtime() + 5_000
        while (EngineErrorOutput.others < othersBefore + 32_000 && SystemClock.elapsedRealtime() < end) Thread.sleep(20)
        assertEquals(othersBefore + 32_000, EngineErrorOutput.others)
        assertTrue("it took ${SystemClock.elapsedRealtime() - start} ms", SystemClock.elapsedRealtime() - start < 25_000)
    }

    private companion object {
        /** One for the whole process: the first start decides who is told. */
        val lines = LinkedBlockingQueue<String>()
    }
}
