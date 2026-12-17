package com.deepak.videolibrary.server

import com.skywing.client.android.ByteStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Plain software AES keys in place of the phone's Keystore (Build 2). */
internal class SoftwareKeys(var enrolled: Boolean = true) : UnlockKeys {
    /** False: a fingerprint was added or all were removed since the keys were made. */
    var checkValid = true

    /** What making keys throws: a phone without a screen lock, for one. */
    var refusal: Exception? = null

    /** How often keys were made. */
    var made = 0
        private set
    private var password: SecretKey? = null
    private var check = false

    override fun makeKeys(withCheck: Boolean): SecretKey {
        delete()
        refusal?.let { throw it }
        made++
        check = withCheck
        return KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { password = it }
    }

    override fun passwordKey(): SecretKey? = password

    override fun checkKeyValid(): Boolean = check && checkValid

    override fun strongBiometricEnrolled(): Boolean = enrolled

    override fun delete() {
        password = null
        check = false
    }
}

internal class MemoryStore : ByteStore {
    var bytes: ByteArray? = null

    override fun read(): ByteArray? = bytes?.copyOf()

    override fun write(bytes: ByteArray) {
        this.bytes = bytes.copyOf()
    }

    override fun clear() {
        bytes = null
    }
}
