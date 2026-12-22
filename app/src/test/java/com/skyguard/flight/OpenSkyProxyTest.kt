package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class OpenSkyProxyTest {
    private val now = Instant.parse("2026-12-07T05:00:00Z")
    private val flight = TrackedFlight(
        id = "example",
        flightNumber = "TK1085",
        aircraftModeS = "ABC123",
        callsign = "THY1085",
        departure = FlightEndpoint(iata = "TGD", icao = "LYPG", timeZoneId = "Europe/Podgorica",
            scheduledUtc = "2026-12-07T06:00:00Z"),
    )

    @Test fun ey44CallsignAloneCannotReplaceAssignedAircraft() {
        val row = com.google.gson.JsonParser.parseString("""["8966A6","ETD44",null,123]""").asJsonArray
        val snapshot = OpenSkyStateVectors(states = listOf(row))
        assertNull(snapshot.stateFor("8963C3"))
        assertEquals("8966a6", snapshot.stateFor(" 0x8966A6 ")?.icao24)
        val assigned = flight.copy(flightNumber = "EY44", callsign = "ETD44", aircraftModeS = "8963C3")
        val corrupt = assigned.copy(aircraftModeS = "unknown")
        assertEquals("8963C3", SkyGuardRepository.mergeFresh(assigned, corrupt).aircraftModeS)
        val changed = SkyGuardRepository.mergeFresh(assigned.copy(skyAttempt = SkyAttempt(100, "ok", "8963c3")),
            assigned.copy(aircraftModeS = "8966a6"))
        assertNull(changed.skyAttempt)
        assertEquals("8966a6", changed.aircraftModeS)
    }

    @Test fun requiresHttpsAndDedicatedBearerWithoutEmbeddedCredentials() {
        val token = "0123456789abcdef0123456789abcdef"
        assertEquals("https://example.org/proxy/", ProxyConfig.from("https://example.org/proxy", token)?.baseUrl.toString())
        listOf("http://example.org", "https://user@example.org", "https://example.org/?key=a", "https://example.org/#fragment")
            .forEach { assertNull(ProxyConfig.from(it, token)) }
        assertNull(ProxyConfig.from("https://example.org", "short"))
    }

    @Test fun variFlightProxyConfigRequiresHttpsAndDedicatedToken() {
        val token = "0123456789abcdef0123456789abcdef"
        assertEquals("https://example.org/vf/", ProxyConfig.from("https://example.org/vf", token)?.baseUrl.toString())
        assertNull(ProxyConfig.from("http://example.org", token))
        assertNull(ProxyConfig.from("https://example.org", "short"))
    }

    @Test fun recognizesLocalNetworkHostsWithoutResolvingPublicNames() {
        listOf("docker.lan", "printer.local", "192.168.1.20", "10.0.0.4", "172.20.1.5", "169.254.1.2", "127.0.0.1", "::1", "fd00::1")
            .forEach { assertTrue(it, requiresLocalNetworkPermission(it)) }
        listOf("example.com", "203.0.113.8").forEach { assertFalse(it, requiresLocalNetworkPermission(it)) }
    }

    @Test fun mapsOnlyMatchingRecentPositionAndKeepsObservationTime() {
        val state = OpenSkyProxyState(
            icao24 = "abc123", callsign = " THY1085 ", observedAt = now.epochSecond - 30,
            latitude = 42.4, longitude = 19.25, altitudeMeters = 2200.0, speedMetersPerSecond = 90.0,
        )
        val live = state.telemetryFor(flight, now.toEpochMilli())
        assertNotNull(live)
        assertNotNull(state.telemetryFor(flight.copy(callsign = "TK1085"), now.toEpochMilli()))
        assertEquals(OPEN_SKY_SOURCE, live?.source)
        assertEquals(now.minusSeconds(30).toEpochMilli(), live?.fetchedAt)
        assertEquals(324, live?.speedKmh)
        assertNull(state.copy(icao24 = "abc124").telemetryFor(flight, now.toEpochMilli()))
        assertNull(state.copy(callsign = "THY1").telemetryFor(flight, now.toEpochMilli()))
        assertNull(state.copy(latitude = 91.0).telemetryFor(flight, now.toEpochMilli()))
        assertNull(state.copy(observedAt = now.epochSecond - 3_601).telemetryFor(flight, now.toEpochMilli()))
    }

    @Test fun labelsEarlierInboundObservationWithoutPassengerStatus() {
        val lastSeen = Instant.parse("2026-12-06T22:30:00Z").epochSecond
        val response = OpenSkyProxyInbound("abc123", null, "LTFM", "LYPG", lastSeen - 3600, lastSeen)
        val leg = response.legFor(flight, "LYPG", now.toEpochMilli())
        requireNotNull(leg)
        assertTrue(leg.openSkyObservation == true)
        assertFalse(leg.actual)
        assertNull(leg.status)
        assertNull(leg.number)
        assertEquals("23:30", leg.arrivalClock)
        assertNull(response.copy(to = "LTBA").legFor(flight, "LYPG", now.toEpochMilli()))
        assertNull(response.copy(lastSeen = now.epochSecond).legFor(flight, "LYPG", now.toEpochMilli()))
        assertNull(response.copy(firstSeen = lastSeen + 1).legFor(flight, "LYPG", now.toEpochMilli()))
    }
}
