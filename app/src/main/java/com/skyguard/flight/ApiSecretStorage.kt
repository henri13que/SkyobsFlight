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

internal sealed class SecretReadResult {
    data object Absent : SecretReadResult()
    data class Present(val value: String) : SecretReadResult()
    data object ReadError : SecretReadResult()
}

internal class ApiSecretStorage(
    private val preferences: SharedPreferences,
    private val keyProvider: (() -> SecretKey)? = null,
) {
    private var cachedSecretKey: SecretKey? = null
    // Never cache failures. A new ciphertext (including edits by a worker) invalidates the entry.
    private val decoded = mutableMapOf<String, Pair<String, String>>()

    /**
     * Reads a secret while distinguishing genuine absence ([SecretReadResult.Absent]) from a
     * transient Keystore/decryption/persistence failure ([SecretReadResult.ReadError]).
     * Never logs secret contents and never changes encryption format.
     */
    @Synchronized
    fun read(key: String): SecretReadResult {
        val stored = preferences.getString(key, null).orEmpty()
        if (stored.isBlank()) {
            decoded.remove(key)
            return SecretReadResult.Absent
        }
        decoded[key]?.takeIf { it.first == stored }?.let { return SecretReadResult.Present(it.second) }
        val secretKey = runCatching { secretKey() }.getOrNull() ?: return SecretReadResult.ReadError
        if (SecretValueCipher.isEncrypted(stored)) {
            val value = runCatching { SecretValueCipher.decrypt(stored, secretKey) }.getOrNull()
                ?: return SecretReadResult.ReadError
            decoded[key] = stored to value
            return SecretReadResult.Present(value)
        }
        val encrypted = runCatching { SecretValueCipher.encrypt(stored, secretKey) }.getOrNull()
            ?: return SecretReadResult.ReadError
        if (!runCatching { preferences.edit().putString(key, encrypted).commit() }.getOrDefault(false)) {
            return SecretReadResult.ReadError
        }
        decoded[key] = encrypted to stored
        return SecretReadResult.Present(stored)
    }

    @Synchronized
    fun get(key: String): String = when (val res = read(key)) {
        is SecretReadResult.Present -> res.value
        SecretReadResult.Absent, SecretReadResult.ReadError -> ""
    }

    @Synchronized
    fun putSafe(editor: SharedPreferences.Editor, key: String, value: String): Boolean {
        decoded.remove(key)
        val clean = value.trim()
        if (clean.isBlank()) {
            editor.putString(key, "")
            return true
        }
        val encrypted = runCatching { SecretValueCipher.encrypt(clean, secretKey()) }.getOrNull() ?: return false
        editor.putString(key, encrypted)
        return true
    }

    @Synchronized
    fun put(editor: SharedPreferences.Editor, key: String, value: String) {
        decoded.remove(key)
        val clean = value.trim()
        editor.putString(key, if (clean.isBlank()) "" else SecretValueCipher.encrypt(clean, secretKey()))
    }

    private fun secretKey(): SecretKey {
        keyProvider?.let { return it.invoke() }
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
