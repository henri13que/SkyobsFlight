package com.skyguard.flight

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object SecretValueCipher {
    private const val PREFIX = "enc:v1:"

    fun encrypt(value: String, key: SecretKey): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ciphertext = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        return PREFIX + Base64.getEncoder().encodeToString(cipher.iv) + ":" +
            Base64.getEncoder().encodeToString(ciphertext)
    }

    fun decrypt(value: String, key: SecretKey): String {
        require(value.startsWith(PREFIX))
        val parts = value.removePrefix(PREFIX).split(':', limit = 2)
        require(parts.size == 2)
        val iv = Base64.getDecoder().decode(parts[0])
        val ciphertext = Base64.getDecoder().decode(parts[1])
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }

    internal fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX)
}

internal class ApiSecretStorage(private val preferences: SharedPreferences) {
    private var cachedSecretKey: SecretKey? = null
    // Never cache failures. A new ciphertext (including edits by a worker) invalidates the entry.
    private val decoded = mutableMapOf<String, Pair<String, String>>()

    @Synchronized
    fun get(key: String): String {
        val stored = preferences.getString(key, null).orEmpty()
        if (stored.isBlank()) {
            decoded.remove(key)
            return ""
        }
        decoded[key]?.takeIf { it.first == stored }?.let { return it.second }
        val secretKey = secretKey()
        if (SecretValueCipher.isEncrypted(stored)) {
            val value = runCatching { SecretValueCipher.decrypt(stored, secretKey) }.getOrNull() ?: return ""
            decoded[key] = stored to value
            return value
        }
        val encrypted = SecretValueCipher.encrypt(stored, secretKey)
        check(preferences.edit().putString(key, encrypted).commit())
        return stored
    }

    @Synchronized
    fun put(editor: SharedPreferences.Editor, key: String, value: String) {
        decoded.remove(key)
        val clean = value.trim()
        editor.putString(key, if (clean.isBlank()) "" else SecretValueCipher.encrypt(clean, secretKey()))
    }

    private fun secretKey(): SecretKey {
        cachedSecretKey?.let { return it }
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let {
            cachedSecretKey = it
            return it
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey().also { cachedSecretKey = it }
    }

    private companion object {
        const val KEY_ALIAS = "skyguard_api_secrets_v1"
    }
}
