package com.deepak.videolibrary.server

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** The saved admin password's keys, one pair per attached library. A library's id is a hash, so no two names meet. */
fun passwordAlias(libraryId: String) = "skywing-admin-$libraryId"

fun checkAlias(libraryId: String) = "skywing-admin-check-$libraryId"

/** What this phone offers now: Android 11 is the first that lets one key be opened by a finger or by the PIN. */
fun unlockAvailability(context: Context): UnlockAvailability {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return UnlockAvailability.NEEDS_ANDROID_11
    val either = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    return when {
        context.canAuthenticate(either) -> UnlockAvailability.READY
        // Its own answer for "no" does not say whether a screen lock is what is missing.
        context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == false -> UnlockAvailability.NO_SCREEN_LOCK
        else -> UnlockAvailability.UNAVAILABLE
    }
}

@RequiresApi(Build.VERSION_CODES.R)
private fun Context.canAuthenticate(authenticators: Int): Boolean =
    getSystemService(BiometricManager::class.java)?.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS

/**
 * [UnlockKeys] in the phone's Keystore (Build 2, design 5.2): the keys never leave it, and the password key answers
 * only after the fingerprint or the PIN, once per use. In the phone's separate security chip where it has one.
 */
class KeystoreUnlockKeys(private val context: Context, private val libraryId: String) : UnlockKeys {
    override fun makeKeys(withCheck: Boolean): SecretKey {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) throw IllegalStateException("Android 11 or newer")
        delete()
        if (withCheck) make(checkAlias(libraryId), KeyProperties.AUTH_BIOMETRIC_STRONG)
        return make(passwordAlias(libraryId), KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
    }

    override fun passwordKey(): SecretKey? = key(passwordAlias(libraryId))

    /** Android spoils a fingerprint-only key when a fingerprint is added or all are removed: it can't be used at all then. */
    override fun checkKeyValid(): Boolean = try {
        val key = key(checkAlias(libraryId))
        if (key != null) Cipher.getInstance("AES/GCM/NoPadding").init(Cipher.ENCRYPT_MODE, key)
        key != null
    } catch (e: Exception) {
        false
    }

    override fun strongBiometricEnrolled(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && context.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)

    override fun delete() {
        val store = keyStore()
        store.deleteEntry(passwordAlias(libraryId))
        store.deleteEntry(checkAlias(libraryId))
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun make(alias: String, opensWith: Int): SecretKey {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)) return generate(alias, opensWith, chip = false)
        return try {
            generate(alias, opensWith, chip = true)
        } catch (e: ProviderException) { // StrongBoxUnavailableException is one
            generate(alias, opensWith, chip = false)
        } catch (e: KeyStoreException) {
            generate(alias, opensWith, chip = false)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun generate(alias: String, opensWith: Int, chip: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true)
            // 0 seconds: every use asks.
            .setUserAuthenticationParameters(0, opensWith)
            .setInvalidatedByBiometricEnrollment(true)
            .setIsStrongBoxBacked(chip)
            .apply {
                // Before Android 15, unlocking the phone by a weak face unlock left such a key unusable (design 0.8).
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) setUnlockedDeviceRequired(true)
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply { init(spec) }.generateKey()
    }

    private fun key(alias: String): SecretKey? = runCatching { keyStore().getKey(alias, null) as? SecretKey }.getOrNull()

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
    }
}
