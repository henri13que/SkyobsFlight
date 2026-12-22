package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class FlightRefreshPolicyTest {
    private val now = Instant.parse("2026-12-07T23:00:00Z").toEpochMilli()

    @Test
    fun quotaUsesBillingHeadersAndExpires() {
        val quota = requireNotNull(ProviderQuotaObservation.fromHeaders("100", "25", now))
        assertEquals(ProviderQuota.HIGH, quota.level(now))
        assertEquals(ProviderQuota.NORMAL, quota.copy(remaining = 11).level(now))
        assertEquals(ProviderQuota.LOW, quota.copy(remaining = 10).level(now))
        assertEquals(ProviderQuota.EXHAUSTED, quota.copy(remaining = 0).level(now))
        assertEquals(ProviderQuota.UNKNOWN, quota.level(now + 6 * 60 * 60_000L))
        assertNull(ProviderQuotaObservation.fromHeaders("10", "11", now))
    }

    @Test
    fun currentMilestonesGetPriorityAndLowQuotaIsReservedForUrgentFlights() {
        val far = flight("TK0001", 360)
        val overdue = flight("TK0002", -300)
        val soon = flight("TK0003", 20)
        val inbound = flight("TK0004", -200).copy(status = FlightStatus.EN_ROUTE, arrival = flight("TK0004", 10).departure)
        val later = flight("TK0005", 240)
        assertEquals(listOf(inbound, soon, later), statusRefreshOrder(listOf(far, overdue, later, soon, inbound), now).take(3))
        assertFalse(ProviderQuota.LOW.allowsAutomaticStatus(far, now))
        assertTrue(ProviderQuota.LOW.allowsAutomaticStatus(later, now))
        assertTrue(ProviderQuota.LOW.allowsAutomaticStatus(inbound, now))
        assertFalse(ProviderQuota.EXHAUSTED.allowsAutomaticStatus(soon, now))
    }

    @Test
    fun fifteenMinuteEnrichmentRequiresHeadroomAndADepartureWindow() {
        val within = flight("TK0001", 300)
        val sampled = FlightPollState(attemptedAt = now - 15 * 60_000L)
        assertTrue(FlightPolling.due(within, sampled, now, false, ProviderQuota.HIGH))
        assertFalse(FlightPolling.due(within, sampled, now, false, ProviderQuota.UNKNOWN))
        assertFalse(FlightPolling.due(flight("TK0001", 301), sampled, now, false, ProviderQuota.HIGH))
        assertTrue(FlightPolling.due(within, sampled, now, true, ProviderQuota.UNKNOWN))
        assertFalse(FlightPolling.due(within.copy(status = FlightStatus.ARRIVED), sampled, now, false, ProviderQuota.HIGH))
    }

    @Test
    fun liveFallbackUsesDepartureAirportDateAcrossMidnight() {
        val flight = flight("TK0001", 120)
        assertTrue(flight.copy(date = "2026-12-08").isCurrentDepartureDay(now))
        assertFalse(flight.copy(date = "2026-12-07").isCurrentDepartureDay(now))
        assertTrue(flight.copy(date = "2026-12-07", status = FlightStatus.EN_ROUTE).isCurrentDepartureDay(now))
    }

    @Test
    fun fallbackCompletesUnknownStatusWhileKeepingThePrimaryAirportAssignment() {
        val flight = flight("TK0001", 120)
        val primary = flight.copy(status = FlightStatus.UNKNOWN, statusSource = "AeroDataBox", statusUpdatedAt = now)
        val primaryGate = primary.departure!!.copy(gate = "A2")
            .withAssignmentObservation(AirportAssignmentSource.AERODATABOX, now - 60_000L)
        val stackGate = flight.departure!!.copy(gate = "B1", terminal = "T2")
            .withAssignmentObservation(AirportAssignmentSource.AVIATIONSTACK, now)
        val fallback = flight.copy(status = FlightStatus.DELAYED, statusSource = "AviationStack", statusUpdatedAt = now, departure = stackGate)
        val supplemented = primary.copy(departure = primaryGate).supplementMissingStatus(fallback)
        assertEquals("AviationStack", supplemented.statusSource)
        assertEquals(FlightStatus.DELAYED, supplemented.status)
        assertEquals("A2", supplemented.departure?.gate)
        assertEquals(AirportAssignmentSource.AERODATABOX, supplemented.departure?.gateEvidence?.source)
        assertEquals("T2", supplemented.departure?.terminal)
        assertEquals(AirportAssignmentSource.AVIATIONSTACK, supplemented.departure?.terminalEvidence?.source)
        assertNull(supplemented.departure?.terminalEvidence?.missingAt)
        assertNull(primary.preserveUnknownStatusAsMissing().statusUpdatedAt)
        assertEquals(primary, primary.supplementMissingStatus(fallback.copy(arrival = FlightEndpoint(iata = "BEG"))))
        assertEquals(primary, primary.supplementMissingStatus(fallback.copy(departure = flight("TK0001", 150).departure)))
    }

    private fun flight(number: String, minutesToDeparture: Long) = TrackedFlight(
        id = number,
        flightNumber = number,
        date = "2026-12-08",
        departure = FlightEndpoint(
            iata = "IST",
            timeZoneId = "Europe/Istanbul",
            scheduledUtc = Instant.ofEpochMilli(now + minutesToDeparture * 60_000L).toString(),
        ),
        arrival = FlightEndpoint(iata = "TGD"),
        status = FlightStatus.EXPECTED,
    )
}
