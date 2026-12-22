package com.skyguard.flight

import org.junit.Assert.*
import org.junit.Test
import com.google.gson.Gson

class Release331Test {
    private val now = 1_900_000L
    private val point = LiveTelemetry(42.0, 10.0, source = OPEN_SKY_SOURCE, fetchedAt = now,
        openSky = OpenSkyDetails("abc123", null, null, null, null, null, null, null, null, null, null, null))
    private val leg = TrackedFlight("a","AF188", aircraftModeS = "0xABC123", lastOpenSky = point,
        status = FlightStatus.EN_ROUTE, statusSource = "OAG Flight Info", statusUpdatedAt = now,
        arrival = FlightEndpoint(lat = 43.0, lon = 11.0))

    @Test fun restoreAndLoseSignal() {
        val gson = Gson()
        val restored = gson.fromJson(gson.toJson(leg), TrackedFlight::class.java)
        assertEquals(point, restored.currentPosition(now + 300_000L))
        assertEquals(false, restored.journeyRemaining(now)?.estimated)
        assertNull(restored.currentPosition(now + 300_001L))
        assertEquals(true, restored.journeyRemaining(now + 300_001L)?.estimated)
        assertEquals(point, restored.routeObservation(now + 7_200_000L))
        assertNull(restored.copy(status = FlightStatus.ARRIVED).routeObservation(now + 7_200_000L))
    }

    @Test fun rejectWrongHexAndFuture() {
        val other = leg.copy(aircraftModeS = "abf123")
        assertNull(other.lastMatchedSignal(now))
        assertNull(other.currentPosition(now))
        assertNull(leg.routeObservation(now - 1))
        assertNull(leg.copy(lastOpenSky = point.copy(lat = Double.NaN)).currentPosition(now))
    }

    @Test fun finalKeepsHistoryOnly() {
        for (row in listOf(leg.copy(status = FlightStatus.ARRIVED), leg.copy(archivedByEstimate = true),
            leg.copy(status = FlightStatus.DIVERTED), leg.copy(status = FlightStatus.CANCELED))) {
            assertNull(row.routeObservation(now))
            assertNull(row.journeyRemaining(now))
            assertEquals(point, row.lastMatchedSignal(now))
        }
    }

    @Test fun hexFormatDoesNotClearPosition() {
        val incoming = leg.copy(aircraftModeS = " abc123 ", lastOpenSky = null)
        assertEquals(point, SkyGuardRepository.mergeFresh(leg, incoming).currentPosition(now))
    }

    @Test fun unknownDoesNotEraseArrival() {
        val done = leg.copy(status = FlightStatus.ARRIVED)
        val unknown = leg.copy(status = FlightStatus.UNKNOWN, statusUpdatedAt = now + 1)
        val merged = SkyGuardRepository.mergeFresh(done, unknown)
        assertEquals(FlightStatus.ARRIVED, merged.status)
        assertEquals(now, merged.statusUpdatedAt)
        assertNull(merged.currentPosition(now + 1))
    }

    @Test fun aircraftOnlyDoesNotPlaceFlight() {
        val row = leg.copy(lastOpenSky = null, skyAttempt = SkyAttempt(now,"ambiguous",aircraftOnly = point))
        assertNull(row.lastMatchedSignal(now))
        assertNull(row.currentPosition(now))
    }
}
