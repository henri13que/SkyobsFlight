package com.skyguard.flight

import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AviationRegistryDataTest {
    @Test
    fun bundledAirlineDirectoryContainsAtLeastOneThousandCodeRecords() {
        val primary = asset("optd_airline_best_known_so_far.csv").bufferedReader().useLines {
            AirlineSnapshot.parseOptdAirlinesCsv(it, LocalDate.parse("2026-12-08"))
        }
        val defunct = asset("optd_airline_best_known_so_far.csv").bufferedReader().useLines {
            AirlineSnapshot.parseDefunctIataCodes(it, LocalDate.parse("2026-12-08"))
        }
        val supplemental = asset("airline-registry-optd.csv").bufferedReader().useLines(AirlineSnapshot::parse)
        val entries = AirlineSnapshot.mergeSupplementalMappings(primary, supplemental, defunct)
        val pairedCodes = entries.count { it.iata.isNotBlank() && it.icao.isNotBlank() }

        // Defunct airlines (212 closed IATA codes incl. Air Carnival 2S) are now filtered out.
        assertTrue("Only ${entries.size} active airline code records were parsed", entries.size >= 900)
        assertTrue("Only $pairedCodes IATA/ICAO mappings were parsed", pairedCodes >= 800)
        assertEquals(entries.size, entries.map { "${it.iata}|${it.icao}" }.toSet().size)
        assertTrue(entries.any { it.iata == "W6" && it.icao == "WZZ" })
        assertTrue("Defunct 2S Air Carnival must be excluded", entries.none { it.iata == "2S" && it.nameEn == "Air Carnival" })
        assertTrue("2S must resolve to Southwind Airlines", AviationRegistry.findAirline("2S")?.nameEn == "Southwind Airlines")
        assertEquals("Southwind Airlines", carrierLabel("2S", "Southwind Airlines"))
        assertTrue(entries.all { it.iata.isNotBlank() || it.icao.isNotBlank() })
    }

    @Test
    fun bundledBrandAccentsCoverAtLeastFiveHundredAirlinesAndBothCodes() {
        val accents = asset("airline-brand-accents.txt").bufferedReader().useLines(AirlineSnapshot::parseBrandAccents)
        assertTrue(accents.size >= 500)
        assertEquals(accents.size, accents.map { it.iata }.toSet().size)
        assertEquals(accents.size, accents.map { it.icao }.toSet().size)
        assertTrue(accents.zipWithNext().all { (first, second) -> first.fleet >= second.fleet })

        val lookup = accents.associateBy { it.iata } + accents.associateBy { it.icao }
        val american = lookup.getValue("AA")
        assertEquals(0xFF000000 or american.rgb, AviationRegistry.airlineBrandColor("aa", lookup))
        assertEquals(AviationRegistry.airlineBrandColor("AA", lookup), AviationRegistry.airlineBrandColor("AAL", lookup))
        assertEquals(null, AviationRegistry.airlineBrandColor("AA", mapOf("AA" to american.copy(icao = "ZZZ"))))
    }

    @Test
    fun optdAirlineParserSkipsExpiredFutureAndNonAirlineRecords() {
        val header = listOf(
            "pk", "env_id", "validity_from", "validity_to", "3char_code", "2char_code", "num_code",
            "name", "name2", "alliance_code", "alliance_status", "type", "wiki_link", "alt_names",
            "bases", "key", "version", "parent_pk_list",
        ).joinToString("^")
        fun row(pk: String, from: String, to: String, icao: String, iata: String, name: String) = listOf(
            pk, "", from, to, icao, iata, "", name, "", "", "", "", "", "", "", "", "1", "",
        ).joinToString("^")
        val entries = AirlineSnapshot.parseOptdAirlinesCsv(
            sequenceOf(
                header,
                row("air-current-v1", "2020-01-01", "", "ABC", "ZZ", "Current Air"),
                row("air-expired-v1", "2010-01-01", "2020-01-01", "OLD", "OL", "Expired Air"),
                row("air-future-v1", "2027-01-01", "", "NEW", "NW", "Future Air"),
                row("trn-rail-v1", "2020-01-01", "", "RAI", "RR", "Rail Company"),
            ),
            LocalDate.parse("2026-12-08"),
        )

        assertEquals(listOf("Current Air"), entries.map(AirlineEntry::nameEn))
    }

    @Test
    fun bundledAirportDictionaryContainsTensOfThousandsOfIdentifiedAirports() {
        val entries = asset("ourairports-airports.csv").bufferedReader().useLines(AirportSnapshot::parseOurAirportsCsv)
        val standardCodeEntries = entries.count { it.iata.isNotBlank() || it.icao.isNotBlank() }

        assertTrue("Only ${entries.size} airport identities were parsed", entries.size >= 50_000)
        assertTrue("Only $standardCodeEntries airports have IATA/ICAO codes", standardCodeEntries >= 10_000)
        assertTrue(entries.any { it.lookupCode.isBlank() && !it.ident.isNullOrBlank() })

        val curated = asset("airport-registry-2026-12.txt").bufferedReader().useLines(AirportSnapshot::parse)
        val svo = AirportSnapshot.merge(curated, entries).single { it.icao == "UUEE" }
        assertEquals("SVO", svo.iata)
        assertEquals("UUEE", svo.ident)
        assertEquals("Europe/Moscow", svo.timeZoneId)

        val updated = svo.copy(iata = "", timeZoneId = null, elevationMeters = 200)
        val other = svo.copy(icao = "UUDD", ident = "UUDD", timeZoneId = null)
        val refreshed = AirportSnapshot.merge(listOf(updated, other), listOf(svo))
        assertEquals(svo.copy(elevationMeters = 200), refreshed.single { it.icao == "UUEE" })
        assertEquals(other, refreshed.single { it.icao == "UUDD" })
    }

    @Test
    fun manualFlightWithTimesNeedsOnlyTheFirstPartOfTheDirectory() {
        fun flight() = manualFlight("SU1234", "2026-12-27", "SVO", "LED", "10:00", "2026-12-27", "11:30")
        val original = AviationRegistry.AIRPORTS
        val complete = AviationRegistry.hasImportedAirports
        try {
            AviationRegistry.replaceAirportData(
                asset("airport-registry-2026-12.txt").bufferedReader().useLines(AirportSnapshot::parse), complete = false,
            )
            assertTrue(AviationRegistry.airportTimeZonesLoaded.value)
            assertEquals("The full directory must still be loaded later", complete, AviationRegistry.hasImportedAirports)
            assertEquals("2026-12-27T07:00:00Z", flight()?.departure?.scheduledUtc)
        } finally {
            AviationRegistry.replaceAirportData(original, complete = false)
        }
    }

    @Test
    fun ourAirportsParserHandlesQuotedNamesAndIcaoOnlyEntries() {
        val entries = AirportSnapshot.parseOurAirportsCsv(
            sequenceOf(
                "id,ident,type,name,latitude_deg,longitude_deg,elevation_ft,continent,iso_country,iso_region,municipality,scheduled_service,icao_code,iata_code,gps_code,local_code,home_link,wikipedia_link,keywords",
                "1,TEST,small_airport,\"Airport, Example\",10,20,30,EU,GB,GB-ENG,Example City,no,EGAA,,,TEST,,,",
                "2,ZZZZ,small_airport,ICAO Field,11,21,31,EU,GB,GB-ENG,Example City,no,EGAB,,,,,,",
            ),
        )

        assertEquals("Airport, Example", entries.first { it.icao == "EGAA" }.nameEn)
        assertEquals("EGAB", entries.first { it.icao == "EGAB" }.lookupCode)
    }

    private fun asset(name: String): File = listOf(
        File("src/main/assets/$name"),
        File("app/src/main/assets/$name"),
    ).firstOrNull(File::isFile) ?: error("Could not find main asset $name")
}