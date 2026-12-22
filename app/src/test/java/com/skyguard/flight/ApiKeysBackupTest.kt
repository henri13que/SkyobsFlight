package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ApiKeysBackupTest {
    @Test fun encodesSkyKey01WithCyrillicPasswordAndExcludesOpenSkySecret() {
        val keys = ApiKeys(
            rapidApi = "rapid-demo-key-123456",
            yandex = "yandex-demo-key-123456",
            oagKey = "oag-demo-key-123456",
            openSkyClientId = "secret-id",
            openSkyClientSecret = "must-not-be-exported",
        )
        val pass = "КлючиДляSkyObs2026!"
        val encoded = ApiKeysBackup.encode(keys, pass)
        assertEquals("SkyKey01", encoded.copyOfRange(0, 8).toString(Charsets.UTF_8))

        val decoded = ApiKeysBackup.decode(encoded, pass)
        assertEquals(setOf("oag", "rapid", "yandex"), decoded.keys)
        assertEquals("oag-demo-key-123456", decoded["oag"]?.key)
        assertEquals("gateway", decoded["oag"]?.mode)
        assertFalse(encoded.toString(Charsets.UTF_8).contains("must-not-be-exported"))

        assertThrows(Exception::class.java) { ApiKeysBackup.decode(encoded, "НеверныйПароль2026!") }
    }
}
