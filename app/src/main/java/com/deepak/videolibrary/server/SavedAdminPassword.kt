package com.deepak.videolibrary.server

import com.skywing.client.android.ByteStore
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The phone's keys for the saved admin password (Build 2, design 4.3 and 4.4). The password key needs the fingerprint
 * or the phone's PIN for every use. The check key is only there to notice that the phone's fingerprints changed, which
 * a key that a PIN opens too would not.
 */
interface UnlockKeys {
    /** New keys in place of any old ones, the check key only [withCheck]; the password key. Throws when the phone can't make them. */
    fun makeKeys(withCheck: Boolean): SecretKey

    /** The password key; null when it is gone or can't be read. */
    fun passwordKey(): SecretKey?

    /** False when the fingerprints changed since [makeKeys], or there is no check key. */
    fun checkKeyValid(): Boolean

    /** Whether a fingerprint (or a face Android rates as strong) is set up on the phone now. */
    fun strongBiometricEnrolled(): Boolean

    fun delete()
}

/** A save waiting for the phone's yes: [cipher] seals once that is given. */
class SaveStart(val cipher: Cipher, val withCheck: Boolean)

/** What using the saved password starts with. */
sealed interface ReadStart {
    /** [cipher] opens the password once the phone says yes. */
    class Ready(val cipher: Cipher) : ReadStart

    /** There was one, but the fingerprints or the screen lock changed or the file is damaged: it is forgotten now. */
    data object Gone : ReadStart

    data object NothingSaved : ReadStart
}

/**
 * The server's admin password on this phone, sealed with [keys] (Build 2, design 5.2; the owner's choice, against
 * D-040). One file: a version byte (1 = with the check key, 2 = saved with a PIN only), the 12-byte IV, the password
 * in UTF-8 sealed with AES-GCM. Anything wrong with it means forget it: the password can always be typed.
 */
class SavedAdminPassword(private val keys: UnlockKeys, private val store: ByteStore) {
    fun isSaved(): Boolean = stored() != null

    /** Forgets the old copy, then makes new keys. Null when the phone can't (no screen lock, for one). */
    fun startSave(): SaveStart? {
        forget()
        return try {
            val withCheck = keys.strongBiometricEnrolled()
            val key = keys.makeKeys(withCheck)
            SaveStart(Cipher.getInstance(AES_GCM).apply { init(Cipher.ENCRYPT_MODE, key) }, withCheck)
        } catch (e: Exception) {
            forget()
            null
        }
    }

    /** Seals and keeps [password] with the cipher the phone said yes to; false when that failed and nothing is kept. */
    fun finishSave(start: SaveStart, password: CharArray): Boolean = try {
        val plain = utf8Bytes(password)
        val sealed = try {
            start.cipher.doFinal(plain)
        } finally {
            plain.fill(0)
        }
        val iv = start.cipher.iv
        check(iv.size == IV_BYTES)
        store.write(byteArrayOf(if (start.withCheck) WITH_CHECK else PIN_ONLY) + iv + sealed)
        true
    } catch (e: Exception) {
        forget()
        false
    }

    fun startRead(): ReadStart {
        val bytes = stored() ?: return ReadStart.NothingSaved
        val cipher = try {
            openWith(bytes)
        } catch (e: Exception) {
            null
        }
        if (cipher != null) return ReadStart.Ready(cipher)
        forget()
        return ReadStart.Gone
    }

    /** The password, for the caller to wipe; null when the file or the key did not give it up, and then it is forgotten. */
    fun finishRead(cipher: Cipher): CharArray? = try {
        val bytes = stored()!!
        val plain = cipher.doFinal(bytes, HEAD_BYTES, bytes.size - HEAD_BYTES)
        try {
            utf8Chars(plain)
        } finally {
            plain.fill(0)
        }
    } catch (e: Exception) {
        forget()
        null
    }

    fun forget() {
        runCatching { keys.delete() }
        runCatching { store.clear() }
    }

    private fun stored(): ByteArray? = runCatching { store.read() }.getOrNull()

    /** The cipher that opens [bytes], or null when they must not or can't be opened any more. */
    private fun openWith(bytes: ByteArray): Cipher? {
        if (bytes.size < HEAD_BYTES + TAG_BITS / 8) return null
        val stillTheSamePhone = when (bytes[0]) {
            WITH_CHECK -> keys.checkKeyValid()
            // Saved when no fingerprint was set up: one that is there now was added since.
            PIN_ONLY -> !keys.strongBiometricEnrolled()
            else -> false
        }
        if (!stillTheSamePhone) return null
        val key = keys.passwordKey() ?: return null
        return Cipher.getInstance(AES_GCM).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 1, IV_BYTES)) }
    }

    private companion object {
        const val AES_GCM = "AES/GCM/NoPadding"
        const val WITH_CHECK: Byte = 1
        const val PIN_ONLY: Byte = 2
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val HEAD_BYTES = 1 + IV_BYTES
    }
}
