package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class TripEventsTest {

    @Test
    fun `parses schema org LodgingReservation from HTML confirmation locally`() {
        val html = """
            <html><head>
            <script type="application/ld+json">
            {
              "@context": "http://schema.org",
              "@type": "LodgingReservation",
              "reservationNumber": "4829103847",
              "provider": { "@type": "Organization", "name": "Booking.com" },
              "reservationFor": {
                "@type": "Hotel",
                "name": "Hotel Artemide",
                "address": {
                  "@type": "PostalAddress",
                  "streetAddress": "Via Nazionale 22",
                  "addressLocality": "Rome",
                  "postalCode": "00184",
                  "addressCountry": "IT"
                },
                "geo": { "@type": "GeoCoordinates", "latitude": 41.9012, "longitude": 12.4918 }
              },
              "checkinTime": "2027-01-02T14:00:00+01:00",
              "checkoutTime": "2027-01-05T11:00:00+01:00",
              "lodgingUnitDescription": "Superior Double Room"
            }
            </script>
            </head><body>Confirmation</body></html>
        """.trimIndent()

        val events = TripDocumentParser.parseDocumentBytes(
            html.toByteArray(StandardCharsets.UTF_8),
            "booking-rome.html",
            "text/html",
        )
        assertEquals(1, events.size)
        val ev = events.single()
        assertEquals("hotel", ev.kind)
        assertEquals("Hotel Artemide", ev.title)
        assertEquals("2027-01-02", ev.startDate)
        assertEquals("14:00", ev.startTime)
        assertEquals("2027-01-05", ev.endDate)
        assertEquals("11:00", ev.endTime)
        assertEquals(3, ev.nightsCount())
        assertEquals("4829103847", ev.confirmationCode)
        assertEquals("Booking.com", ev.provider)
        assertEquals("Superior Double Room", ev.roomOrDetails)
        assertEquals("Rome", ev.city)
        assertTrue(ev.address!!.contains("Via Nazionale 22"))
        assertEquals(41.9012, ev.lat!!, 0.0001)
        assertEquals(12.4918, ev.lon!!, 0.0001)
        assertEquals("booking-rome.html", ev.docFileName)
        assertEquals("text/html", ev.docMime)
    }

    @Test
    fun `decodes multipart EML with base64 HTML TrainReservation locally`() {
        val innerHtml = """
            <html><body><script type="application/ld+json">
            {
              "@context": "https://schema.org",
              "@type": "TrainReservation",
              "reservationNumber": "FR9912AB",
              "provider": { "@type": "Organization", "name": "Trenitalia" },
              "reservationFor": {
                "@type": "TrainTrip",
                "trainNumber": "Frecciarossa 9532",
                "departureStation": { "@type": "TrainStation", "name": "Roma Termini" },
                "arrivalStation": { "@type": "TrainStation", "name": "Milano Centrale" },
                "departureTime": "2027-01-05T12:10:00+01:00",
                "arrivalTime": "2027-01-05T15:09:00+01:00"
              },
              "reservedTicket": {
                "@type": "Ticket",
                "ticketedSeat": { "@type": "Seat", "seatSection": "4", "seatNumber": "12A" }
              }
            }
            </script></body></html>
        """.trimIndent()
        val b64 = Base64.getMimeEncoder().encodeToString(innerHtml.toByteArray(StandardCharsets.UTF_8))
        val eml = """
            From: noreply@trenitalia.it
            Subject: Your Train Ticket
            MIME-Version: 1.0
            Content-Type: multipart/alternative; boundary="bnd42"

            --bnd42
            Content-Type: text/plain; charset=utf-8

            Plain summary
            --bnd42
            Content-Type: text/html; charset=utf-8
            Content-Transfer-Encoding: base64

            $b64
            --bnd42--
        """.trimIndent()

        val events = TripDocumentParser.parseDocumentBytes(
            eml.toByteArray(StandardCharsets.UTF_8),
            "ticket.eml",
            "message/rfc822",
        )
        assertEquals(1, events.size)
        val ev = events.single()
        assertEquals("train", ev.kind)
        assertEquals("Roma Termini", ev.fromStation)
        assertEquals("Milano Centrale", ev.toStation)
        assertEquals("Frecciarossa 9532", ev.trainNumber)
        assertEquals("4", ev.coach)
        assertEquals("12A", ev.seat)
        assertEquals("FR9912AB", ev.confirmationCode)
        assertEquals("2027-01-05", ev.startDate)
        assertEquals("12:10", ev.startTime)
        assertEquals("15:09", ev.endTime)
        assertEquals("message/rfc822", ev.docMime)
        assertNull(ev.nightsCount())
    }

    @Test
    fun `falls back to heuristic text and quoted-printable decoding`() {
        val qp = "Hotel: Grand =D0=9E=D1=82=D0=B5=D0=BB=D1=8C\nCheck-in: 2027-02-10\nCheck-out: 2027-02-14\nConfirmation: BK9921\nAddress: Nevsky 10"
        val decoded = TripDocumentParser.decodeQuotedPrintable(qp)
        assertTrue(decoded.contains("Отель"))
        val events = TripDocumentParser.parseHeuristicText(decoded, "hotel.html")
        assertEquals(1, events.size)
        assertEquals("hotel", events[0].kind)
        assertEquals("2027-02-10", events[0].startDate)
        assertEquals("2027-02-14", events[0].endDate)
        assertEquals(4, events[0].nightsCount())
        assertEquals("BK9921", events[0].confirmationCode)
    }

    @Test
    fun `encrypted skyobs-wallet backup preserves tripEvents round-trip`() {
        val ev = TripEvent(
            id = "ev-hotel-1",
            kind = "hotel",
            title = "Hotel Artemide",
            localTitle = "Hotel Artemide Roma",
            startDate = "2027-01-02",
            endDate = "2027-01-05",
            city = "Rome",
            address = "Via Nazionale 22",
            lat = 41.9012,
            lon = 12.4918,
            confirmationCode = "4829103847",
            provider = "Booking.com",
        )
        val bundle = WalletBackupBundle(
            baggageItems = emptyList(),
            loungeCards = emptyList(),
            travelWalletItems = emptyList(),
            tripEvents = listOf(ev),
        )
        val encoded = WalletBackup.encode(bundle, "skyobs-test-passphrase-2027")
        val decoded = WalletBackup.decode(encoded, "skyobs-test-passphrase-2027")
        assertEquals(1, decoded.tripEvents.size)
        val back = decoded.tripEvents.single()
        assertEquals("ev-hotel-1", back.id)
        assertEquals("Hotel Artemide", back.title)
        assertEquals("Hotel Artemide Roma", back.localTitle)
        assertEquals("4829103847", back.confirmationCode)
        assertEquals(3, back.nightsCount())
    }

    @Test
    fun `operatingCarrierSubtitle formats codeshare cleanly when operating differs from marketing`() {
        val flight = TrackedFlight(
            id = "tp7281",
            flightNumber = "TP7281",
            date = "2027-01-02",
            operatingCarrierIata = "AZ",
        )
        val line = operatingCarrierSubtitle(flight)
        assertNotNull(line)
        assertTrue(line!!.startsWith("↳ "))
        assertTrue(line.contains("AZ") || line.contains("ITA"))

        val same = flight.copy(operatingCarrierIata = "TP")
        assertNull(operatingCarrierSubtitle(same))
    }
}
