package com.skyguard.flight

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TripFlightArchiveTest {
    private val now = Instant.parse("2026-12-07T12:00:00Z").toEpochMilli()
    private val hour = 3_600_000L

    private fun flight(number: Int, scheduledArrival: Long?, status: FlightStatus = FlightStatus.EXPECTED) =
        TrackedFlight(
            id = "leg-$number",
            flightNumber = "LH$number",
            date = "2026-12-06",
            departure = FlightEndpoint(iata = "FRA", scheduledUtc = scheduledArrival?.minus(hour)?.let(::iso)),
            arrival = FlightEndpoint(iata = "LHR", scheduledUtc = scheduledArrival?.let(::iso)),
            status = status,
        )

    private fun iso(time: Long) = Instant.ofEpochMilli(time).toString()

    private fun landed(number: Int, at: Long) = flight(number, at, FlightStatus.ARRIVED).let {
        it.copy(arrival = it.arrival?.copy(actualUtc = iso(at)))
    }

    @Test fun completedLegLeavesActiveListIndependentlyOfFutureConnections() {
        val first = landed(101, now - hour)
        val last = landed(102, now - hour + 1)
        val future = flight(103, now + hour)
        val flights = listOf(first, last, future, flight(104, null))
        assertEquals(mapOf(first.id to FlightArchiveReason.CONFIRMED), flightArchiveCandidates(flights, now))
        assertEquals(2, flightArchiveCandidates(flights, now + 1).size)
        assertFalse(FlightPolling.due(first, FlightPollState(), now, true))
    }

    @Test fun scheduleGraceDoesNotFabricateArrivalOrOverrideFreshEvidence() {
        val due = flight(102, now - 3 * hour, FlightStatus.EN_ROUTE)
        assertTrue(flightArchiveCandidates(listOf(due), now - 1).isEmpty())
        val live = LiveTelemetry(50.0, 5.0, onGround = false, source = "ADS-B", fetchedAt = now)
        for (f in listOf(due.copy(statusUpdatedAt = now), due.copy(live = live),
                due.copy(lastOpenSky = live.copy(fetchedAt = now - 540000)))) {
            assertTrue(flightArchiveCandidates(listOf(f), now).isEmpty())
        }
        assertEquals(mapOf(due.id to FlightArchiveReason.ESTIMATED), flightArchiveCandidates(listOf(due), now))
        assertNull(due.arrival?.actualInstant)
        assertTrue(flightProgress(due.copy(status = null), now).scheduleOnly)
    }

    @Test fun actualArrivalAndOrderingUseGlobalTime() {
        val first = flight(101, now - 9 * hour).copy(arrival = FlightEndpoint(iata = "LHR", actual = "2026-12-08T01:00:00+14:00"))
        val last = landed(102, now - hour + 1)
        assertEquals(listOf(last,first), listOf(first,last).sortedWith(archiveChronology))
        assertEquals(mapOf(first.id to FlightArchiveReason.CONFIRMED), flightArchiveCandidates(listOf(first,last),now))
    }

    @Test fun estimatedArchiveMarkerSurvivesSerializationWithOriginalStatus() {
        val gson = Gson()
        val flight = flight(101, now - 26 * hour, FlightStatus.DELAYED)
        val previous = gson.fromJson(gson.toJson(flight), TrackedFlight::class.java)
        assertNull(previous.archivedByEstimate)

        val archived = gson.fromJson(gson.toJson(flight.copy(archivedByEstimate = true)), TrackedFlight::class.java)
        assertEquals(true, archived.archivedByEstimate)
        assertEquals(FlightStatus.DELAYED, archived.status)
        assertNull(archived.arrival?.actualInstant)
    }
}
