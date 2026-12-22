package com.skyguard.flight

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class WidgetSelectionTest {
    private val now = Instant.parse("2026-12-19T10:00:00Z").toEpochMilli()
    private fun leg(id: String, start: Long, end: Long) = TrackedFlight(id, "TK"+id,
        departure = FlightEndpoint(iata = "IST", scheduledUtc = Instant.ofEpochMilli(now+60000*start).toString()),
        arrival = FlightEndpoint(iata = "IST", scheduledUtc = Instant.ofEpochMilli(now+60000*end).toString()))
    private val legs = listOf(leg("1",-60,30),leg("2",90,180),leg("3",260,340))
    private val trip = PassengerTrip("t","Test",legs.map { TripFlightRef.fromFlight(it) },75)
    @Test fun transferSelection() {
        val c = closestTransfer(listOf(trip), legs, now)!!.info
        assertEquals(60L,c.remainingMinutes)
        assertTrue(c.belowBuffer)
        assertEquals(50L,closestTransfer(listOf(trip),legs,now+40*60000)!!.info.remainingMinutes)
        assertEquals("3",closestTransfer(listOf(trip),legs,now+91*60000)!!.outbound.reference.id)
        assertNull(closestTransfer(listOf(trip.copy(archivedAt=now)),legs,now))
    }
    @Test fun gateDeadline() {
        val refs = trip.legs.toMutableList()
        refs[1]=refs[1].copy(gateClosesAt=now+70*60000)
        assertEquals(40L,closestTransfer(listOf(trip.copy(legs=refs)),legs,now)!!.info.gateMinutes)
    }
    @Test fun automaticPairsUseStrictBoundary() {
        val next = leg("2",1469,1500)
        assertEquals(1439L,automaticTransfers(listOf(next,legs.first()),now).single().info.minutes)
        assertTrue(automaticTransfers(listOf(legs.first(),leg("2",1470,1500)),now).isEmpty())
        assertTrue(automaticTransfers(listOf(legs.first(),next.copy(status=FlightStatus.CANCELED)),now).isEmpty())
        assertEquals(2,automaticTransfers(legs,now).size)
        assertTrue(automaticTransfers(listOf(legs.first(),leg("2",15,90)),now).isEmpty())
    }
    @Test fun archivedInboundSurvivesUntilNextDeparture() {
        val inbound = leg("1",-360,-190).copy(archivedByEstimate=true)
        val next = legs[1]
        assertEquals(90L, automaticTransfers(listOf(next),now,listOf(inbound)).single().info.remainingMinutes)
        assertTrue(automaticTransfers(listOf(next),now+90*60000,listOf(inbound)).isEmpty())
        assertTrue(automaticTransfers(emptyList(),now,listOf(inbound,next)).isEmpty())
        assertTrue(automaticTransfers(listOf(next),now,listOf(inbound.copy(status=FlightStatus.CANCELED))).isEmpty())
    }
    @Test fun flightTimes() {
        assertEquals(90,widgetCountdown(legs[1],now))
        assertEquals(30,widgetCountdown(legs[0].copy(status=FlightStatus.EN_ROUTE),now))
        assertNull(widgetCountdown(legs[0].copy(status=FlightStatus.ARRIVED),now))
    }
}
