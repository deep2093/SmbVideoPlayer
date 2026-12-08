package com.deepak.videolibrary.server

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.skywing.client.connect.ServerProfile
import com.skywing.client.skywing.PathMapping
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File

class ServerStoresTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("server-stores-test", Context.MODE_PRIVATE)
    private val profile = ServerProfile("server-1", "192.168.1.10", 8097, "sample-name.example", 443, "CA", "device-1", "CERT")
    private val attachment = Attachment(PathMapping("USB", ""), 1_234L, importDone = false, deviceName = "Sample tablet")

    @Before fun clean() {
        prefs.edit().clear().commit()
    }

    @Test fun profileRoundTrips() {
        AttachmentStore(prefs).profiles.write(profile)
        assertEquals(profile, AttachmentStore(prefs).profiles.read())
    }

    @Test fun attachmentRoundTrips() {
        assertNull(AttachmentStore(prefs).read())
        AttachmentStore(prefs).write(attachment)
        assertEquals(attachment, AttachmentStore(prefs).read())
        AttachmentStore(prefs).write(attachment.copy(importDone = true))
        assertEquals(attachment.copy(importDone = true), AttachmentStore(prefs).read())
    }

    @Test fun pairedButNotAttachedHasAProfileOnly() {
        AttachmentStore(prefs).profiles.write(profile)
        assertNull(AttachmentStore(prefs).read())
    }

    @Test fun clearForgetsBoth() {
        val store = AttachmentStore(prefs)
        store.profiles.write(profile)
        store.write(attachment)
        store.clear()
        assertNull(AttachmentStore(prefs).read())
        assertNull(AttachmentStore(prefs).profiles.read())
    }

    @Test fun byteStoreSurvivesARestart() {
        val file = File(context.filesDir, "server-stores-test/server-token.bin")
        file.parentFile?.deleteRecursively()
        val bytes = byteArrayOf(1, 2, 3, 4, 5)
        assertNull(FileByteStore(file).read())
        FileByteStore(file).write(bytes)
        assertArrayEquals(bytes, FileByteStore(file).read())
        FileByteStore(file).write(byteArrayOf(9))
        assertArrayEquals(byteArrayOf(9), FileByteStore(file).read())
        FileByteStore(file).clear()
        assertNull(FileByteStore(file).read())
    }

    @Test fun noOutsideNameInToString() {
        val store = AttachmentStore(prefs)
        store.profiles.write(profile)
        store.write(attachment)
        assertFalse(store.read().toString().contains("sample-name"))
        assertFalse(store.toString().contains("sample-name"))
        assertFalse(store.profiles.toString().contains("sample-name"))
    }
}
