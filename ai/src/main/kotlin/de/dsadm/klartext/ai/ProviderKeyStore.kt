package de.dsadm.klartext.ai

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API keys per provider, encrypted with an AES-GCM key that never leaves the Android
 * Keystore. IV and ciphertext sit in a private SharedPreferences file, which backup must
 * exclude (the Keystore key does not move to a new device). Keys are never logged.
 */
class ProviderKeyStore(context: Context) : KeyVault {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    /** The stored key, or null when none is stored or it can no longer be decrypted. */
    override fun get(kind: ProviderKind): String? {
        val stored = prefs.getString(kind.name, null) ?: return null
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            // Keystore key gone or replaced (e.g. restored data): the entry is useless.
            clear(kind)
            null
        } catch (_: IllegalArgumentException) {
            clear(kind)
            null
        }
    }

    /** Stores [key] trimmed; a blank key removes the entry. */
    override fun set(kind: ProviderKind, key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return clear(kind)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        check(iv.size == IV_BYTES)
        val sealed = iv + cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(kind.name, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    override fun clear(kind: ProviderKind) {
        prefs.edit().remove(kind.name).apply()
    }

    /** Whether a key is stored. Cheap: does not decrypt, so a key that later fails to decrypt still counts. */
    override fun has(kind: ProviderKind): Boolean = prefs.contains(kind.name)

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        /** File name for the app's backup rules (`sharedpref` domain, `<name>.xml`). */
        const val PREFS_FILE = "klartext_provider_keys"
        private const val KEY_ALIAS = "klartext_provider_keys"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
    }
}
