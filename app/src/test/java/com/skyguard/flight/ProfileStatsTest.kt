package com.skyguard.flight

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ProfileStatsTest {
    private val assets = listOf(File("src/main/assets"),File("app/src/main/assets")).first { it.isDirectory }
    private val catalog by lazy { assets.resolve("journal-aircraft.tsv").useLines { JournalAircraftCatalog(it) } }
    private fun leg(day: String, a: String = "CDG",b: String = "HKG") =
        JournalLeg(day,a,b,"AF0188","12:30",100,model = "A320",registration = "F-TEST")
    private fun port(code: String,lon: Double) = AirportEntry(code,"", "",code,"",code,"XX", -15.0,lon)

    @Test fun calendarAndRecordUseDifferentDenominators() {
        val rows = listOf("2025-09-01","2025-09-02","2026-09-10","2026-09-11","2026-03-02","2026-03-03","2026-03-04").map { leg(it) }
        val result = journalMonths(rows)
        assertEquals("I II III IV V VI VII VIII IX X XI XII",romanMonths.joinToString(" "))
        assertEquals(4,result.totals[8])
        assertEquals("2026-03",result.record)
        assertEquals(3,result.count)
        assertEquals(rows.size,result.totals.sum())
        assertTrue(result.multipleYears)
        assertFalse(journalMonths(rows.take(2)).multipleYears)
        assertNull(journalMonths(emptyList()).record)
    }

    @Test fun worldwideAndRegionalAirportCoverage() {
        val reg = mapOf("NAN" to port("NAN",177.4),"APW" to port("APW",-172.0),"HKG" to port("HKG",113.9),"UNK" to null)
        val regions = mapOf("NAN" to "OC","APW" to "OC","HKG" to "AS")
        val rows = listOf(leg("2025-09-01","NAN","APW"),leg("2025-09-02","NAN","APW"),leg("2025-09-03","NAN","HKG"),leg("2025-09-03","UNK","HKG"))
        val world = journalAtlas(rows,reg,regions,"EU")
        assertNull(world.region)
        assertEquals(3,world.airports.size)
        assertEquals(2,world.routes.size)
        assertEquals(listOf("UNK"),world.missing)
        val pacific = journalAtlas(rows,reg,regions,"OC")
        assertEquals(2,pacific.airports.size)
        assertEquals(1,pacific.routes.size)
        val frame = atlasFrame(pacific.airports,true)
        assertTrue(frame.width < 40.0)
        assertTrue(pacific.airports.all { frame.x(it.lon) in .01..0.99 && frame.y(it.lat) in .01..0.99 })
        val one = journalAtlas(rows,reg,regions,"AS")
        assertTrue(one.routes.isEmpty())
        assertEquals(.5,atlasFrame(one.airports,true).x(113.9),0.000001)
    }

    @Test fun mapIndexCoversSnapshot() {
        val regions = assets.resolve("journal-continents.txt").readLines().associate { it.take(3) to it.takeLast(2) }
        val codes = assets.resolve("airport-registry-2026-12.txt").readLines().filterNot { it.startsWith("#") || it.isBlank() }.map { it.substringBefore('|') }
        assertTrue(codes.all { regions[it] in atlasRegions })
        assertEquals("EU",regions["CDG"])
        assertEquals("AS",regions["HKG"])
        assertEquals("OC",regions["NAN"])
    }

    @Test fun equipmentAliasesAndFamilyBreakdown() {
        val groups = listOf("Airbus A319-100","A319ceo","Airbus A320","A320-214","A20N","A321LR","A321-251NX","Airbus A321neo (A21N)","B738","Boeing 737-8AS","B38M","Boeing 777","B77W").mapNotNull(catalog::classify)
        assertEquals(mapOf("Airbus A320" to 8,"Boeing 737" to 3,"Boeing 777" to 2),aircraftCounts(groups,true,null).toMap())
        assertEquals(mapOf("A319ceo" to 2,"A320ceo" to 2,"A320neo" to 1,"A321neo" to 3),aircraftCounts(groups,false,"Airbus A320").toMap())
        assertEquals(2,aircraftCounts(groups,false,"Boeing 737").toMap()["737-800"])
        assertEquals("737 MAX 8",catalog.classify("Boeing 737 MAX 8")?.type)
        assertEquals("777-300ER",catalog.classify("Boeing 777-300ER")?.type)
        assertEquals("Boeing 777 · серия не указана",catalog.classify("Boeing 777")?.type)
        assertEquals(catalog.classify("BCS3"),catalog.classify("Airbus A220-300"))
        assertEquals(catalog.classify("Embraer ERJ-175"),catalog.classify("E75L"))
        assertNull(catalog.classify(" ()"))
        assertNull(catalog.classify("Unknown"))
        assertNull(catalog.classify("FutureJet 777")?.family)
        assertEquals("FutureJet 777",catalog.classify("FutureJet 777")?.type)
    }

    @Test fun searchDoesNotFilterProfile() {
        val row = leg("2026-09-10")
        assertTrue(row.matchesJournalQuery(" cdg "))
        assertTrue(row.matchesJournalQuery("a320"))
        assertTrue(row.matchesJournalQuery("F-test"))
        assertFalse(row.matchesJournalQuery("zzz"))
    }
}
