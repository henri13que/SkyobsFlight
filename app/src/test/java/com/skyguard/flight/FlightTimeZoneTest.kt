package com.skyguard.flight

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class FlightTimeZoneTest {
    @Test fun delayDoesNotDependOnPhoneTimeZone() {
        val original = TimeZone.getDefault()
        try {
            for (phone in listOf("Europe/Podgorica", "America/New_York", "Asia/Tokyo", "UTC")) {
                TimeZone.setDefault(TimeZone.getTimeZone(phone))
                val endpoint = FlightEndpoint(timeZoneId = "Europe/Istanbul",
                    scheduled = "2026-12-06T23:50:00", actual = "2026-12-07T00:20:00",
                    scheduledUtc = "2026-12-06 20:50")
                assertEquals(phone, 30, endpoint.actualDiffMinutes)
                assertEquals(Instant.parse("2026-12-06T21:20:00Z"), endpoint.actualInstant)
            }
        } finally { TimeZone.setDefault(original) }
    }

    @Test fun explicitOffsetAndUnqualifiedUtcAgree() {
        val endpoint = FlightEndpoint(timeZoneId = "Europe/Istanbul",
            scheduled = "2026-12-06T23:00:00+03:00",
            actualUtc = "2026-12-06 20:45")
        assertEquals(45, endpoint.actualDiffMinutes)
        assertEquals(Instant.parse("2026-12-06T20:45:00Z"), endpoint.actualInstant)
    }

    @Test fun unknownAirportZoneAllowsTwoLocalTimestampsButRejectsAmbiguousDst() {
        assertEquals(30, FlightEndpoint(scheduled = "2026-12-06T10:00:00", actual = "2026-12-06T10:30:00").delayMinutes)
        assertEquals(-15, FlightEndpoint(scheduled = "2026-12-07T00:05:00", actual = "2026-12-06T23:50:00").delayMinutes)
        assertNull(airportInstant("2026-11-01T01:30:00", null, "America/New_York"))
        assertNull(airportInstant("2026-03-08T02:30:00", null, "America/New_York"))
        assertNotNull(airportInstant("2026-11-01T01:30:00-04:00", null, "America/New_York"))
    }

    @Test fun newLocalScheduleCannotInheritOldUtcSchedule() {
        val previous = FlightEndpoint(timeZoneId = "Europe/Istanbul",
            scheduled = "2026-12-06T10:00:00+03:00", scheduledUtc = "2026-12-06T07:00:00Z")
        val current = FlightEndpoint(scheduled = "2026-12-06T11:00:00+03:00",
            revised = "2026-12-06T11:20:00+03:00").mergeMissingFrom(previous)
        assertNull(current.scheduledUtc)
        assertEquals(20, current.revisedDiffMinutes)
    }

    @Test fun crossZoneDurationUsesAirportTimeNotWallClockDifference() {
        val flight = TrackedFlight("test", "TK0001",
            departure = FlightEndpoint(timeZoneId = "Europe/Istanbul", scheduled = "2026-12-06T15:00:00"),
            arrival = FlightEndpoint(timeZoneId = "America/New_York", scheduled = "2026-12-06T18:00:00"))
        assertEquals(660, flight.scheduledFlightMinutes)
        assertNull(flight.estimatedFlightMinutes)
    }

    @Test fun statusProviderKeepsPublishedScheduleAndUsesEachAirportZone() {
        val departure = FlightEndpoint(iata = "IST", timeZoneId = "Europe/Istanbul", scheduled = "2026-12-06T15:00:00+03:00")
        val arrival = FlightEndpoint(iata = "JFK", timeZoneId = "America/New_York", scheduled = "2026-12-06T18:00:00-05:00")
        val scheduled = TrackedFlight("test", "TK0001", "2026-12-06", departure = departure, arrival = arrival,
            preferYandexSchedule = true, scheduleSource = "Яндекс.Расписания")
        val status = scheduled.copy(preferYandexSchedule = null, scheduleSource = "AeroDataBox", statusSource = "AeroDataBox",
            departure = departure.copy(scheduled = "2026-12-06T12:00:00", scheduledUtc = "2026-12-06T13:00:00Z",
                revised = "2026-12-06T12:25:00", revisedUtc = "2026-12-06T12:25:00Z"),
            arrival = arrival.copy(revisedUtc = "2026-12-06T23:40:00Z"))

        val merged = SkyGuardRepository.mergeFresh(scheduled, status)
        assertEquals("Яндекс.Расписания", merged.scheduleSource)
        assertEquals("15:00", merged.departure?.scheduledClock())
        assertEquals("15:25", merged.departure?.departureClock())
        assertEquals(25, merged.departure?.delayMinutes ?: -1)
        assertEquals("18:40", merged.arrival?.departureClock())
        assertEquals(40, merged.arrival?.delayMinutes ?: -1)
        assertEquals(675, merged.estimatedFlightMinutes ?: -1)
    }

    @Test fun airportClockDifferenceUsesOffsetsAtTheSameInstant() {
        val london = ZoneId.of("Europe/London")
        val newYork = ZoneId.of("America/New_York")

        assertEquals(-300, airportTimeDifferenceMinutes(london, newYork, Instant.parse("2026-03-01T12:00:00Z")))
        assertEquals(-240, airportTimeDifferenceMinutes(london, newYork, Instant.parse("2026-03-16T12:00:00Z")))
        assertEquals(-300, airportTimeDifferenceMinutes(london, newYork, Instant.parse("2026-04-01T12:00:00Z")))
    }

    @Test fun daylightRemainingUsesDestinationDateAndRequiresAValidSunset() {
        val zone = ZoneId.of("Europe/Podgorica")
        val sun = AirportSunTimes(LocalTime.of(7, 0), LocalTime.of(17, 0), 600)
        val daylightArrival = Instant.parse("2026-12-14T15:30:00Z").atZone(zone)
        val afterSunset = Instant.parse("2026-12-14T16:30:00Z").atZone(zone)
        val afterMidnight = Instant.parse("2026-12-14T23:30:00Z").atZone(zone)

        assertEquals(30, AirportSunCalculator.daylightAfterArrivalMinutes(daylightArrival, sun))
        assertEquals(0, AirportSunCalculator.daylightAfterArrivalMinutes(afterSunset, sun))
        assertNull(AirportSunCalculator.daylightAfterArrivalMinutes(afterMidnight, sun))
        assertNull(AirportSunCalculator.daylightAfterArrivalMinutes(daylightArrival, AirportSunTimes(null, null, null)))
    }

    @Test fun utcOnlyTimesCanCrossMidnightAtDestination() {
        val origin = FlightEndpoint(iata = "JFK", timeZoneId = "America/New_York", scheduledUtc = "2026-12-06T23:45:00Z")
        val arrival = FlightEndpoint(iata = "TGD", scheduledUtc = "2026-12-07T00:15:00Z")
        assertEquals("18:45", origin.scheduledClock())
        assertEquals("2026-12-06", origin.scheduledDate)
        assertEquals("01:15", arrival.scheduledClock())
        assertEquals("2026-12-07", arrival.scheduledDate)
    }

    @Test fun aviationStackZeroOffsetDoesNotAddTheAirportOffsetAgain() {
        data class Example(val number: String, val from: String, val zoneFrom: String, val to: String,
            val zoneTo: String, val departure: String, val arrival: String, val minutes: Int)
        val examples = listOf(
            Example("TK1085", "IST", "Europe/Istanbul", "TGD", "Europe/Podgorica", "08:20", "08:15", 115),
            Example("TK1086", "TGD", "Europe/Podgorica", "IST", "Europe/Istanbul", "09:05", "12:50", 105),
            Example("4O0210", "TGD", "Europe/Podgorica", "LJU", "Europe/Ljubljana", "10:20", "11:25", 65),
        )
        for (example in examples) {
            val day = "2026-12-07"
            val flight = TrackedFlight(example.number, example.number, day,
                departure = FlightEndpoint(iata = example.from, timeZoneId = example.zoneFrom,
                    scheduled = "${day}T${example.departure}:00", revised = "${day}T${example.departure}:00+00:00"),
                arrival = FlightEndpoint(iata = example.to, timeZoneId = example.zoneTo, scheduled = "${day}T${example.arrival}:00"),
                scheduleSource = "Яндекс.Расписания", statusSource = "AviationStack")
                .withNormalizedAviationStackTimes()

            assertEquals(example.number, example.departure, flight.departure?.departureClock())
            assertEquals(example.number, example.arrival, flight.arrival?.departureClock())
            assertEquals(example.number, 0, flight.departure?.delayMinutes ?: -1)
            assertEquals(example.number, example.minutes, flight.scheduledFlightMinutes ?: -1)
            assertNull(flight.estimatedFlightMinutes)
            val lateDeparture = flight.departure?.copy(revised = "${day}T${example.departure}:00")
            val later = lateDeparture?.revisedInstant?.plusSeconds(3600)?.toString()
            val delayed = flight.copy(departure = lateDeparture?.copy(revised = null, revisedUtc = later))
            assertEquals(60, delayed.departure?.delayMinutes ?: -1)
            assertNull(delayed.estimatedFlightMinutes)
            assertEquals(flight, flight.withNormalizedAviationStackTimes())
        }
    }

    @Test fun legacyLandedFlightUsesBothAirportZonesAndPreservesRealUtcFields() {
        val legacy = TrackedFlight("lh", "LH0471", "2026-12-05", status = FlightStatus.ARRIVED, statusRaw = "landed",
            scheduleSource = "Яндекс.Расписания", statusSource = "Яндекс.Расписания",
            departure = FlightEndpoint(iata = "YYZ", timeZoneId = "America/Toronto",
                scheduled = "2026-12-05T18:15:00-05:00", actual = "2026-12-05T19:14:00+00:00"),
            arrival = FlightEndpoint(iata = "FRA", timeZoneId = "Europe/Berlin",
                scheduled = "2026-12-06T08:15:00+01:00", actual = "2026-12-06T08:30:00+00:00"))
        val corrected = legacy.withNormalizedAviationStackTimes()
        assertEquals("19:14", corrected.departure?.departureClock())
        assertEquals("08:30", corrected.arrival?.departureClock())
        assertEquals(59, corrected.departure?.delayMinutes ?: -1)
        assertEquals(15, corrected.arrival?.delayMinutes ?: -1)
        assertEquals(480, corrected.scheduledFlightMinutes ?: -1)
        assertEquals(436, corrected.actualFlightMinutes ?: -1)

        val explicit = legacy.copy(statusSource = "AeroDataBox",
            departure = legacy.departure?.copy(actualUtc = "2026-12-06T00:14:00Z"))
        assertEquals(explicit, explicit.withNormalizedAviationStackTimes())
        assertEquals(explicit.departure?.actualUtc, explicit.copy(statusSource = "AviationStack")
            .withNormalizedAviationStackTimes().departure?.actualUtc)
    }
}
