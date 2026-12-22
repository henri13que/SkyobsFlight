package com.skyguard.flight

import org.junit.Assert.*
import org.junit.Test

class PersonalArchiveTest {
    private val now = java.time.Instant.parse("2027-01-05T12:00:00Z").toEpochMilli()
    private val first = TrackedFlight(id = "one", flightNumber = "EY44", status = FlightStatus.ARRIVED,
        departure = FlightEndpoint(iata = "HKG", timeZoneId = "Asia/Hong_Kong", lat = 22.3, lon = 113.9,
            scheduledUtc = "2026-12-31T23:00:00Z", actualUtc = "2026-12-31T23:10:00Z"),
        arrival = FlightEndpoint(iata = "CDG", lat = 49.01, lon = 2.55, actualUtc = "2027-01-01T11:10:00Z"))

    @Test fun partialRecoveryAndAmbiguousCodeshares() {
        val a = first.journalEntry(now)!!.copy(registration = "F-GABC")
        val b = a.copy(number = "AF999")
        val plan = a.copy(day = "2027-01-10", planned = true)
        assertEquals(listOf(plan, a), restorePeriod(listOf(plan, b), listOf(a), false))
        assertEquals(listOf(b), restorePeriod(listOf(plan, b), listOf(a), true))
        assertEquals(b, a.confirmedMatch(listOf(b)))
        assertNull(a.confirmedMatch(listOf(b, b.copy(number = "LH123"))))
        assertEquals(a, a.confirmedMatch(listOf(b, a)))
    }
    @Test fun localYearAndCodeShare() {
        val a = first.journalEntry(now)!!
        val other = first.copy(id = "two", flightNumber = "AF999").journalEntry(now)!!
        assertEquals("2027-01-01", a.day)
        assertTrue(a.alsoMatches(other))
        assertEquals(720, a.minutes)
        assertNull(a.airborne)
        assertNull(first.copy(archivedByEstimate = true).journalEntry(now))
        assertNull(first.copy(status = FlightStatus.CANCELED).journalEntry(now))
        assertNull(first.copy(status = FlightStatus.DIVERTED).journalEntry(now))
    }
    @Test fun myFr24HeaderBomQuotedNoteRepeatsAndInvalidRows() {
        val csv = "\uFEFF" + """Date,"Flight number",From,To,"Dep time","Arr time",Duration,Note
2025-01-02,AF188,"Paris, France (CDG/LFPG)",VHHH/HKG,21:10:00,16:00,11:30:00,"ignore,
notes"
2025-01-02,AF0188,LFPG/CDG,HKG,21:10,16:00,11:30,
2025-02-30,,LED,SVO,,,,
2030-01-01,,SVO,LED,,,,
2024-05-10,,LED,SVO,,,,
"""
        val today = java.time.LocalDate.parse("2026-01-01")
        val preview = parseMyFr24(csv,today,emptyList()) { null }
        assertEquals(3, preview.rows.size)
        assertEquals(1, preview.rows.count { it.planned == true })
        assertEquals(1, preview.skipped)
        assertEquals(1, preview.repeats)
        assertEquals(690, preview.rows.first().minutes)
        assertEquals("CDG", preview.rows.first().from)
        assertNull(preview.rows.last().minutes)
        assertTrue(parseMyFr24(csv,today,preview.rows) { null }.rows.isEmpty())
    }
    @Test fun sampleFileIsIdempotent() {
        val file = listOf(java.io.File("../docs/myfr24-example.csv"), java.io.File("docs/myfr24-example.csv")).first { it.isFile }
        val text = file.readText()
        val today = java.time.LocalDate.of(2026,12,19)
        val plan = parseMyFr24(text, today, emptyList()) { null }
        assertEquals(2, plan.rows.size)
        assertEquals(1, plan.repeats)
        assertEquals(1, plan.skipped)
        assertEquals(0, parseMyFr24(text, today, plan.rows) { null }.rows.size)
    }

    @Test fun airborneUsesOnlyActualRunwayEvents() {
        val actual = first.copy(takeoffUtc = "2026-12-31T23:20:00Z", touchdownUtc = "2027-01-01T11:00:00Z")
        assertEquals(700,actual.journalEntry(now)?.airborne)
        assertNull(actual.copy(takeoffUtc = null).journalEntry(now)?.airborne)
    }

    @Test fun minimalFileWithIcaoAndNoNumbers() {
        val row = parseMyFr24("Date;Origin;Destination\n2026-01-01;EGLL;LFPG",
            java.time.LocalDate.parse("2026-01-02"),emptyList()) { null }.rows.single()
        assertEquals("EGLL",row.from)
        assertTrue(row.number.isEmpty())
    }
}
