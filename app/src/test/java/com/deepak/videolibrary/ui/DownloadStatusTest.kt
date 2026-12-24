package com.deepak.videolibrary.ui

import com.deepak.videolibrary.downloads.DownloadItem
import org.junit.Assert.assertEquals
import org.junit.Test

/** The line under a file's name on the Downloads page. */
class DownloadStatusTest {
    private val item = DownloadItem(libraryId = "a", sourcePath = "Films/One.mkv", name = "One.mkv", targetFolder = "", size = 1_000)

    private fun says(item: DownloadItem, otherServer: Boolean = false, speed: Double? = null, waitsForWifi: Boolean = false) = downloadStatus(item, otherServer, speed, waitsForWifi) { "$it B" }

    /** D-172: a file that waits because nothing can go on says why. */
    @Test fun aStoppedFileSaysWhy() {
        val stopped = item.copy(error = "Incorrect username or password.")
        assertEquals("Stopped: Incorrect username or password.", says(stopped))
        assertEquals("Stopped: Incorrect username or password.", says(stopped.copy(bytesDone = 370)))
        assertEquals("Waiting for its server", says(stopped, otherServer = true))
    }

    /** D-214: on mobile data, with "Download films only over Wi-Fi" on. */
    @Test fun aFileThatWaitsForWifiSaysSo() {
        assertEquals("Waiting for Wi-Fi", says(item, waitsForWifi = true))
        assertEquals("Waiting for Wi-Fi · 37%", says(item.copy(bytesDone = 370), waitsForWifi = true))
        assertEquals("the job was closed in the middle", "Waiting for Wi-Fi · 37%", says(item.copy(status = DownloadItem.RUNNING, bytesDone = 370), waitsForWifi = true))
        assertEquals("Waiting for its server", says(item, otherServer = true, waitsForWifi = true))
        assertEquals("Stopped: Incorrect username or password.", says(item.copy(error = "Incorrect username or password."), waitsForWifi = true))
        assertEquals("Done · 1000 B", says(item.copy(status = DownloadItem.DONE, bytesDone = 1_000), waitsForWifi = true))
    }

    @Test fun theOtherLines() {
        assertEquals("Queued", says(item))
        assertEquals("Paused at 37%", says(item.copy(bytesDone = 370)))
        assertEquals("Starting…", says(item.copy(status = DownloadItem.RUNNING, size = 0)))
        assertEquals("37% · 370 B of 1000 B", says(item.copy(status = DownloadItem.RUNNING, bytesDone = 370)))
        assertEquals("Done · 1000 B", says(item.copy(status = DownloadItem.DONE, bytesDone = 1_000)))
        assertEquals("Failed: Access denied.", says(item.copy(status = DownloadItem.FAILED, error = "Access denied.")))
        assertEquals("Failed: unknown problem", says(item.copy(status = DownloadItem.FAILED)))
        assertEquals("Cancelled", says(item.copy(status = DownloadItem.CANCELLED)))
    }
}
