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
    @Test fun multiTrackerAutoDetectImport() {
        val zones = mapOf(
            "FRA" to AirportEntry("FRA", "EDDF", "Франкфурт", "Frankfurt", "Франкфурт", "Frankfurt", "DE", 50.03, 8.57, timeZoneId = "Europe/Berlin"),
            "JFK" to AirportEntry("JFK", "KJFK", "Нью-Йорк", "New York", "Нью-Йорк", "New York", "US", 40.64, -73.78, timeZoneId = "America/New_York"),
            "SVO" to AirportEntry("SVO", "UUEE", "Шереметьево", "Sheremetyevo", "Москва", "Moscow", "RU", 55.97, 37.41, timeZoneId = "Europe/Moscow"),
            "LED" to AirportEntry("LED", "ULLI", "Пулково", "Pulkovo", "Санкт-Петербург", "Saint Petersburg", "RU", 59.80, 30.26, timeZoneId = "Europe/Moscow"),
            "IST" to AirportEntry("IST", "LTFM", "Стамбул", "Istanbul", "Стамбул", "Istanbul", "TR", 41.27, 28.75, timeZoneId = "Europe/Istanbul"),
            "LHR" to AirportEntry("LHR", "EGLL", "Хитроу", "Heathrow", "Лондон", "London", "GB", 51.47, -0.45, timeZoneId = "Europe/London"),
            "CDG" to AirportEntry("CDG", "LFPG", "Шарль-де-Голль", "CDG", "Париж", "Paris", "FR", 49.00, 2.55, timeZoneId = "Europe/Paris"),
        )
        val today = LocalDate.of(2026, 12, 19)

        val flighty = listOf(
            "Date,Airline,Flight,From,To,Dep Terminal,Dep Gate,Arr Terminal,Arr Gate,Canceled,Diverted To,Gate Departure (Scheduled),Gate Departure (Actual),Take off (Scheduled),Take off (Actual),Landing (Scheduled),Landing (Actual),Gate Arrival (Scheduled),Gate Arrival (Actual),Aircraft Type Name,Tail Number,PNR,Seat,Seat Type,Cabin Class,Flight Reason,Notes,Flight Flighty ID",
            "2026-01-15,LH,400,FRA,JFK,1,Z15,1,4,false,,2026-01-15T11:00,2026-01-15T11:05,2026-01-15T11:20,2026-01-15T11:22,2026-01-15T13:45,2026-01-15T13:50,2026-01-15T13:55,2026-01-15T14:00,Boeing 747-8,D-ABYT,ABC123,12A,WINDOW,BUSINESS,WORK,Upper deck,fl-1",
            "2026-01-16,LH,401,JFK,FRA,1,,1,,true,,2026-01-16T16:00,,,,,,,Boeing 747-8,D-ABYT,,12A,WINDOW,BUSINESS,WORK,,fl-2",
        ).joinToString("\n")
        val f = parseMyFr24(flighty, today, emptyList(), zones::get)
        assertEquals("Flighty", f.source)
        assertEquals(1, f.rows.size)
        assertEquals(1, f.skipped)
        assertEquals("LH400", f.rows[0].number)
        assertEquals("11:05", f.rows[0].clock)
        assertEquals("14:00", f.rows[0].arrivalClock)
        assertEquals(535, f.rows[0].minutes)
        assertEquals("Boeing 747-8", f.rows[0].model)
        assertEquals("D-ABYT", f.rows[0].registration)
        assertEquals("12A", f.rows[0].seatNumber)
        assertEquals("Window", f.rows[0].seat)
        assertEquals("Business", f.rows[0].cabin)
        assertEquals("Business", f.rows[0].reason)
        assertEquals("Upper deck", f.rows[0].note)
        assertEquals("Flighty", f.rows[0].importSource)

        val byAir = listOf(
            "flight_code,departure_airport_code,arrival_airport_code,scheduled_departure,scheduled_arrival,actual_departure,actual_arrival,booking_code,seat_number,seat_type,seat_class,purpose,notes,ownership,byair_flight_id,byair_codeshare_id",
            "SU 100,SVO,LED,2026-02-10 08:00,2026-02-10 09:25,2026-02-10 08:05,2026-02-10 09:30,XYZ789,4F,window,economy,leisure,Morning hop,MINE,ba-1,",
        ).joinToString("\n")
        val ba = parseMyFr24(byAir, today, emptyList(), zones::get)
        assertEquals("byAir", ba.source)
        assertEquals("2026-02-10", ba.rows[0].day)
        assertEquals("SU100", ba.rows[0].number)
        assertEquals("08:05", ba.rows[0].clock)
        assertEquals("09:30", ba.rows[0].arrivalClock)
        assertEquals(85, ba.rows[0].minutes)
        assertEquals("Economy", ba.rows[0].cabin)
        assertEquals("Leisure", ba.rows[0].reason)
        assertEquals("byAir", ba.rows[0].importSource)

        val byAirLegacy = listOf(
            "flight_date,departure_time,arrival_time,flight_code,departure_airport_code,arrival_airport_code,seat_number,seat_type,seat_class,purpose,notes,byair_flight_id",
            "2025-11-05,14:10,16:40,TK414,SVO,IST,18A,aisle,business,business,,ba-legacy-1",
        ).joinToString("\n")
        val bal = parseMyFr24(byAirLegacy, today, emptyList(), zones::get)
        assertEquals("byAir", bal.source)
        assertEquals("2025-11-05", bal.rows[0].day)
        assertEquals("TK414", bal.rows[0].number)

        val openFlights = listOf(
            "Date,From,To,Flight_Number,Airline,Distance,Duration,Seat,Seat_Type,Class,Reason,Plane,Registration,Trip,Note,From_OID,To_OID,Airline_OID,Plane_OID",
            "2024-06-15 14:30,JFK,LHR,BA177,British Airways,3451,07:25,11A,W,C,B,Boeing 777-200,G-YMMB,,Overnight,3797,507,1355,100",
            "20.07.2024,CDG,IST,AF1390,Air France,1400,03:30,22C,A,Y,L,Airbus A320,F-GKXM,,Summer,1382,1701,137,200",
        ).joinToString("\n")
        val ofl = parseMyFr24(openFlights, today, emptyList(), zones::get)
        assertEquals("OpenFlights", ofl.source)
        assertEquals(2, ofl.rows.size)
        assertEquals("2024-06-15", ofl.rows[0].day)
        assertEquals("14:30", ofl.rows[0].clock)
        assertEquals(445, ofl.rows[0].minutes)
        assertEquals("Business", ofl.rows[0].cabin)
        assertEquals("Window", ofl.rows[0].seat)
        assertEquals("3797", ofl.rows[0].depId)
        assertEquals("2024-07-20", ofl.rows[1].day)
        assertEquals("Economy", ofl.rows[1].cabin)
        assertEquals("OpenFlights", ofl.rows[0].importSource)

        val aita = listOf(
            "user:",
            "uuid-1",
            "trips:",
            "Ownership.MINE;trip-1",
            "flights:",
            "BUSINESS;14C;None;None;None;None;search;EY;1261;A321;SVO;IST;2025-05-10T09:00:00;2025-05-10T13:30:00;2025-05-10T09:00:00;2025-05-10T13:30:00;2025-05-01T10:00:00",
            "hotels:",
            "Hotel One",
            "Ownership.OTHER;trip-2",
            "flights:",
            "ECONOMY;20A;None;None;None;None;search;LH;100;A320;FRA;MUC;2025-06-01T08:00:00;2025-06-01T09:00:00;2025-06-01T08:00:00;2025-06-01T09:00:00;2025-05-01T10:00:00",
            "hotels:",
        ).joinToString("\n")
        val ai = parseMyFr24(aita, today, emptyList(), zones::get)
        assertEquals("App in the Air", ai.source)
        assertEquals(1, ai.rows.size)
        assertEquals("2025-05-10", ai.rows[0].day)
        assertEquals("SVO", ai.rows[0].from)
        assertEquals("IST", ai.rows[0].to)
        assertEquals("EY1261", ai.rows[0].number)
        assertEquals("12:00", ai.rows[0].clock)
        assertEquals("16:30", ai.rows[0].arrivalClock)
        assertEquals(270, ai.rows[0].minutes)
        assertEquals("A321", ai.rows[0].model)
        assertEquals("14C", ai.rows[0].seatNumber)
        assertEquals("Business", ai.rows[0].cabin)
        assertEquals("App in the Air", ai.rows[0].importSource)
    }
}
