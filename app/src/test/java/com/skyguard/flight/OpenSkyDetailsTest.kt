package com.skyguard.flight

import org.junit.Assert.*
import org.junit.Test

class OpenSkyDetailsTest {
    private val now = 1800000000000L
    private val flight = TrackedFlight("id","FR1234",aircraftModeS="abc123",callsign="RYR4AZ")
    private val state = OpenSkyProxyState("abc123","RYR4AZ",now / 1000 - 12,42.0,19.0,
        8010.0,210.0,100.0,false, "Ireland",now / 1000 - 3,8010.0,8200.0,-3.5,"0456",false,2,6,listOf(23),now/1000)

    @Test fun keepsDifferentAltitudeReadingsAndLeadingZero() {
        val data = state.telemetryFor(flight,now)!!
        assertEquals("0456",data.squawk)
        assertEquals(8200.0,data.openSky!!.geometricMeters)
        assertEquals(-3.5,data.openSky.verticalRate)
        assertEquals(8010.0,data.openSky.barometricMeters)
        assertEquals(2,data.openSky.positionSource)
        assertEquals(6,data.openSky.category)
        assertEquals(756,data.speedKmh)
        assertNull(state.copy(squawk="9999").telemetryFor(flight,now)!!.squawk)
    }

    @Test fun positionPriorityExpires() {
        val point = state.telemetryFor(flight, now)!!
        val status = point.copy(fetchedAt = now, source = "AeroDataBox", openSky = null)
        assertEquals(point,preferredPosition(point,status,now))
        assertEquals(point,preferredPosition(status,point,now))
        assertEquals(status,preferredPosition(point,status,now+3_600_001L))
    }
}
