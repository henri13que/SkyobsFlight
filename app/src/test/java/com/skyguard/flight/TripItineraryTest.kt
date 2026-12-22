package com.skyguard.flight

import com.google.gson.Gson
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripItineraryTest {
    private fun time(clock: String) = Instant.parse("2026-12-07T${clock}:00Z")
    private fun endpoint(code: String, scheduled: String, estimate: String? = null) = FlightEndpoint(
        iata = code,
        scheduledUtc = time(scheduled).toString(),
        revisedUtc = estimate?.let { time(it).toString() },
    )
    private val first = TrackedFlight("first", "TK0001", date = "2026-12-07",
        departure = endpoint("LHR", "07:00"), arrival = endpoint("IST", "10:00"))
    private val second = TrackedFlight("second", "TK0002", date = "2026-12-07",
        departure = endpoint("SAW", "13:00"), arrival = endpoint("TGD", "15:00"))
    private val trip = PassengerTrip("trip", "Two flights", listOf(
        TripFlightRef.fromFlight(first), TripFlightRef.fromFlight(second),
    ))

    @Test fun estimateMovesWhileFixedAndScheduledActionsStayAtTheirTimes() {
        val now = time("04:00").toEpochMilli()
        val reminders = listOf(
            TripReminder("fixed", trip.id, TripReminderKind.CHECK_IN, TripReminderBasis.FIXED,
                fixedAt = time("05:00").toEpochMilli()),
            TripReminder("relative", trip.id, TripReminderKind.LEAVE, TripReminderBasis.ESTIMATE,
                flightId = first.id, minutesBefore = 90),
            TripReminder("scheduled", trip.id, TripReminderKind.BOARD, TripReminderBasis.SCHEDULE,
                flightId = first.id, minutesBefore = 15),
        )
        fun steps(flight: TrackedFlight) = trip.itinerary(trip.resolveLegs(listOf(flight, second)), reminders, emptySet(), now)
        val old = steps(first)
        val updated = steps(first.copy(departure = endpoint("LHR", "07:00", "07:30")))
        assertEquals(TripStepKind.CHECK_IN, updated.first().kind)
        assertEquals(time("05:00"), updated.first().moment?.at)
        assertEquals(time("05:30"), old.single { it.kind == TripStepKind.LEAVE }.moment?.at)
        assertEquals(time("06:00"), updated.single { it.kind == TripStepKind.LEAVE }.moment?.at)
        assertEquals(time("06:45"), updated.single { it.kind == TripStepKind.BOARD }.moment?.at)
        assertTrue(updated.single { it.kind == TripStepKind.BOARD }.isReminder)
        val departure = updated.first { it.kind == TripStepKind.DEPARTURE }
        assertFalse(departure.isReminder)
        assertEquals(time("07:30"), departure.moment?.at)
        val afterDelivery = trip.itinerary(trip.resolveLegs(listOf(first, second)), reminders, setOf("fixed"), now)
        assertEquals(TripStepKind.LEAVE, afterDelivery.first().kind)
    }

    @Test fun liveBoardingLeadsAndInFlightShowsArrivalInsteadOfAnotherDeparture() {
        val now = time("06:50").toEpochMilli()
        val boarding = first.copy(status = FlightStatus.BOARDING, statusUpdatedAt = now - 60_000,
            departure = first.departure?.copy(gate = "B11"))
        val boardingSteps = trip.itinerary(trip.resolveLegs(listOf(boarding, second)), emptyList(), emptySet(), now)
        assertEquals(TripStepKind.BOARD, boardingSteps.first().kind)
        assertEquals("B11", boardingSteps.first().endpoint?.displayGate)
        val stale = boarding.copy(statusIssue = SourceIssue.UNAVAILABLE)
        assertFalse(trip.itinerary(trip.resolveLegs(listOf(stale, second)), emptyList(), emptySet(), now).any { it.kind == TripStepKind.BOARD })

        val inFlight = first.copy(status = FlightStatus.EN_ROUTE)
        val canceled = second.copy(status = FlightStatus.CANCELED)
        val beforeArrival = time("08:00").toEpochMilli()
        val reminder = TripReminder("late", trip.id, TripReminderKind.BOARD, TripReminderBasis.SCHEDULE,
            flightId = first.id, minutesBefore = 10)
        val flying = trip.resolveLegs(listOf(inFlight, canceled))
        assertNull(reminder.dueAt(trip, listOf(inFlight, canceled)))
        assertEquals(listOf(TripStepKind.ARRIVAL), trip.itinerary(flying, listOf(reminder), emptySet(), beforeArrival).map { it.kind })
        assertTrue(trip.copy(archivedAt = now).itinerary(flying, emptyList(), emptySet(), beforeArrival).isEmpty())
    }

    @Test fun delayKeepsRouteOrderAndUsesTheEarlierGateDeadlineForBuffer() {
        val delayed = first.copy(departure = endpoint("LHR", "07:00", "13:10"), arrival = endpoint("IST", "10:00", "12:35"))
        val withGate = trip.copy(legs = listOf(trip.legs[0], trip.legs[1].copy(gateClosesAt = time("12:45").toEpochMilli())))
        val (arrival, departure) = withGate.resolveLegs(listOf(second, delayed))
        val result = tripConnection(arrival, departure, 20, time("12:00").toEpochMilli())
        assertEquals(first.id, arrival.reference.id)
        assertEquals(180L, result.plannedMinutes)
        assertEquals(25L, result.remainingMinutes)
        assertEquals(10L, result.gateMinutes)
        assertTrue(result.belowBuffer)
        assertTrue(result.changesAirport)
        assertTrue(result.usesEstimate)
    }

    @Test fun actualArrivalAndCurrentTimeReduceRemainingBufferAndCancelledLegBlocksIt() {
        val landed = first.copy(status = FlightStatus.ARRIVED,
            arrival = first.arrival?.copy(actualUtc = time("11:00").toString()))
        val (a, b) = trip.resolveLegs(listOf(landed, second))
        val now = time("12:50").toEpochMilli()
        val gap = tripConnection(a, b, 15, now)
        assertEquals(120L, gap.minutes)
        assertEquals(10L, gap.remainingMinutes)
        assertTrue(gap.belowBuffer)
        assertEquals(TripTimeBasis.ACTUAL, gap.arrival?.basis)
        val disrupted = tripConnection(a, b.copy(flight = second.copy(status = FlightStatus.DIVERTED)), 15, now)
        assertTrue(disrupted.blocked)
        assertNull(disrupted.remainingMinutes)
        assertNull(tripConnection(a.copy(flight = first.copy(arrival = null)), b, null, now).remainingMinutes)
    }

    @Test fun gateTimeUsesAirportZoneAndSurvivesBackupWithoutTransferToAnotherAirport() {
        val gate = tripGateCloseInstant("2026-12-07 15:45", "Europe/Istanbul")
        assertEquals(time("12:45"), gate)
        assertNull(tripGateCloseInstant("2026-11-01 01:30", "America/New_York"))
        assertNull(tripGateCloseInstant("2026-03-08 02:30", "America/New_York"))
        val backup = trip.copy(legs = trip.legs.map { it.copy(gateClosesAt = gate?.toEpochMilli()) })
        val decoded = Gson().fromJson(Gson().toJson(backup), PassengerTrip::class.java)
        assertEquals(gate, decoded.resolveLegs(listOf(first, second)).last().gateClosesAt)
        val corrected = second.copy(departure = endpoint("IST", "13:00"))
        assertNull(decoded.resolveLegs(listOf(first, corrected)).last().gateClosesAt)
        val oldBackup = Gson().toJson(trip)
        assertNull(Gson().fromJson(oldBackup, PassengerTrip::class.java).legs.last().gateClosesAt)
    }

    @Test fun expiredConnectionDoesNotAccumulateNegativeHours() {
        val (a,b) = trip.resolveLegs(listOf(first, second))
        val result = tripConnection(a, b, 30, time("13:00").toEpochMilli() + 15 * 3600000L)
        assertNull(result.remainingMinutes)
        assertNull(result.gateMinutes)
        assertFalse(result.belowBuffer)
    }
}
