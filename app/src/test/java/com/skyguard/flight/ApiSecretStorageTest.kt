package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.spec.SecretKeySpec

class ApiSecretStorageTest {
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")

    @Test fun encryptsAndDecryptsSecretWithoutStoringPlaintext() {
        val secret = "provider-private-token"
        val encrypted = SecretValueCipher.encrypt(secret, key)

        assertNotEquals(secret, encrypted)
        assertFalse(encrypted.contains(secret))
        assertEquals(secret, SecretValueCipher.decrypt(encrypted, key))
    }

    @Test fun rejectsModifiedCiphertext() {
        val encrypted = SecretValueCipher.encrypt("provider-private-token", key)
        val changed = encrypted.dropLast(2) + "AA"

        assertThrows(Exception::class.java) { SecretValueCipher.decrypt(changed, key) }
    }
}
