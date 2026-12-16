package com.deepak.videolibrary.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The admin password kept sealed on the phone (Build 2, design 5.2), with software keys in place of the Keystore. */
class SavedAdminPasswordTest {
    private val keys = SoftwareKeys()
    private val store = MemoryStore()
    private val saved = SavedAdminPassword(keys, store)

    private fun save(password: String) = assertTrue(saved.finishSave(saved.startSave()!!, password.toCharArray()))

    private fun read(): String? = (saved.startRead() as? ReadStart.Ready)?.let { saved.finishRead(it.cipher) }?.let { String(it) }

    private fun assertGone() {
        assertEquals(ReadStart.Gone, saved.startRead())
        assertFalse(saved.isSaved())
        assertNull("the keys go too", keys.passwordKey())
        assertEquals("only said once", ReadStart.NothingSaved, saved.startRead())
    }

    @Test fun savesAndReadsBack() {
        save("pässwörd€")
        assertTrue(saved.isSaved())
        assertEquals("pässwörd€", read())
        assertEquals("a read keeps it", "pässwörd€", read())
    }

    @Test fun fileIsVersionIvCiphertext() {
        for ((enrolled, version) in listOf(true to 1, false to 2)) {
            keys.enrolled = enrolled
            save("pässwörd€")
            val bytes = store.bytes!!
            assertEquals(version, bytes[0].toInt())
            assertEquals(1 + 12 + "pässwörd€".toByteArray().size + 16, bytes.size)
            assertFalse("sealed", String(bytes, Charsets.UTF_8).contains("sswörd"))
        }
    }

    @Test fun everySaveMakesFreshKeys() {
        save("sample")
        val first = keys.passwordKey()
        save("other")
        assertEquals(2, keys.made)
        assertFalse(first == keys.passwordKey())
        assertEquals("other", read())
    }

    @Test fun startSaveForgetsTheOldCopyFirst() {
        save("sample")
        assertNotNull(saved.startSave())
        assertFalse(saved.isSaved())
        assertEquals(ReadStart.NothingSaved, saved.startRead())
    }

    @Test fun noKeysNoSave() {
        // As Android answers on a phone with no screen lock.
        keys.refusal = java.security.InvalidAlgorithmParameterException("sample")
        assertNull(saved.startSave())
        keys.refusal = java.security.ProviderException("sample")
        assertNull(saved.startSave())
        assertFalse(saved.isSaved())
    }

    @Test fun aSaveTheKeyRefusesLeavesNothing() {
        val start = saved.startSave()!!
        // The phone's key took one use already: the second one fails, as a key whose unlock was lost does.
        start.cipher.doFinal(ByteArray(1))
        assertFalse(saved.finishSave(start, "sample".toCharArray()))
        assertFalse(saved.isSaved())
        assertNull(keys.passwordKey())
    }

    @Test fun savingLeavesTheCallersPassword() {
        val password = "sample".toCharArray()
        assertTrue(saved.finishSave(saved.startSave()!!, password))
        assertEquals("sample", String(password))
    }

    @Test fun forgetDeletesKeysAndFile() {
        save("sample")
        saved.forget()
        assertNull(store.bytes)
        assertNull(keys.passwordKey())
        assertFalse(saved.isSaved())
    }

    @Test fun changedEnrolmentWipes() {
        save("sample")
        keys.checkValid = false
        assertGone()
    }

    @Test fun pinOnlyThenNewFingerprintWipes() {
        keys.enrolled = false
        save("sample")
        assertEquals("sample", read())
        keys.enrolled = true
        assertGone()
    }

    @Test fun missingKeyWipes() {
        keys.enrolled = false
        save("sample")
        keys.delete()
        assertGone()
    }

    @Test fun corruptFileWipes() {
        for (bytes in listOf(byteArrayOf(1, 2, 3), ByteArray(0), ByteArray(60) { 9 })) {
            save("sample")
            store.bytes = bytes
            assertGone()
        }
    }

    @Test fun tamperedFileWipes() {
        save("sample")
        store.bytes = store.bytes!!.also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        val start = saved.startRead() as ReadStart.Ready
        assertNull(saved.finishRead(start.cipher))
        assertFalse(saved.isSaved())
        assertNull(keys.passwordKey())
    }

    @Test fun nothingSavedIsNothingSaved() {
        assertFalse(saved.isSaved())
        assertEquals(ReadStart.NothingSaved, saved.startRead())
    }
}
