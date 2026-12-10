package com.deepak.videolibrary.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.IOException
import java.net.ConnectException

class SafeErrorTextTest {
    @Test
    fun outsideHostNeverAppears() {
        val text = safeErrorText("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED", ConnectException("failed to connect to sample-name.example"), fromServer = true)
        assertFalse(text.contains("sample-name"))
        assertEquals("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED (ConnectException)", text)
    }

    @Test
    fun smbErrorsKeepTodaysText() {
        assertEquals(
            "ERROR_CODE_IO_UNSPECIFIED: share gone",
            safeErrorText("ERROR_CODE_IO_UNSPECIFIED", IOException("share gone"), fromServer = false),
        )
    }

    @Test
    fun serverErrorNamesTheInnerCause() {
        val error = RuntimeException("Source error", ConnectException("failed to connect to sample-name.example"))
        assertEquals("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED (ConnectException)", safeErrorText("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED", error, fromServer = true))
    }

    @Test
    fun smbTextIsTheCauseMessageElseTheErrorMessage() {
        assertEquals("ERROR_CODE_IO_UNSPECIFIED: share gone", safeErrorText("ERROR_CODE_IO_UNSPECIFIED", RuntimeException("Source error", IOException("share gone")), fromServer = false))
        assertEquals("ERROR_CODE_IO_UNSPECIFIED: Source error", safeErrorText("ERROR_CODE_IO_UNSPECIFIED", RuntimeException("Source error", IOException()), fromServer = false))
    }
}
