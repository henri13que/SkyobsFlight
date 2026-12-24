package com.skyguard.flight

import org.junit.Assert.*
import org.junit.Test

class TripImportTest {
    @Test fun documentedExamplesProduceTheSameTwoHourTransfer() {
        fun example(ext: String): List<TrackedFlight> {
            val file = java.io.File("../SkyGuard-demo.$ext")
            return parseTrip(file.readText()).map { requireNotNull(it.flight) }
        }
        val csv = example("csv")
        val calendar = example("ics")
        assertEquals(listOf("TGD", "IST"), csv.map { it.departure?.iata })
        assertEquals(csv.map { it.legKey }, calendar.map { it.legKey })
        assertEquals(csv.map { it.departure?.scheduledInstant }, calendar.map { it.departure?.scheduledInstant })
        assertEquals(csv.map { it.arrival?.scheduledInstant }, calendar.map { it.arrival?.scheduledInstant })
        assertEquals(120L, java.time.Duration.between(csv.first().arrival?.scheduledInstant,
            csv.last().departure?.scheduledInstant).toMinutes())
    }

    @Test fun calendarEventUsesAirportZonesAndRejectsAmbiguousRoutes() {
        val start = java.time.Instant.parse("2027-02-10T22:30:00Z").toEpochMilli()
        val end = start + 5400000L
        val event = eventFlight("TK1086 TGD → IST", start, end)!!
        assertEquals("2027-02-10T23:30", event.departure?.scheduled)
        assertEquals("2027-02-11T03:00", event.arrival?.scheduled)
        assertNull(eventFlight("TK1086 TGD → IST TK1087 IST → TGD", start, end))
        assertNull(eventFlight("TK1086 TGD → IST", end, start))
        assertNull(eventFlight("Meeting", start, end))
    }

    @Test fun pdfRequiresOneExplicitRouteAndDate() {
        val row = pdfFlight("TK 1086 TGD - IST 10.02.2027 23:30 11.02.2027 03:00")!!
        assertEquals("2027-02-11T03:00", row.arrival?.scheduled)
        assertNotNull(pdfFlight("TK1086 TGD → IST 2027-02-10"))
        assertNull(pdfFlight("TK1086 TGD → IST"))
        assertNull(pdfFlight("TK1086 TGD → IST 2027-02-10 23:30 03:00"))
    }

    @Test fun csv() {
        val data = "\uFEFF" + TRIP_HEADER + ",note\n" +
            "TK1086,2026-12-07,TGD,IST,23:30,2026-12-08,03:00,\"Билет, один\"\n" +
            "bad,row\nTK1086,2026-12-07,TGD,IST,,,,повтор"
        val rows = parseTrip(data)
        assertEquals(3, rows.size)
        assertEquals("2026-12-08", rows.first().flight!!.arrival?.scheduledDate)
        assertNull(rows[1].flight)
        assertTrue(rows.last().duplicate)
        assertTrue(rows.first().flight!!.importMatches(rows.last().flight!!))
    }

    @Test fun calendar() {
        val rows = parseTrip("""
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            SUMMARY:Рейс TK 1086 TGD →
              IST
            DTSTART:20261207T223000Z
            DTEND:20261208T000000Z
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:No flight
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:TK 1086 TGD → IST
            END:VEVENT
            END:VCALENDAR
        """.trimIndent())
        assertEquals("2026-12-07T23:30", rows[0].flight!!.departure?.scheduled)
        assertEquals("2026-12-08T03:00", rows[0].flight!!.arrival?.scheduled)
        assertEquals(2, rows.size)
        assertNull(rows[1].flight)
        assertTrue(parseTrip("BEGIN:VCALENDAR\nBEGIN:VEVENT\nSUMMARY:Lunch\nEND:VEVENT\nEND:VCALENDAR").isEmpty())
    }

    @Test fun wholeCalendarWithFlightInTheDescription() {
        val meetings = (1..400).joinToString("\n") { "BEGIN:VEVENT\nSUMMARY:Meeting $it\nDESCRIPTION:Welcome to the office\nEND:VEVENT" }
        val rows = parseTrip("BEGIN:VCALENDAR\n$meetings\n" + """
            BEGIN:VEVENT
            SUMMARY:Перелёт
            DESCRIPTION:Turkish Airlines TK 1086\\, TGD-IST\\nWe look forward to
              seeing you
            DTSTART;TZID=Central Europe:20261207T233000
            DTEND:20261208T030000
            BEGIN:VALARM
            DESCRIPTION:Reminder
            END:VALARM
            END:VEVENT
            END:VCALENDAR
        """.trimIndent())
        val flight = rows.single().flight!!
        assertEquals("TK1086", flight.flightNumber)
        assertEquals("2026-12-07T23:30", flight.departure?.scheduled)
        assertEquals("2026-12-08T03:00", flight.arrival?.scheduled)
    }

    @Test fun phoneCalendarReadsTheDescriptionButTheTitleDecides() {
        val start = java.time.Instant.parse("2027-02-10T22:30:00Z").toEpochMilli()
        val end = start + 5400000L
        assertEquals("TK1086", eventFlight("Flight to Istanbul", start, end, "Flight TK1086, TGD → IST")?.flightNumber)
        assertEquals("IST", eventFlight("TK1086 TGD → IST", start, end, "Return TK1087 IST → TGD")?.arrival?.iata)
        assertNull(eventFlight("Trip", start, end, "TK1086 TGD → IST, TK1087 IST → TGD"))
        assertNull(eventFlight("Party", start, end, "Come one to all, bus B2 15"))
    }

    @Test fun invalidTimeAndQuotes() {
        assertNull(csvFields("\"broken", ','))
        assertEquals(listOf("a\"b", ""), csvFields("\"a\"\"b\",", ','))
        assertTrue(runCatching { calendarTime("DTSTART;TZID=Europe/Paris", "20261025T023000", "UTC") }.isFailure)
    }

    @Test fun risk() {
        val a = manualFlight("TK1086","2026-12-07","TGD","IST","23:30","2026-12-08","03:00")!!
        val b = manualFlight("TK1087","2026-12-08","IST","TGD","03:35","2026-12-08","04:50")!!
        val trip = PassengerTrip("test","Trip",listOf(a,b).map { TripFlightRef.fromFlight(it) }, 45)
        val now = java.time.Instant.parse("2026-12-07T20:00:00Z").toEpochMilli()
        assertEquals(35L, connectionAlerts(listOf(trip), listOf(a,b), now).single().minutes)
        assertTrue(connectionAlerts(listOf(trip.copy(connectionBufferMinutes = 30)), listOf(a,b), now).isEmpty())
    }
}
