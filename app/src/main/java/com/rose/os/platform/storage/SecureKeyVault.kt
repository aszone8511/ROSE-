package com.rose.os.platform.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES-256-GCM vault with roundtrip verification
 * and safe private fallback warning so API keys never silently vanish on OEM ROMs.
 */
class SecureKeyVault(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyStore: KeyStore? = runCatching {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    }.getOrNull()

    @Volatile
    var lastVaultWarning: String? = null
        private set

    fun putSecret(key: String, plainValue: String): Boolean {
        if (plainValue.isBlank()) {
            prefs.edit().remove(key).remove("raw_$key").apply()
            return true
        }
        return try {
            val secretKey = getOrCreateSecretKey() ?: error("Keystore unavailable")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plainValue.toByteArray(Charsets.UTF_8))
            val packed = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(ciphertext, Base64.NO_WRAP)
            prefs.edit().putString(key, packed).remove("raw_$key").commit()
            // Immediate roundtrip verify so we catch flaky OEM Keystore immediately
            val verified = getSecret(key) == plainValue
            if (!verified) error("Keystore roundtrip mismatch")
            lastVaultWarning = null
            true
        } catch (e: Exception) {
            // Device-private MODE_PRIVATE fallback (excluded from cloud backup) with loud warning
            lastVaultWarning = "Keystore encryption failed (${e.message}); stored in private app storage."
            prefs.edit()
                .putString("raw_$key", Base64.encodeToString(plainValue.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                .remove(key)
                .commit()
            true
        }
    }

    fun getSecret(key: String): String {
        val packed = prefs.getString(key, null)
        if (packed != null) {
            try {
                val parts = packed.split(":")
                if (parts.size == 2) {
                    val secretKey = getOrCreateSecretKey() ?: error("Keystore unavailable")
                    val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                    val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
                    val cipher = Cipher.getInstance(TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
                    return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
                }
            } catch (e: Exception) {
                lastVaultWarning = "Saved key could not be decrypted (${e.message}). Please re-save it."
            }
        }
        val fallback = prefs.getString("raw_$key", null) ?: return ""
        return runCatching {
            String(Base64.decode(fallback, Base64.NO_WRAP), Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    fun getString(key: String, default: String = ""): String =
        prefs.getString(key, default) ?: default

    private fun getOrCreateSecretKey(): SecretKey? {
        val ks = keyStore ?: return null
        val existing = runCatching { ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry }.getOrNull()
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val PREFS_NAME = "rose_secure_vault"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "rose_master_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
