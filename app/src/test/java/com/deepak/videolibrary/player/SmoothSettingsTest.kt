package com.deepak.videolibrary.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** What smoothing is set to on this device, as the head of the playback report and one line of Android's log say it. */
class SmoothSettingsTest {
    private val settings = SmoothSettings(
        on = true, quality = 3, powerMode = 2, hdrTest = true,
        check = "2|1080p is the highest level that kept up · level=2 1080p PASS 61.2 fps | level=3 1440p FAIL 48.0 fps",
        gpuGivenUp = false, stalls = 1,
    )

    @Test fun theReportsHeadSaysWhatIsChosenAndWhatTheDeviceCheckStored() = assertEquals(
        listOf(
            "Smoothing: on; quality 1440p; power mode Quality; Smooth HDR (test) on",
            "Device check: allows up to 1080p. Stored: 2|1080p is the highest level that kept up · level=2 1080p PASS 61.2 fps | level=3 1440p FAIL 48.0 fps",
            "Graphics chip given up for this version: no; stalls counted: 1",
        ),
        settings.reportLines(),
    )

    @Test fun aDeviceThatWasNeverCheckedSaysSo() = assertEquals(
        "Device check: not run yet (1080p is allowed until then)",
        settings.copy(check = null).reportLines()[1],
    )

    @Test fun theOtherChoicesHaveTheirNames() = assertEquals(
        "Smoothing: off; quality 720p; power mode Battery; Smooth HDR (test) off",
        settings.copy(on = false, quality = 0, powerMode = 0, hdrTest = false).reportLines()[0],
    )

    @Test fun aStoredAnswerThatIsNoLevelIsShownAsItIs() = assertEquals(
        "Device check: stored answer not understood. Stored: something else",
        settings.copy(check = "something else").reportLines()[1],
    )

    /** For Android's log only the numbers: the stored answer's own words stay in the report. */
    @Test fun theLogLineCarriesTheNumbers() {
        assertEquals("Smooth60 settings v=1 on=1 quality=3 powerMode=2 hdrTest=1 checked=2 gpuGivenUp=0 stalls=1", settings.line())
        assertEquals("Smooth60 settings v=1 on=1 quality=3 powerMode=2 hdrTest=1 checked=- gpuGivenUp=1 stalls=1", settings.copy(check = null, gpuGivenUp = true).line())
    }
}
