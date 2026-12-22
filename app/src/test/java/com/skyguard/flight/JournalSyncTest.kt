package com.skyguard.flight

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class JournalSyncTest {
    @Test fun profileCountsAndPrivacy() {
        val rows = listOf(past.copy(registration="F-ABCD"),past.copy(day="2025-01-03",registration="fabcd"))
        val lines = profileLines(rows, 15, 1, 2).joinToString()
        assertTrue(lines.contains("Повторных бортов · 1"))
        assertFalse(lines.contains("ABCD") || lines.contains("CDG") || lines.contains("AF188"))
        assertNull(registrationKey("UNKNOWN"))
    }
    @Test fun localMidnight() {
        val now = java.time.Instant.parse("2026-01-01T23:00:00Z")
        val today = now.atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        assertTrue(journalFuture(LocalDate.parse("2026-01-01"),"20:00","America/New_York",today,now))
        assertFalse(journalFuture(LocalDate.parse("2026-01-02"),"05:00","Asia/Tokyo",today,now))
    }
    private val past = JournalLeg("2025-01-02","CDG","HKG","AF188","10:00",660)
    private val future = past.copy(day="2028-01-02",planned=true)
    @Test fun independentReplacementAndManualProtection() {
        val hand = past.copy(day="2024-01-01",imported=false)
        val old = listOf(past,hand,future)
        val new = listOf(past.copy(day="2025-02-01"),future.copy(number="AF189"))
        assertEquals(3, planJournal(old,new,false,JournalMode.ADD).next.size)
        val change = planJournal(old,new,false,JournalMode.REPLACE)
        assertEquals(1,change.removed)
        assertTrue(hand in change.next)
        assertEquals(listOf(future),planJournal(old,new,true,JournalMode.SKIP).next)
        assertEquals(1,planJournal(old,new,true,JournalMode.REPLACE).updated)
        assertEquals(0,planJournal(old,old,true,JournalMode.ADD).added)
    }
    @Test fun roundTripAndAirportSuffix() {
        val text = "Date,From,To,Flight number,Dep time,Duration,Aircraft\n2028-01-02,ABC / XYZ (CDG/LFPG),HKG,AF188,10:00,11:00,Test"
        val preview = parseMyFr24(text, LocalDate.of(2026,1,1),emptyList()) { null }
        val row = preview.rows.single()
        assertEquals("CDG",row.from)
        assertEquals(true,row.planned)
        assertEquals(row,parseMyFr24(exportJournal(listOf(row)),LocalDate.of(2026,1,1),emptyList()) { null }.rows.single())
    }
    @Test fun optionalLocalJournalDryRun() {
        val file = System.getenv("SKYOBS_SAMPLE_CSV")?.let { java.io.File(it) } ?: return
        val assets = listOf(java.io.File("src/main/assets"),java.io.File("app/src/main/assets")).first { it.isDirectory }
        val ports = assets.resolve("airport-registry-2026-12.txt").bufferedReader().useLines(AirportSnapshot::parse)
        val index = ports.flatMap { listOf(it.iata to it,it.icao to it) }.toMap()
        val today = LocalDate.now()
        val preview = parseMyFr24(file.readText(),today,emptyList(),index::get)
        val future = preview.rows.filter { it.planned == true }
        val original = AviationRegistry.AIRPORTS
        val ready = try {
            AviationRegistry.replaceAirportData(ports)
            println("Time differences=" + future.count { it.timeWarning() })
            future.count { it.trackingFlight() != null }
        } finally { AviationRegistry.replaceAirportData(original) }
        val repeated = parseMyFr24(file.readText(),today,preview.rows,index::get)
        println("Journal dry run: count=" + preview.rows.size + " future=" + future.size + " ready=" + ready +
            " skipped=" + preview.skipped + " repeat additions=" + repeated.rows.size)
        assertTrue(repeated.rows.isEmpty())
    }
    @Test fun trackRejectsWrongAddressAndGaps() {
        val a = SkySample("8963c3",1000,10.0,20.0)
        val f = TrackedFlight(id="example",flightNumber="EY44",aircraftModeS="8963C3",
            skyPath=listOf(a,a.copy(time=61000,lat=10.1),a.copy(time=62000,address="8966a6"),a.copy(time=1800000)))
        assertEquals(2,f.observedSections().single().size)
        assertEquals(11,f.observedDistanceKm())
        assertNull(f.copy(aircraftModeS="8966a6").observedDistanceKm())
    }
}
