package com.skyguard.flight

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class AircraftMetadataParserTest {
    private val source = "https://www.planespotters.net/airframe/example"

    @Test fun extractsFirstFlightAndMsnForExactRegistration() {
        val page = Jsoup.parse("<h1>TC-JJZ Turkish Airlines Boeing 777</h1><p>Manufacturer Serial Number 44122 First Flight 23 Mar 2015 Age 11.7 Years</p>")
        val meta = AircraftMetadataParser.parseDetail(page, "TCJJZ", source)
        assertEquals(2015, meta?.referenceYear)
        assertEquals("44122", meta?.msn)
        assertEquals(source, meta?.sourceUrl)
        assertNotNull(meta?.checkedAt)
    }

    @Test fun unrelatedHeadingAndSearchResultsCannotSupplyAge() {
        val page = Jsoup.parse("<h1>TC-JJY</h1><p>TC-JJZ Age 20 years</p>")
        assertNull(AircraftMetadataParser.parseDetail(page, "TC-JJZ", source))
        assertFalse(AircraftMetadataParser.matchesRegistration("TC-JJZZ", "TC-JJZ"))
        assertNull(AircraftMetadataParser.parseDetail(
            Jsoup.parse("<h1>Search results</h1><a>TC-JJZ</a><p>Age 11 years</p>"), "TC-JJZ", source))
    }

    @Test fun deliveryDateAndUnlabelledYearsAreNotManufacturingAge() {
        val page = Jsoup.parse("<h1>TC-JJZ</h1><p>Delivered 2024 20 years of airline service Serial Number 44122</p>")
        val meta = AircraftMetadataParser.parseDetail(page, "TC-JJZ", source)
        assertNull(meta?.resolvedAge)
        assertEquals("44122", meta?.msn)
    }

    @Test fun partialModelDoesNotPreventLaterAgeAndSerialNumber() {
        val partial = SkyGuardRepository.AircraftMeta(model = "Boeing 777")
        val resolved = partial.supplementedBy(SkyGuardRepository.AircraftMeta(
            ageLabel = "11 лет", msn = "44122", referenceYear = 2015, sourceUrl = source))
        assertEquals(ageFromYear(2015), resolved.resolvedAge)
        assertEquals("44122", resolved.msn)
        assertEquals("Boeing 777", resolved.model)
        assertEquals(source, resolved.sourceUrl)
        assertEquals(resolved, resolved.supplementedBy(SkyGuardRepository.AircraftMeta()))
    }

    @Test fun conflictingSerialNumberCannotContaminateRegistry() {
        val first = SkyGuardRepository.AircraftMeta(msn = "44122", model = "Boeing 777")
        assertEquals(first, first.supplementedBy(SkyGuardRepository.AircraftMeta(msn = "99999", referenceYear = 2020)))
    }

    @Test fun pendingLookupCannotWriteToReplacementAircraft() {
        val before = TrackedFlight("test", "TK0001", aircraftReg = "TC-JJZ")
        assertTrue(SkyGuardRepository.sameAircraftIdentity(before, before.copy(aircraftReg = "tcjjz")))
        assertFalse(SkyGuardRepository.sameAircraftIdentity(before, before.copy(aircraftReg = "TC-JJY")))
        assertFalse(SkyGuardRepository.sameAircraftIdentity(before, before.copy(aircraftReg = null)))
    }

    @Test fun aircraftReplacementClearsStructuredAgeAndSource() {
        val before = TrackedFlight("test", "TK0001", aircraftReg = "TC-JJZ",
            aircraftReferenceYear = 2015, aircraftAgeSource = source, aircraftMetadataUpdatedAt = 123)
        val after = SkyGuardRepository.mergeFresh(before, before.copy(aircraftReg = "TC-JJY",
            aircraftReferenceYear = null, aircraftAgeSource = null, aircraftMetadataUpdatedAt = null))
        assertNull(after.aircraftReferenceYear)
        assertNull(after.aircraftAgeSource)
        assertNull(after.aircraftMetadataUpdatedAt)
    }
}
