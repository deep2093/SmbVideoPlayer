package com.deepak.videolibrary.server

import android.app.KeyguardManager
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Fingerprint or PIN unlock on a phone with no screen lock, as the test emulator is (Build 2, design 5.2). */
class UnlockAvailabilityTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.cacheDir, "unlock-test-${System.nanoTime()}.bin")
    private val keys = KeystoreUnlockKeys(context, "unlock-test")

    @Before fun onlyWithoutAScreenLock() =
        assumeFalse("this device has a screen lock", context.getSystemService(KeyguardManager::class.java).isDeviceSecure)

    @After fun clean() {
        keys.delete()
        file.delete()
    }

    @Test fun availabilityMatchesThisEmulator() {
        val expected = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) UnlockAvailability.NEEDS_ANDROID_11 else UnlockAvailability.NO_SCREEN_LOCK
        assertEquals(expected, unlockAvailability(context))
        assertFalse(keys.strongBiometricEnrolled())
    }

    /** Android makes no such key on a phone with no screen lock: the app says "not saved", it doesn't stop. */
    @Test fun savingWithoutAScreenLockFailsQuietly() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        val saved = SavedAdminPassword(keys, FileByteStore(file))
        assertNull(saved.startSave())
        assertFalse(saved.isSaved())
        assertNull(keys.passwordKey())
        assertFalse(keys.checkKeyValid())
    }
}
