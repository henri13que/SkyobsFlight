package com.skyguard.flight

import java.util.Locale
import java.time.Instant
import org.junit.Test
import org.junit.Assert.*

class Release332Test {
    private val ru = Locale.forLanguageTag("ru")
    private val now = Instant.parse("2026-12-19T20:35:01Z").toEpochMilli()
    private fun leg(start: String, end: String, status: FlightStatus? = null, revised: String? = null): TripLegView {
        val flight = TrackedFlight("x", "TK355", departure = FlightEndpoint(scheduledUtc = start, revisedUtc = revised),
            arrival = FlightEndpoint(scheduledUtc = end), status = status)
        return TripLegView(TripFlightRef.fromFlight(flight), flight, emptyList())
    }

    @Test fun labels() {
        val cdg = AirportEntry("CDG","LFPG","Шарль де Голль","Charles de Gaulle","Париж","Paris","FR",49.0,2.0)
        assertEquals("Париж", cdg.displayCity(ru))
        assertEquals("Charles de Gaulle", cdg.displayName(ru))
        assertEquals("CDG", cdg.copy(nameEn = "Париж").displayName(ru))
        assertEquals("Málaga", internationalName("Малага","Málaga"))
        assertEquals("東京", internationalName("東京"))
    }

    @Test fun carriers() {
        assertEquals("W6",carrierPrefix("W6 1336"))
        assertEquals("AFL",carrierPrefix("AFL295"))
        assertEquals("Aeroflot",carrierLabel("SU","Аэрофлот"))
        assertEquals("ZZZ",internationalName("Авиакомпания","ZZZ"))
    }

    @Test fun fullJourney() {
        val legs = listOf(leg("2026-12-19T21:35:00Z","2026-12-20T03:35:00Z"),
            leg("2026-12-20T05:30:00Z","2026-12-20T09:30:00Z"),
            leg("2026-12-20T16:10:00Z","2026-12-20T19:35:00Z"))
        assertEquals(TripOverview(1320,60),tripOverview(legs,now))
        assertEquals(TripOverview(1320,null),tripOverview(legs,now+3600000))
    }

    @Test fun delayAndMissingArrival() {
        val row = leg("2026-12-19T21:35:00Z","2026-12-19T23:35:00Z", revised="2026-12-19T22:05:00Z")
        assertEquals(TripOverview(90,90),tripOverview(listOf(row),now))
        assertEquals(TripOverview(null,60),tripOverview(listOf(row.copy(flight=null)),now))
        assertEquals(TripOverview(null,null),tripOverview(listOf(row.copy(flight=row.flight?.copy(status=FlightStatus.CANCELED))),now))
    }
}
