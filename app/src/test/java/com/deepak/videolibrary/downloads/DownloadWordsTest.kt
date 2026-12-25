package com.deepak.videolibrary.downloads

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the app says of films that are to come in: while they may not come in over the network of the moment, they wait. */
class DownloadWordsTest {
    /** With the choice "only over Wi-Fi" off, or on Wi-Fi, not a letter differs from before. */
    @Test fun whileFilmsMayComeInTheWordsAreAsTheyWere() {
        assertEquals("Downloading files" to "1 downloading", DownloadWords.strip(1, mayDownload = true))
        assertEquals("Downloading files" to "3 downloading", DownloadWords.strip(3, mayDownload = true))
        assertEquals(
            "Downloading 1 file to Download/SkyWing. Tap the download button at the top to see progress.",
            DownloadWords.queued(1, "SkyWing", mayDownload = true),
        )
        assertEquals(
            "Downloading 2 files to Download/SkyWing. Tap the download button at the top to see progress.",
            DownloadWords.queued(2, "SkyWing", mayDownload = true),
        )
    }

    @Test fun whileTheyWaitForWifiTheStripSaysSo() {
        assertEquals("Downloads" to "Waiting for Wi-Fi", DownloadWords.strip(1, mayDownload = false))
        assertEquals("Downloads" to "Waiting for Wi-Fi", DownloadWords.strip(4, mayDownload = false))
    }

    @Test fun whileTheyWaitForWifiTheMessageAfterATapSaysSo() {
        assertEquals("1 file waits for Wi-Fi and is then saved to Download/SkyWing.", DownloadWords.queued(1, "SkyWing", mayDownload = false))
        assertEquals("3 files wait for Wi-Fi and are then saved to Download/SkyWing.", DownloadWords.queued(3, "SkyWing", mayDownload = false))
    }
}
