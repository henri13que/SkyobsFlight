package com.skyguard.flight

import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AircraftPhotoTest {
    @Test fun sameAircraftRequired() {
        val aircraft = AirportDataAircraft("D-ABYF", "3C4B26")
        assertTrue(aircraft.matches("DABYF", "3c4b26"))
        assertFalse(aircraft.matches("FHTYD", "3c4b26"))
        assertFalse(aircraft.matches("DABYF", "3c4b27"))
    }

    @Test fun largerPhotoThenSmallerWhenDecodeFails() = runBlocking {
        val result = Gson().fromJson("""{"photos":[{"thumbnail_large":{"src":"https://t.plnspttrs.net/large.jpg"},"thumbnail":{"src":"https://t.plnspttrs.net/small.jpg"},"photographer":"Photo Author","link":"https://www.planespotters.net/photo/1849016"}]}""",PlanespottersResponse::class.java)
        val options = result.pictures("F HTYD")
        val attempts = mutableListOf<String>()
        val photo = firstDecoded(options + options,mutableSetOf()) {
            attempts += it.url
            it.url.endsWith("small.jpg")
        }
        assertEquals(listOf("https://t.plnspttrs.net/large.jpg","https://t.plnspttrs.net/small.jpg"),attempts)
        assertEquals("FHTYD",photo?.registration)
        assertEquals("Photo Author",photo?.author)
    }

    @Test fun airportDataCreditAndLink() {
        val image = AirportDataImage("https://airport-data.com/images/aircraft/thumbnails/001/956/001956859.jpg",
            "https://airport-data.com/aircraft/photo/001956859","Ronald")
        assertEquals("Airport-Data", image.picture("DABYF")?.credit)
        assertNull(image.copy(photographer="").picture("DABYF"))
        assertNull(image.copy(image="https://example.org/x").picture("DABYF"))
    }

    @Test fun registrationAndCache() {
        assertEquals("F-HTYD",commonsRegistration("F HTYD"))
        assertEquals("F-HTYD",commonsRegistration("f-htyd"))
        val empty = PhotoRecord(PhotoResult(null,"missing"),1000,86400000L)
        assertTrue(empty.fresh(1001))
        assertFalse(empty.fresh(86401000L))
        assertFalse(empty.fresh(999))
    }
}
