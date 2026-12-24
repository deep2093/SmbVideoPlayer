package com.deepak.videolibrary.player

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSourceException
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

/** What the drive's answers mean for a film that doesn't open (D-175). */
class DriveErrorsTest {
    private fun says(status: NtStatus) = SMBApiException(status.value, SMB2MessageCommandCode.SMB2_CREATE, null)

    @Test fun aFilmOrItsFolderIsGone() {
        assertTrue(says(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND).saysNoSuchFilm())
        assertTrue(says(NtStatus.STATUS_OBJECT_PATH_NOT_FOUND).saysNoSuchFilm())
        assertTrue("wrapped too", IOException(IOException(says(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND))).saysNoSuchFilm())
    }

    @Test fun anythingElseMayComeRight() {
        assertFalse(says(NtStatus.STATUS_ACCESS_DENIED).saysNoSuchFilm())
        assertFalse("the drive isn't there as a whole", says(NtStatus.STATUS_BAD_NETWORK_NAME).saysNoSuchFilm())
        assertFalse(SocketTimeoutException().saysNoSuchFilm())
    }

    @Test fun theWordsOnTheScreen() {
        assertEquals("This video is no longer on the drive. Refresh the library.", driveErrorText(IOException(says(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND))))
        assertEquals("Incorrect username or password.", driveErrorText(says(NtStatus.STATUS_LOGON_FAILURE)))
    }

    @Test fun thePlayerIsToldWhich() {
        val gone = says(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        val said = cantOpen(gone)
        assertEquals(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, (said as DataSourceException).reason)
        assertSame(gone, said.cause)
        val dropped = SocketTimeoutException()
        val other = cantOpen(dropped)
        assertFalse(other is DataSourceException)
        assertSame(dropped, other.cause)
    }
}
