package com.deepak.videolibrary.ui

import com.deepak.videolibrary.SavedSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The row in Settings that checks what the device can do: what it says. The check opens the engine for a short time
 * only, so it promises no more than that: a size above the one the device starts at can still get it too warm.
 */
class DeviceCheckTest {
    private val phone = 1
    private val tablet = 2
    private fun words(answer: String?, start: Int, on: String? = "26 Dec 2026") = deviceCheckWords(answer, on, start)

    @Test fun beforeTheFirstCheckItSaysWhatItTakes() =
        assertEquals("Not checked yet. It takes about a minute.", words(null, phone, on = null))

    @Test fun aSizeTheDeviceStartsAtIsSaidPlainly() {
        assertEquals("Checked on 26 Dec 2026: this device kept up with 900p.", words("1|900p is the highest level that kept up", phone))
        assertEquals("Checked on 26 Dec 2026: this device kept up with 1080p.", words("2|1080p is the highest level that kept up", tablet))
        assertEquals("Checked on 26 Dec 2026: this device kept up with 900p.", words("1|900p is the highest level that kept up", tablet))
    }

    @Test fun aLargerSizeIsNoPromise() {
        assertEquals("Checked on 26 Dec 2026: this device kept up with 900p, and for a short time with 1080p. You can pick that yourself, but the device can get too warm for it.",
            words("2|1080p is the highest level that kept up", phone))
        assertEquals("Checked on 26 Dec 2026: this device kept up with 1080p, and for a short time with 1440p. You can pick that yourself, but the device can get too warm for it.",
            words("3|1440p is the highest level that kept up", tablet))
    }

    /** 720p itself is never measured. */
    @Test fun whereEven900pWasTooMuchItSaysThat() = assertEquals("Checked on 26 Dec 2026: 900p was too much for this device, so it works in 720p.",
        words("0|720p is the highest level that kept up · level=1 900p FAIL · flat out 50 fps", phone))

    @Test fun anAnswerWithoutADateIsShownWithoutOne() =
        assertEquals("This device kept up with 900p.", words("1|900p is the highest level that kept up", phone, on = null))

    /** The check's own lines are for its log; the page says the size that is being tried. */
    @Test fun whileItRunsItSaysTheSizeItTries() {
        val first = deviceCheckProgress("starting…", before = "")
        assertEquals("Starting… Keep this page open.", first)
        val second = deviceCheckProgress("testing 900p (1600x900)", first)
        assertEquals("Trying 900p… Keep this page open.", second)
        assertEquals("a line of numbers changes nothing", second, deviceCheckProgress("level=1 900p PASS · flat out 90 fps", second))
        assertEquals("Trying 1080p… Keep this page open.", deviceCheckProgress("testing 1080p (1920x1080)", second))
    }

    @Test fun theDayOfTheCheckIsKeptWithItsAnswer() {
        val prefs = SavedSettings()
        assertNull(GpuQualityStore.checkedAt(prefs))
        GpuQualityStore.save(prefs, "1|900p is the highest level that kept up", nowMs = 1_790_000_000_000)
        assertEquals(1_790_000_000_000, GpuQualityStore.checkedAt(prefs))
        assertEquals("1|900p is the highest level that kept up", GpuQualityStore.read(prefs))
    }

    /** It stands with the smoothing's own choices, and nowhere a second time. */
    @Test fun searchFindsItOnThePlayersPage() {
        assertEquals(listOf(SettingsSearchEntry("Check what this device can do", "Player")), searchSettings("what this device can"))
        assertTrue(searchSettings("quality check").isEmpty())
    }
}
