package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class NotificationReliabilityTest {
    private val now = Instant.parse("2026-12-28T10:00:00Z").toEpochMilli()

    private fun sampleFlight(
        id: String = "f1",
        status: FlightStatus? = FlightStatus.EXPECTED,
        depOffsetMin: Long = 120,
        revisedOffsetMin: Long? = null,
        gate: String? = null,
        terminal: String? = null,
    ): TrackedFlight {
        val sched = Instant.ofEpochMilli(now + depOffsetMin * 60_000L)
        val rev = revisedOffsetMin?.let { Instant.ofEpochMilli(now + it * 60_000L) }
        return TrackedFlight(
            id = id,
            flightNumber = "SU2404",
            status = status,
            departure = FlightEndpoint(
                iata = "SVO",
                scheduledUtc = sched.toString(),
                revisedUtc = rev?.toString(),
                gate = gate,
                terminal = terminal,
            ),
            arrival = FlightEndpoint(
                iata = "FCO",
                scheduledUtc = sched.plusSeconds(4 * 3600).toString(),
            ),
        )
    }

    @Test fun demoFlightsNeverOpenLiveWindowOrEmitAlerts() {
        val demo = demoFlights(now).first()
        assertTrue(demo.isDemo)
        assertNull(demo.liveWindow(now))
        assertFalse(hasNearTermLiveFlight(listOf(demo), now))
        assertTrue(FlightChangeDetector.detect(demo, demo.copy(status = FlightStatus.DELAYED)).isEmpty())
        assertNull(SkyGuardNotifications.aircraftAssignment(demo.copy(aircraftReg = "RA-73123", aircraftReferenceYear = 2020)))
    }

    @Test fun initialScheduledHydrationDoesNotFireLoudStatusAlert() {
        val fresh = sampleFlight(status = null)
        val hydrated = sampleFlight(status = FlightStatus.EXPECTED)
        assertTrue(FlightChangeDetector.detect(fresh, hydrated).isEmpty())
        assertTrue(FlightChangeDetector.detect(sampleFlight(status = FlightStatus.UNKNOWN), hydrated).isEmpty())
    }

    @Test fun smallApiJitterUnderFiveMinutesDoesNotSpamDepartureAlerts() {
        val base = sampleFlight(depOffsetMin = 120, revisedOffsetMin = 120)
        val jitter3m = sampleFlight(depOffsetMin = 120, revisedOffsetMin = 123)
        val shift15m = sampleFlight(depOffsetMin = 120, revisedOffsetMin = 135)
        val shift16m = sampleFlight(depOffsetMin = 120, revisedOffsetMin = 136)
        assertTrue(FlightChangeDetector.detect(base, jitter3m).isEmpty())
        assertTrue(FlightChangeDetector.detect(base, shift15m).isEmpty())
        assertEquals(listOf(FlightChange.Kind.DELAY), FlightChangeDetector.detect(base, shift16m).map { it.kind })
    }

    @Test fun gateAndTerminalFormattingVariantsDoNotTriggerFalseChanges() {
        assertEquals("C4", FlightChangeDetector.normalizeGateKey("C04"))
        assertEquals("4", FlightChangeDetector.normalizeGateKey("Gate 04"))
        assertEquals("1", FlightChangeDetector.normalizeTerminalKey("Term. 1"))
        assertEquals("1", FlightChangeDetector.normalizeTerminalKey("T01"))

        val old = sampleFlight(gate = "C04", terminal = "T1")
        val sameFormatted = sampleFlight(gate = "c4", terminal = "Terminal 1")
        assertTrue(FlightChangeDetector.detect(old, sameFormatted).isEmpty())
    }

    @Test fun departedOrFinalFlightSuppressesLateGateAndTerminalNoise() {
        val inFlight = sampleFlight(status = FlightStatus.EN_ROUTE, gate = "C14", terminal = "C")
        val lateGate = inFlight.copy(departure = inFlight.departure?.copy(gate = "C15", terminal = "B"))
        assertTrue(FlightChangeDetector.detect(inFlight, lateGate).isEmpty())

        val arrived = sampleFlight(status = FlightStatus.ARRIVED, gate = "C14")
        val arrivedDiff = arrived.copy(departure = arrived.departure?.copy(gate = "C99"))
        assertTrue(FlightChangeDetector.detect(arrived, arrivedDiff).isEmpty())
    }

    @Test fun liveChipFormatsNumericGateWithPrefixAndTracksNearTermWindow() {
        assertEquals("G14", formatLiveChipText("G14", null, "SU2404", false))
        assertNull(boardingSeatChip("14", "006B", false))
        assertNull(boardingSeatChip(null, "006B", true))
        assertNull(boardingSeatChip("14", "-", true))
        assertEquals("\uD83D\uDCBA6B", boardingSeatChip("14", "006B", true))
        assertEquals("14", formatLiveChipText("14", "12:00", "SU2404", departed = false))
        assertEquals("C14", formatLiveChipText("C14", "12:00", "SU2404", departed = false))
        assertEquals("12:00", formatLiveChipText(null, "12:00", "SU2404", departed = false))
        assertEquals("SU2404", formatLiveChipText("14", "12:00", "SU2404", departed = true))

        assertTrue(hasNearTermLiveFlight(listOf(sampleFlight(depOffsetMin = 300)), now))
        assertFalse(hasNearTermLiveFlight(listOf(sampleFlight(depOffsetMin = 480)), now))
    }
}
