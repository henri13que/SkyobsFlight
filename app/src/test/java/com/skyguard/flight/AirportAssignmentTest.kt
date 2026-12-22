package com.skyguard.flight

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AirportAssignmentTest {
    private val operational = AirportAssignmentSource.AERODATABOX
    private val schedule = AirportAssignmentSource.YANDEX
    private val received = 10_000L

    private fun point(terminal: String?, gate: String?, source: AirportAssignmentSource, time: Long) =
        FlightEndpoint(iata = "LHR", terminal = terminal, gate = gate).withAssignmentObservation(source, time)

    @Test fun recentScheduleCannotOverwriteAssignedTerminalAndGate() {
        val status = TrackedFlight("test", "LH0001", statusSource = "AeroDataBox",
            departure = point("5", "C57", operational, received))
        val published = status.copy(preferYandexSchedule = true, statusSource = null,
            departure = point("2", null, schedule, received + 2_000))
        val merged = SkyGuardRepository.mergeFresh(status, published)

        assertEquals("5", merged.departure?.displayTerminal)
        assertEquals("C57", merged.departure?.displayGate)
        assertEquals(operational, merged.departure?.terminalEvidence?.source)
        assertFalse(merged.departure?.gateEvidence?.isLastKnown(received + 2_000) == true)
    }

    @Test fun emptyLiveFieldsPreserveTheLastValuesAndDoNotNotify() {
        val old = TrackedFlight("test", "LH0001", departure = point("5", "C57", operational, received))
        val omitted = old.copy(departure = point(null, " NULL ", operational, received + 2_000))
        val stored = SkyGuardRepository.mergeFresh(old, omitted)
        assertEquals("5", stored.departure?.displayTerminal)
        assertEquals("C57", stored.departure?.displayGate)
        assertEquals(received, stored.departure?.gateEvidence?.confirmedAt)
        assertTrue(stored.departure?.gateEvidence?.isLastKnown(received + 2_000) == true)
        assertTrue(FlightChangeDetector.detect(old, stored).isEmpty())
        assertNull(SkyGuardRepository.mergeFresh(old.copy(departure = null), omitted).departure?.displayGate)
    }

    @Test fun cachedOlderResponseCannotMakeLastKnownDataFreshAgain() {
        val old = point("5", "C57", operational, received)
        val omitted = point(null, null, operational, received + 2_000).mergeMissingFrom(old)
        val replayed = old.mergeMissingFrom(omitted)
        assertEquals(omitted.gateEvidence, replayed.gateEvidence)
        assertEquals(omitted.terminalEvidence, replayed.terminalEvidence)
        assertTrue(replayed.gateEvidence?.isLastKnown(received + 2_001) == true)
    }

    @Test fun gateChangesOnlyOnNewKnownValueAndAgeIsPerField() {
        val old = TrackedFlight("test", "LH0001", departure = point("5", "C57", operational, received))
        val report = old.copy(departure = point(null, "C59", AirportAssignmentSource.AVIATIONSTACK, received + 2_000))
        val updated = SkyGuardRepository.mergeFresh(old, report)

        assertEquals("C59", updated.departure?.displayGate)
        assertEquals(AirportAssignmentSource.AVIATIONSTACK, updated.departure?.gateEvidence?.source)
        assertFalse(updated.departure?.gateEvidence?.isLastKnown(received + 2_000) == true)
        assertTrue(updated.departure?.terminalEvidence?.isLastKnown(received + 2_000) == true)
        assertEquals(listOf(FlightChange.Kind.GATE), FlightChangeDetector.detect(old, updated).map { it.kind })
        assertTrue(updated.departure?.gateEvidence?.isLastKnown(received + 3_602_000) == true)
    }

    @Test fun oldBackupRemainsReadableAndOperationalDataCanReplaceSchedule() {
        val legacy = Gson().fromJson("""{"id":"x","flightNumber":"LH0001","statusSource":"AeroDataBox","departure":{"iata":"LHR","terminal":"5","gate":"C57"}}""",
            TrackedFlight::class.java)
        val published = legacy.copy(preferYandexSchedule = true, statusSource = null,
            departure = point("2", null, schedule, received + 30_000))
        val merged = SkyGuardRepository.mergeFresh(legacy, published)
        assertEquals("5", merged.departure?.displayTerminal)
        assertNull(merged.departure?.terminalEvidence)

        val fromSchedule = requireNotNull(published.departure)
        val fromStatus = point("5", "C59", operational, received).mergeMissingFrom(fromSchedule)
        assertEquals("5", fromStatus.displayTerminal)
        assertEquals(operational, fromStatus.terminalEvidence?.source)
        assertEquals(fromStatus, Gson().fromJson(Gson().toJson(fromStatus), FlightEndpoint::class.java))
    }
}
