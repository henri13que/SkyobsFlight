package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePositioningTest {
    @Test
    fun candidateCallsignsPrioritizeManualAndOperatingCarrier() {
        val flight = TrackedFlight(
            id = "f1",
            flightNumber = "TK0414",
            operatingCarrierIata = "TK",
            callsign = "THY414",
            manualCallsign = "thy99x",
        )
        assertEquals(listOf("THY99X", "THY414"), flight.candidateSkyCallsigns())
    }

    @Test
    fun acceptsManualCallsignOverride() {
        val flight = TrackedFlight(id = "f2", flightNumber = "UA1346", manualCallsign = "UAL99")
        assertTrue(flight.acceptsSkyCallsign("UAL99 "))
        assertTrue(flight.acceptsSkyCallsign("ual099"))
        assertFalse(flight.acceptsSkyCallsign("DAL123"))
    }

    @Test
    fun effectiveModeSPrefersManualHex() {
        val flight = TrackedFlight(id = "f3", flightNumber = "TK414", aircraftModeS = "4ba941", manualModeS = "0x4BB21A")
        assertEquals("4bb21a", flight.effectiveModeS)
    }

    @Test
    fun convertsAdsbLolAirborneAndGroundSamples() {
        val now = 1_797_930_000_000L
        val airborne = AdsbAircraftDto(
            hex = "4BA941",
            r = "TC-JOD",
            t = "A332",
            altBaro = 35000,
            gs = 450.0,
            lat = 45.12,
            lon = 30.45,
            track = 182.5,
            squawk = "2345",
            flight = "THY414  ",
        ).toAdsbLolTelemetry(now)
        assertNotNull(airborne)
        assertEquals(SOURCE_ADSB_LOL, airborne!!.source)
        assertEquals(false, airborne.onGround)
        assertEquals("4ba941", airborne.openSky?.icao24)
        assertEquals("THY414", airborne.openSky?.callsign)
        assertEquals("2345", airborne.squawk)

        val ground = AdsbAircraftDto(hex = "4BA941", altBaro = "ground", lat = 41.27, lon = 28.75).toAdsbLolTelemetry(now)
        assertEquals(true, ground?.onGround)
        assertEquals(0, ground?.altitudeM)

        assertNull(AdsbAircraftDto(hex = "4BA941", lat = 99.0, lon = 28.75).toAdsbLolTelemetry(now))
    }

    @Test
    fun preferredPositionRanksOpenSkyAboveAdsbLol() {
        val now = 1_797_930_000_000L
        val openSky = LiveTelemetry(1.0, 2.0, source = OPEN_SKY_SOURCE, fetchedAt = now - 5_000)
        val adsbLol = LiveTelemetry(1.0, 2.0, source = SOURCE_ADSB_LOL, fetchedAt = now)
        assertEquals(openSky, preferredPosition(openSky, adsbLol, now))
        assertEquals(openSky, preferredPosition(adsbLol, openSky, now))
    }
}
