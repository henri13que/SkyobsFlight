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

        val modeSOnly = AdsbAircraftDto(
            hex = "151ee9",
            r = "RA-73449",
            t = "A20N",
            altBaro = 18875,
            gs = 344.0,
            rrLat = 54.9,
            rrLon = 39.8,
            seen = 0.2,
            baroRate = 1600.0,
            track = 26.7,
            flight = "SBI3045 ",
        ).toAdsbLolTelemetry(now)
        assertNotNull(modeSOnly)
        assertEquals(SOURCE_ADSB_LOL_APPROX, modeSOnly!!.source)
        assertEquals(54.9, modeSOnly.lat, 0.001)
        assertEquals(39.8, modeSOnly.lon, 0.001)
        assertEquals("151ee9", modeSOnly.openSky?.icao24)
        assertEquals("SBI3045", modeSOnly.openSky?.callsign)
        val exact = LiveTelemetry(55.4, 37.9, source = SOURCE_ADSB_LOL, fetchedAt = now - 5_000)
        assertEquals(exact, preferredPosition(exact, modeSOnly, now))
        assertEquals(exact, preferredPosition(modeSOnly, exact, now))
    }

    @Test
    fun preferredPositionRanksOpenSkyAboveAdsbLol() {
        val now = 1_797_930_000_000L
        val openSky = LiveTelemetry(1.0, 2.0, source = OPEN_SKY_SOURCE, fetchedAt = now - 5_000)
        val adsbLol = LiveTelemetry(1.0, 2.0, source = SOURCE_ADSB_LOL, fetchedAt = now)
        assertEquals(openSky, preferredPosition(openSky, adsbLol, now))
        assertEquals(openSky, preferredPosition(adsbLol, openSky, now))
    }

    @Test
    fun oneHourFreshnessAndSingleManualTrackerBypassDoubleCheck() {
        val now = 1_797_930_000_000L
        val threeMinAgo = now - 3 * 60_000L
        val ninetyMinAgo = now - 90 * 60_000L
        val flight = TrackedFlight(
            id = "m1",
            flightNumber = "TK414",
            manualModeS = "4ba941",
            live = LiveTelemetry(41.0, 29.0, source = SOURCE_ADSB_LOL, fetchedAt = threeMinAgo),
        )
        assertTrue(flight.hasManualTracker)
        assertNotNull(flight.mapAircraft(now))
        assertNotNull(flight.currentPosition(now))
        assertNotNull(FlightPolling.nextOpenSky(flight, FlightPollState(), now))

        // Older than 5 min: hidden from live ETA/distance (currentPosition), still visible on map until landing!
        val older = flight.copy(live = flight.live!!.copy(fetchedAt = ninetyMinAgo))
        assertNull(older.currentPosition(now))
        assertNotNull(older.mapAircraft(now))
        assertNull(older.copy(status = FlightStatus.ARRIVED).mapAircraft(now))

        val state = OpenSkyProxyState(
            icao24 = "4ba941",
            callsign = "OTHER99",
            observedAt = (now / 1_000) - 1800,
            latitude = 41.0,
            longitude = 29.0,
        )
        assertNotNull(state.telemetryFor(flight, now))
        val autoFlight = flight.copy(manualModeS = null, aircraftModeS = "4ba941")
        assertFalse(autoFlight.hasManualTracker)
        assertNull(state.telemetryFor(autoFlight, now))
    }
}
