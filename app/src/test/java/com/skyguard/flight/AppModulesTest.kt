package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppModulesTest {
    private val key = "k".repeat(24)
    private val token = "t".repeat(40)
    private val all = AppModule.entries.toSet()
    private val keys = ApiKeys(
        rapidApi = "rapid", yandex = "yandex", variFlightKey = key, variFlightUseProxy = true, variFlightProxyUrl = "https://docker.lan",
        variFlightProxyToken = token, openSkyUseProxy = true, openSkyLicenseConfirmed = true, oagKey = "oag", oagEnabled = true,
    )

    @Test fun everythingThatWorkedBeforeStaysOnUntilChanged() {
        assertEquals(all - setOf(AppModule.VISA, AppModule.ALERTS), AppModules.parse(null))
        assertEquals(emptySet<AppModule>(), AppModules.parse(emptySet()))
        assertEquals(setOf(AppModule.MAP), AppModules.parse(setOf("MAP", "REMOVED_LATER")))
    }

    @Test fun switchedOffModuleTakesItsKeysOutOfRequests() {
        val off = keys.forModules(emptySet(), agent = true)
        assertEquals("", off.rapidApi + off.yandex + off.oagKey + off.variFlightKey)
        assertFalse(off.openSkyLicenseConfirmed || off.oagEnabled || off.variFlightUseProxy)
        assertEquals(keys, keys.forModules(all, agent = true))
    }

    @Test fun dockerIsUsedOnlyInAgentMode() {
        val passenger = keys.forModules(all, agent = false)
        assertNotNull(passenger.variFlightDirect)
        assertNull(passenger.variFlightProxy)
        assertFalse(passenger.openSkyUseProxy)
        val agent = keys.forModules(all, agent = true)
        assertNull(agent.variFlightDirect)
        assertNotNull(agent.variFlightProxy)
    }

    @Test fun oldSharedVariFlightFieldIsSplitByAddress() {
        val direct = splitLegacyVariFlight("", key, enabled = true)
        assertEquals(key, direct.variFlightKey)
        assertFalse(direct.variFlightUseProxy)
        assertEquals("", direct.variFlightProxyToken)
        val docker = splitLegacyVariFlight("https://docker.lan", token, enabled = true)
        assertEquals("", docker.variFlightKey)
        assertEquals(token, docker.variFlightProxyToken)
        assertTrue(docker.variFlightUseProxy)
        assertFalse(splitLegacyVariFlight("https://docker.lan", token, enabled = false).variFlightUseProxy)
    }
}
