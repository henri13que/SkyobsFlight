package com.skyguard.flight

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PassengerFeaturesTest {
    private fun flight(
        number: String,
        from: String,
        to: String,
        departure: String,
        arrival: String,
        registration: String = "TC-JJZ",
        modeS: String = "4ba95a",
    ) = TrackedFlight(
        id = "${number}_${from}_$to",
        flightNumber = number,
        date = departure.take(10),
        departure = FlightEndpoint(iata = from, scheduledUtc = departure),
        arrival = FlightEndpoint(iata = to, scheduledUtc = arrival),
        aircraftReg = registration,
        aircraftModeS = modeS,
    )

    private val outward = flight("TK0001", "IST", "JFK", "2026-12-07T15:00:00Z", "2026-12-07T23:00:00Z")
    private val incoming = flight("TK0002", "LHR", "IST", "2026-12-07T08:00:00Z", "2026-12-07T12:00:00Z")

    @Test
    fun normalizesPersistedPassengerNamesAndPreservesAlreadyFormattedNames() {
        assertEquals("IVAN PETROV", normalizedBcbpPassengerName(" PETROV / IVAN "))
        assertEquals("ANNA MARIA DOE", normalizedBcbpPassengerName("DOE / ANNA / MARIA"))
        assertEquals("Ivan Petrov", normalizedBcbpPassengerName("Ivan Petrov"))
        assertEquals("London Gatwick Airport", normalizedAirportLabel("  London\u00a0 Gatwick  Airport "))
    }

    @Test
    fun boardingPassArchiveUsesDepartureAndWaitsLongerWhenOnlyDateIsKnown() {
        val pass = BoardingPass("pass", "test", fromIata = "IST", toIata = "JFK",
            flightNumber = "TK0001", flightDateIso = "2026-12-07")
        val cutoff = Instant.parse("2026-12-08T15:00:00Z")

        assertFalse(pass.canArchive(cutoff, listOf(outward)) { java.time.ZoneOffset.UTC })
        assertTrue(pass.canArchive(cutoff.plusSeconds(1), listOf(outward)) { java.time.ZoneOffset.UTC })
        assertFalse(pass.canArchive(cutoff.plusSeconds(1), emptyList()) { java.time.ZoneOffset.UTC })
        assertTrue(pass.canArchive(Instant.parse("2026-12-09T00:00:00Z"), emptyList()) { java.time.ZoneOffset.UTC })
    }

    @Test fun inboundRequiresSameAircraftAndAirportBeforeDeparture() {
        val wrongAirport = incoming.copy(id = "wrongAirport", arrival = incoming.arrival?.copy(iata = "SAW"))
        val wrongModeS = incoming.copy(id = "wrongModeS", aircraftModeS = "aaaaaa")
        val tooLate = incoming.copy(id = "tooLate", arrival = incoming.arrival?.copy(scheduledUtc = "2026-12-07T16:00:00Z"))
        val canceled = incoming.copy(id = "canceled", status = FlightStatus.CANCELED)

        val matches = listOf(wrongAirport, wrongModeS, tooLate, canceled, outward)
        assertNull(selectInboundAircraftLeg(outward, matches, localSource = false))
        assertEquals(incoming.flightNumber, selectInboundAircraftLeg(outward, matches + incoming, localSource = true)?.number)
        assertNotEquals(outward.inboundQuery()?.key, outward.copy(aircraftReg = "TC-JJY").inboundQuery()?.key)
    }

    @Test fun olderOrAmbiguousInboundLegsAreRejected() {
        val yesterday = flight("TK0003", "LHR", "IST", "2026-12-06T08:00:00Z", "2026-12-06T12:00:00Z")
        val sameArrival = incoming.copy(id = "other", flightNumber = "TK0004")

        assertNull(selectInboundAircraftLeg(outward, listOf(yesterday), localSource = false))
        assertNull(selectInboundAircraftLeg(outward, listOf(incoming, sameArrival), localSource = false))
    }

    @Test fun sortedTripUsesEstimatedArrivalAndWarnsAboutDifferentAirports() {
        val revised = incoming.copy(arrival = incoming.arrival?.copy(revisedUtc = "2026-12-07T14:30:00Z"))
        val connection = outward.copy(departure = outward.departure?.copy(iata = "SAW"))
        val trip = PassengerTrip("test", "Transfer", legs = listOf(
            TripFlightRef.fromFlight(connection), TripFlightRef.fromFlight(revised),
        ))

        val legs = trip.resolveLegs(listOf(connection, revised))
        val result = tripConnection(legs[0], legs[1], bufferMinutes = 60,
            now = Instant.parse("2026-12-07T14:00:00Z").toEpochMilli())
        assertEquals(incoming.id, legs[0].reference.id)
        assertEquals(30L, result.minutes ?: -1L)
        assertTrue(result.belowBuffer)
        assertTrue(result.changesAirport)
        assertTrue(result.usesEstimate)
    }

    @Test fun arrivalCardBelongsOnlyToTheFinalTripLeg() {
        val trip = PassengerTrip("arrival", "Trip", legs = listOf(
            TripFlightRef.fromFlight(outward), TripFlightRef.fromFlight(incoming),
        ))

        assertTrue(trip.isDestinationLeg(outward, listOf(incoming, outward)))
        assertFalse(trip.isDestinationLeg(incoming, listOf(incoming, outward)))
    }

    @Test fun estimatedReminderMovesAndArchivedTripStopsIt() {
        val revised = outward.copy(departure = outward.departure?.copy(revisedUtc = "2026-12-07T16:30:00Z"))
        val trip = PassengerTrip("test", "Departure", legs = listOf(TripFlightRef.fromFlight(outward)))
        val reminder = TripReminder("reminder", trip.id, TripReminderKind.LEAVE, TripReminderBasis.ESTIMATE,
            flightId = outward.id, minutesBefore = 45)

        val flights = listOf(revised)
        assertEquals(Instant.parse("2026-12-07T15:45:00Z").toEpochMilli(), reminder.dueAt(trip, flights) ?: -1L)
        assertNull(reminder.dueAt(trip.copy(archivedAt = 1), flights))
        assertNull(reminder.dueAt(trip, listOf(revised.copy(status = FlightStatus.CANCELED))))
        assertFalse(trip.copy(baggage = TripBaggage(null, "x".repeat(161), null, true, 1)).isValidTrip())
    }

    @Test fun archivedDistanceUsesKnownAirportsWithoutFlightRecord() {
        val saved = TripFlightRef("stored", "SU0001_2026-12-07_SVO_LED", "SU0001", "2026-12-07", "SVO", "LED", null)
        val leg = TripLegView(saved, null, emptyList())
        assertTrue((leg.distanceKm ?: 0) in 500..800)
        assertNull(leg.copy(reference = saved.copy(to = null)).distanceKm)
    }

    @Test fun bilingualSearchFindsPodgoricaAndNormalizesFlightInput() {
        listOf("Подгорица", "Podgorica", "Podgoritsa", "ТГД", "LYPG").forEach { query ->
            assertTrue(AviationRegistry.searchAirports(query).any { it.iata == "TGD" && it.icao == "LYPG" })
        }
        assertEquals("TK0001", flightNumberFromSearch("ТК 01"))
        assertEquals("LH0001", flightNumberFromSearch("ЛХ1"))
        assertEquals("", SkyGuardRepository.normalizeFlightNumber("ТК 01"))
        assertNull(airportTerminal("TGD", "1"))
        assertNull(airportTerminal("JFK", " NULL "))
        assertEquals("4", airportTerminal("JFK", " 4 "))
    }

    @Test fun snapshotExcludesAmbiguousAndNonIataRows() {
        val row = "TGD|LYPG|Podgorica Airport|Podgorica|ME|42.3594|19.2519|141|Europe/Podgorica|1|"
        val wrongCode = row.replaceFirst("TGD", "S96")
        val duplicate = row.replaceFirst("TGD", "XYZ")
        val result = AirportSnapshot.parse(sequenceOf(row, wrongCode, duplicate, duplicate))
        val airport = result.single()
        assertEquals("TGD", airport.iata)
        assertEquals("Europe/Podgorica", airport.timeZoneId)
        assertEquals(1, airport.runwaysCount ?: 0)
    }
}
