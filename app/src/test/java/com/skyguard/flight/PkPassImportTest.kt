package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PkPassImportTest {
    private val passJson = """
        {
          "description": "Flight pass",
          "boardingPass": {
            "transitType": "PKTransitTypeAir",
            "backFields": [{"key": "bag", "label": "Baggage", "value": "1 cabin bag"}]
          },
          "semantics": {
            "airlineCode": "BA", "flightNumber": 125,
            "departureAirportCode": "LGW", "destinationAirportCode": "TGD",
            "originalDepartureDate": "2027-01-09T00:15:00+01:00",
            "departureLocationTimeZone": "Europe/London",
            "originalBoardingDate": "2027-01-08T22:40:00Z",
            "departureTerminal": "N", "departureGate": "42", "boardingGroup": "2",
            "departureCityName": "London", "destinationCityName": "Podgorica",
            "originalArrivalDate": "2027-01-09T03:00:00+01:00",
            "destinationTerminal": "1", "destinationGate": "B5",
            "airlineName": "British Airways", "ticketFareClass": "Economy",
            "membershipProgramStatus": "Gold", "priorityStatus": "Priority",
            "securityScreening": "Fast lane", "boardingSequenceNumber": "055",
            "seats": [{"seatNumber": "17C"}], "confirmationNumber": "ABC123",
            "passengerName": {"givenName": "Alex", "familyName": "Example"}
          },
          "barcodes": [
            {"format": "PKBarcodeFormatCode128", "message": "ignored"},
            {"format": "PKBarcodeFormatAztec", "message": "Opaque 123 ", "messageEncoding": "iso-8859-1"}
          ]
        }
    """.trimIndent()

    @Test
    fun readsWalletFallbackBarcodeAndLocalDepartureDate() {
        val hash = MessageDigest.getInstance("SHA-1").digest(passJson.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val pass = PkPassImport.read(zip("pass.json" to passJson, "manifest.json" to """{"pass.json":"$hash"}"""))
        assertEquals("Opaque 123 ", pass.rawValue)
        assertEquals(BarcodeDisplayFormat.AZTEC, pass.safeOriginalFormat)
        assertEquals("ISO-8859-1", pass.pkPassEncoding)
        assertEquals("LGW → TGD", pass.routeLabel)
        assertEquals("2027-01-08", pass.flightDateIso)
        assertEquals("Alex Example", pass.passengerName)
        assertEquals("23:15", pass.pkPassFlightFields?.departureTime)
        assertEquals("22:40", pass.pkPassFlightFields?.boardingTime)
        assertEquals("N", pass.pkPassFlightFields?.departureTerminal)
        assertEquals("42", pass.pkPassFlightFields?.departureGate)
        assertEquals("2", pass.pkPassFlightFields?.boardingGroup)
        assertEquals("London", pass.pkPassFlightFields?.departureCity)
        assertEquals("Podgorica", pass.pkPassFlightFields?.arrivalCity)
        assertEquals("03:00", pass.pkPassFlightFields?.arrivalTime)
        assertEquals("2027-01-09T02:00:00Z", pass.pkPassFlightFields?.arrivalInstantIso)
        assertEquals("1", pass.pkPassFlightFields?.arrivalTerminal)
        assertEquals("B5", pass.pkPassFlightFields?.arrivalGate)
        assertEquals("British Airways", pass.pkPassFlightFields?.carrierName)
        assertEquals("Economy", pass.pkPassFlightFields?.fareClass)
        assertEquals("Gold", pass.pkPassFlightFields?.membershipStatus)
        assertEquals("Priority", pass.pkPassFlightFields?.priorityStatus)
        assertEquals("Fast lane", pass.pkPassFlightFields?.securityScreening)
        assertEquals("055", pass.sequence)
        assertEquals("17C", pass.seat)
        assertEquals("ABC123", pass.pnr)
        assertEquals(listOf(PkPassDetail("Baggage", "1 cabin bag")), pass.pkPassDetails)
    }

    @Test
    fun keepsGenericWalletCodeWithoutInventingFlight() {
        val json = """{"description":"Event","barcode":{"format":"PKBarcodeFormatQR","message":"123"}}"""
        val pass = PkPassImport.read(zip("pass.json" to json))
        assertEquals("Event", pass.pkPassTitle)
        assertEquals(null, pass.flightNumber)
        assertFalse(pass.isIataBcbp)
    }

    @Test
    fun rejectsPathsAndInvalidManifest() {
        assertThrows(PkPassImport.Invalid::class.java) {
            PkPassImport.read(zip("pass.json" to passJson, "../image.png" to "ignored"))
        }
        assertThrows(PkPassImport.Invalid::class.java) {
            PkPassImport.read(zip("pass.json" to passJson, "manifest.json" to """{"pass.json":"bad"}"""))
        }
        assertThrows(PkPassImport.Invalid::class.java) {
            PkPassImport.read(zip("pass.json" to " ".repeat(256 * 1024 + 1)))
        }
    }

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { stream ->
        ZipOutputStream(stream).use { zip ->
            files.forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray().inputStream()
}
