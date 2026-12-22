package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YandexFlightHistoryTest {
    @Test fun publishedScheduleHistoryDoesNotClaimOperationalStatusOrDelays() {
        val flight = TrackedFlight(
            id = "TK0001_2026-12-08_TGD_IST",
            flightNumber = "TK0001",
            date = "2026-12-08",
            departure = FlightEndpoint(iata = "TGD", scheduledUtc = "2026-12-08T12:00:00Z"),
            arrival = FlightEndpoint(iata = "IST", scheduledUtc = "2026-12-08T14:00:00Z"),
        )
        val history = requireNotNull(yandexScheduleHistory(listOf(flight), flight.routeKey!!, 7, 100L))

        assertEquals(YANDEX_HISTORY_SOURCE, history.source)
        assertEquals(7, history.days)
        assertTrue(history.partial == true)
        assertEquals(1, history.total)
        assertNull(history.entries.single().status)
        assertNull(history.entries.single().depDelayMinutes)
        assertEquals(0, history.delayed)
        assertFalse(history.entries.single().route.isNullOrBlank())
        assertNull(yandexScheduleHistory(listOf(flight), "OTHER-ROUTE", 7, 100L))
    }
}
