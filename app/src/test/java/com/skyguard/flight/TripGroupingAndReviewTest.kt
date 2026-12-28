package com.skyguard.flight

import com.skyguard.flight.ui.FreshnessTone
import com.skyguard.flight.ui.computeFreshnessDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TripGroupingAndReviewTest {
    private val now = Instant.parse("2026-12-28T10:00:00Z").toEpochMilli()

    private fun tracked(id: String, num: String, from: String, to: String, depHours: Long): TrackedFlight {
        val dep = Instant.ofEpochMilli(now + depHours * 3_600_000L)
        return TrackedFlight(
            id = id,
            flightNumber = num,
            date = "2026-12-29",
            departure = FlightEndpoint(iata = from, scheduledUtc = dep.toString()),
            arrival = FlightEndpoint(iata = to, scheduledUtc = dep.plusSeconds(3 * 3600).toString()),
        )
    }

    @Test fun manualGroupingMergesDistantFlightsAndDetachedAutoChainsSplit() {
        val f1 = tracked("f1", "SU2404", "SVO", "FCO", 24)
        val f2 = tracked("f2", "AZ100", "FCO", "MXP", 29)
        val f3 = tracked("f3", "SU2405", "FCO", "SVO", 240)
        val autoPairs = automaticTransfers(listOf(f1, f2, f3), now, emptyList()).associateBy { it.outbound.reference.id }

        // Manual group merges f1 + f3 (10 days apart) with custom title.
        val manualPrefs = TripGroupingPrefs(groups = listOf(ManualTripGroup("g1", "Rome trip", listOf("f1", "f3"))))
        val grouped = buildDisplayTripGroups(listOf(f1, f2, f3), autoPairs, manualPrefs)
        assertEquals(2, grouped.size)
        assertEquals("Rome trip", grouped.first().title)
        assertEquals(listOf("f1", "f3"), grouped.first().legs.map { it.id })
        assertEquals(listOf("f2"), grouped.last().legs.map { it.id })

        // Detaching f1+f2 splits the automatic chain into standalone cards.
        val detachedPrefs = TripGroupingPrefs(detachedIds = setOf("f1", "f2"))
        val split = buildDisplayTripGroups(listOf(f1, f2), autoPairs, detachedPrefs)
        assertEquals(2, split.size)
        assertTrue(split.all { it.legs.size == 1 })
    }

    @Test fun automaticTransfersNeverGroupSameRouteOrDistantAirports() {
        val dep1 = Instant.ofEpochMilli(now + 24 * 3_600_000L)
        val dep2 = Instant.ofEpochMilli(now + 44 * 3_600_000L) // < 24h after arrival of leg 1
        val osl1 = TrackedFlight(
            id = "osl1", flightNumber = "DY1872", date = "2026-12-29",
            departure = FlightEndpoint(iata = "OSL", lat = 60.1939, lon = 11.1004, scheduledUtc = dep1.toString()),
            arrival = FlightEndpoint(iata = "FCO", lat = 41.8003, lon = 12.2389, scheduledUtc = dep1.plusSeconds(3 * 3600).toString()),
        )
        val osl2 = TrackedFlight(
            id = "osl2", flightNumber = "DY1872", date = "2026-12-30",
            departure = FlightEndpoint(iata = "OSL", lat = 60.1939, lon = 11.1004, scheduledUtc = dep2.toString()),
            arrival = FlightEndpoint(iata = "FCO", lat = 41.8003, lon = 12.2389, scheduledUtc = dep2.plusSeconds(3 * 3600).toString()),
        )
        assertTrue("Repeated OSL->FCO must not auto-chain", automaticTransfers(listOf(osl1, osl2), now, emptyList()).isEmpty())

        // Same-city airport change (SVO -> DME ~ 70 km) IS still allowed.
        val svoArr = TrackedFlight(
            id = "m1", flightNumber = "SU100", date = "2026-12-29",
            departure = FlightEndpoint(iata = "LED", lat = 59.8003, lon = 30.2625, scheduledUtc = dep1.toString()),
            arrival = FlightEndpoint(iata = "SVO", lat = 55.9726, lon = 37.4146, scheduledUtc = dep1.plusSeconds(2 * 3600).toString()),
        )
        val dmeDep = TrackedFlight(
            id = "m2", flightNumber = "S7200", date = "2026-12-29",
            departure = FlightEndpoint(iata = "DME", lat = 55.4088, lon = 37.9063, scheduledUtc = dep1.plusSeconds(6 * 3600).toString()),
            arrival = FlightEndpoint(iata = "AER", lat = 43.4499, lon = 39.9566, scheduledUtc = dep1.plusSeconds(9 * 3600).toString()),
        )
        assertEquals(1, automaticTransfers(listOf(svoArr, dmeDep), now, emptyList()).size)
    }

    @Test fun yearReviewComputesDistanceLapsAndHighlights() {
        val svo = AirportEntry("SVO", "UUEE", "Шереметьево", "Sheremetyevo", "Москва", "Moscow", "RU", 55.9726, 37.4146, timeZoneId = "Europe/Moscow")
        val fco = AirportEntry("FCO", "LIRF", "Фьюмичино", "Fiumicino", "Рим", "Rome", "IT", 41.8003, 12.2389, timeZoneId = "Europe/Rome")
        val hnd = AirportEntry("HND", "RJTT", "Ханеда", "Haneda", "Токио", "Tokyo", "JP", 35.5494, 139.7798, timeZoneId = "Asia/Tokyo")
        val reg = mapOf("SVO" to svo, "FCO" to fco, "HND" to hnd)
        val legs = listOf(
            JournalLeg(day = "2026-03-10", from = "SVO", to = "FCO", number = "SU2404", clock = "10:00", minutes = 230, airline = "Aeroflot", model = "Airbus A321"),
            JournalLeg(day = "2026-06-15", from = "SVO", to = "HND", number = "SU260", clock = "19:00", minutes = 580, airline = "Aeroflot", model = "Airbus A350"),
        )
        val review = buildYearReviewData(legs, "2026", reg)
        assertEquals("2026", review.periodLabel)
        assertEquals(2, review.flightsCount)
        assertEquals(3, review.airportsCount)
        assertEquals(3, review.countriesCount)
        assertEquals(1, review.airlinesCount)
        assertEquals(810L, review.totalMinutes)
        assertTrue(review.totalKm > 9000L)
        assertTrue(review.earthLaps > 0.2)
        assertEquals("SVO \u2192 HND", review.longestRoute)
        assertTrue(review.topAirline?.contains("Aeroflot") == true)
    }

    @Test fun freshnessDisplayDistinguishesOfflineFreshAndStaleStates() {
        val offline = computeFreshnessDisplay(online = false, lastRefresh = now - 600_000L, hasRealFlights = true, now = now)
        assertEquals(FreshnessTone.OFFLINE, offline.tone)
        assertFalse(offline.showRefresh)

        val fresh = computeFreshnessDisplay(online = true, lastRefresh = now - 5 * 60_000L, hasRealFlights = true, now = now)
        assertEquals(FreshnessTone.FRESH, fresh.tone)
        assertTrue(fresh.showRefresh)

        val stale = computeFreshnessDisplay(online = true, lastRefresh = now - 90 * 60_000L, hasRealFlights = true, now = now)
        assertEquals(FreshnessTone.STALE, stale.tone)
        assertTrue(stale.showRefresh)
    }
}
