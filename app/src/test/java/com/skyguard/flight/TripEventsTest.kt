package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun `Phase 2 trip ledger summarizes paid, due+3pctFX, shares, peak overlapping holds, deadlines, and ignores cancelled`() {
        val events = listOf(
            TripEvent(
                id = "ist",
                kind = "hotel",
                title = "Hampton Istanbul",
                startDate = "2027-03-04",
                endDate = "2027-03-05",
                bookingStatus = "pay_later",
                priceAmount = 41.63,
                mandatoryFee = 1.0,
                currency = "EUR",
                freeCancelUntil = "2027-03-03",
                cardLabel = sanitizeTripCardLabel("Main"),
                externalUrl = sanitizeTripExternalUrl("https://www.hilton.com/booking/1"),
            ),
            TripEvent(
                id = "mel",
                kind = "hotel",
                title = "Next Hotel Melbourne",
                startDate = "2027-03-08",
                endDate = "2027-03-09",
                bookingStatus = "pay_later",
                priceAmount = 359.0,
                currency = "AUD",
                personalShare = parseShareFraction("1/4"),
                shareLabel = "1/4",
                depositHold = 150.0,
            ),
            TripEvent(
                id = "ctu-cancelled",
                kind = "hotel",
                title = "Hilton Kuanzhai",
                startDate = "2027-03-05",
                endDate = "2027-03-06",
                bookingStatus = "cancelled",
                priceAmount = 184.23,
                currency = "CNY",
                depositHold = 500.0,
                freeCancelUntil = "2027-03-04",
            ),
            TripEvent(
                id = "sf",
                kind = "hotel",
                title = "YOTEL San Francisco",
                startDate = "2027-03-17",
                endDate = "2027-03-18",
                bookingStatus = "pay_later",
                priceAmount = 128.01,
                mandatoryFee = 35.0,
                currency = "USD",
                depositHold = 100.0,
            ),
            TripEvent(
                id = "lax",
                kind = "hotel",
                title = "Hampton LAX",
                startDate = "2027-03-18",
                endDate = "2027-03-19",
                bookingStatus = "pay_later",
                priceAmount = 86.0,
                currency = "USD",
                depositHold = 100.0,
            ),
            TripEvent(
                id = "hollywood",
                kind = "hotel",
                title = "Hollywood Walk of Fame",
                startDate = "2027-03-19",
                endDate = "2027-03-20",
                bookingStatus = "paid",
                priceAmount = 64.19,
                currency = "USD",
                depositHold = 100.0,
            ),
        )

        val ledger = summarizeTripLedger(events, java.time.LocalDate.of(2027, 3, 1), 3.0)
        assertEquals(5, ledger.activeCount)
        assertEquals(1, ledger.inactiveCount)
        assertEquals(64.19, ledger.paidByCurrency["USD"]!!, 0.001)
        assertEquals(42.63, ledger.dueByCurrency["EUR"]!!, 0.001)
        assertEquals(43.91, ledger.dueWithBufferByCurrency["EUR"]!!, 0.001)
        assertEquals(89.75, ledger.dueByCurrency["AUD"]!!, 0.001)
        assertEquals(249.01, ledger.dueByCurrency["USD"]!!, 0.001)
        assertNull(ledger.dueByCurrency["CNY"])
        assertEquals(300.0, ledger.depositSumByCurrency["USD"]!!, 0.001)
        assertEquals(200.0, ledger.depositPeakByCurrency["USD"]!!, 0.001)
        assertEquals(1, ledger.deadlines.size)
        assertEquals("ist", ledger.deadlines.single().eventId)
        assertEquals(2, ledger.deadlines.single().daysLeft)
        assertTrue(ledger.deadlines.single().urgent)

        // Sanitizers & encrypted backup round-trip
        assertNull(sanitizeTripCardLabel("4111 1111 1111 1111"))
        assertEquals("Deposit", sanitizeTripCardLabel("Deposit"))
        assertNull(sanitizeTripExternalUrl("javascript:alert(1)"))
        assertEquals(0.25, parseShareFraction("1/4")!!, 0.0001)
        assertEquals(emptyList<TripEvent>(), TripDocumentParser.parseDocumentBytes(byteArrayOf(1, 2, 3), "hilton.png", "image/png"))

        val bundle = WalletBackupBundle(emptyList(), emptyList(), emptyList(), tripEvents = listOf(events[0], events[1]))
        val back = WalletBackup.decode(WalletBackup.encode(bundle, "skyobs-rtw-passphrase-2027"), "skyobs-rtw-passphrase-2027")
        assertEquals("pay_later", back.tripEvents[0].bookingStatus)
        assertEquals(1.0, back.tripEvents[0].mandatoryFee!!, 0.001)
        assertEquals("2027-03-03", back.tripEvents[0].freeCancelUntil)
        assertEquals(0.25, back.tripEvents[1].personalShare!!, 0.0001)
        assertEquals(150.0, back.tripEvents[1].depositHold!!, 0.001)
    }

    @Test
    fun `4_0_49 Codex audit fixes sanitize backup cardLabel+url, half-up rounding parity and magic bytes`() {
        // P0-01: backup decode strips PAN-like cardLabel and invalid externalUrl + invalid calendar date
        val dirty = TripEvent(
            id = "dirty-1",
            kind = "hotel",
            title = "Test Hotel",
            startDate = "2027-03-10",
            cardLabel = "00000000",
            externalUrl = "javascript:alert(1)",
            freeCancelUntil = "2027-02-30",
        )
        val decoded = WalletBackup.decode(
            WalletBackup.encode(WalletBackupBundle(emptyList(), emptyList(), emptyList(), tripEvents = listOf(dirty)), "skyobs-audit-passphrase-2027"),
            "skyobs-audit-passphrase-2027",
        )
        assertEquals(1, decoded.tripEvents.size)
        assertNull(decoded.tripEvents[0].cardLabel)
        assertNull(decoded.tripEvents[0].externalUrl)
        assertNull(decoded.tripEvents[0].freeCancelUntil)

        // P1-09: exact half-up rounding & unrounded FX buffer matching Web 1:1
        val ledger = summarizeTripLedger(
            listOf(
                TripEvent(id = "e1", title = "A", startDate = "2027-03-10", priceAmount = 0.50, personalShare = 1.0 / 3.0, currency = "EUR", bookingStatus = "pay_later"),
                TripEvent(id = "e2", title = "B", startDate = "2027-03-10", priceAmount = 0.25, personalShare = 0.5, currency = "USD", bookingStatus = " paid "),
            ),
            java.time.LocalDate.of(2027, 3, 1),
            3.0,
        )
        assertEquals(0.17, ledger.dueByCurrency["EUR"]!!, 0.0001)
        assertEquals(0.17, ledger.dueWithBufferByCurrency["EUR"]!!, 0.0001)
        assertEquals(0.13, ledger.paidByCurrency["USD"]!!, 0.0001)

        // P1-10: magic-byte signature validation
        assertTrue(TripEventStore.hasValidDocSignature(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A), "shot.png", "image/png"))
        assertFalse(TripEventStore.hasValidDocSignature("not a png".toByteArray(), "shot.png", "image/png"))
        assertTrue(TripEventStore.hasValidDocSignature("%PDF-1.7".toByteArray(), "ticket.pdf", "application/pdf"))
        assertFalse(TripEventStore.hasValidDocSignature("<html>".toByteArray(), "ticket.pdf", "application/pdf"))
    }

    @Test
    fun `freeCancelUntil validation matches Web and iOS for date-only, datetime, offsets, and malformed values`() {
        assertEquals("2027-01-05", TripEvent(title = "A", startDate = "2027-01-06", freeCancelUntil = "2027-01-05").sanitized().freeCancelUntil)
        assertEquals("2027-01-05T18:30", TripEvent(title = "A", startDate = "2027-01-06", freeCancelUntil = "2027-01-05T18:30").sanitized().freeCancelUntil)
        assertEquals("2027-01-05 18:30", TripEvent(title = "A", startDate = "2027-01-06", freeCancelUntil = "2027-01-05 18:30").sanitized().freeCancelUntil)
        assertEquals("2027-01-05T18:30:00Z", TripEvent(title = "A", startDate = "2027-01-06", freeCancelUntil = "2027-01-05T18:30:00Z").sanitized().freeCancelUntil)
        assertEquals("2027-01-05T18:30:00+02:00", TripEvent(title = "A", startDate = "2027-01-06", freeCancelUntil = "2027-01-05T18:30:00+02:00").sanitized().freeCancelUntil)
        assertNull(TripEvent(title = "A", startDate = "2027-01-06", freeCancelUntil = "2027-02-30").sanitized().freeCancelUntil)
        assertNull(TripEvent(title = "A", startDate = "2027-01-06", freeCancelUntil = "2027-01-05T25:99").sanitized().freeCancelUntil)
        assertNull(TripEvent(title = "A", startDate = "2027-01-06", freeCancelUntil = "2027-01-05T12:00+25:00").sanitized().freeCancelUntil)
    }

    @Test
    fun `saveDocBytesToDir atomically replaces attachments and preserves old file on write failure, disk full, or invalid file`() {
        val dir = java.nio.file.Files.createTempDirectory("skyobs-doc-atomic-test").toFile()
        try {
            val pdf1 = "%PDF-1.7\noriginal-voucher".toByteArray()
            val pdf2 = "%PDF-1.7\nupdated-voucher-v2".toByteArray()
            // Valid 24-byte PNG header with 16x16 IHDR
            val pngValid = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
                0x00, 0x00, 0x00, 0x10, 0x00, 0x00, 0x00, 0x10,
            )
            // Foreign unrelated file must NEVER be touched
            val foreign = java.io.File(dir, "other-event.pdf").apply { writeBytes(pdf1) }

            // 1. Initial PDF save succeeds
            val first = TripEventStore.saveDocBytesToDir(dir, "ev-1", pdf1, "voucher.pdf", "application/pdf")
            assertNotNull(first)
            assertEquals("ev-1.pdf", first!!.name)
            org.junit.Assert.assertArrayEquals(pdf1, first.readBytes())

            // 2. Simulated disk-full / IOException during PDF -> PNG replacement preserves original PDF untouched & cleans temp
            val failedReplace = TripEventStore.saveDocBytesToDir(dir, "ev-1", pngValid, "shot.png", "image/png") { tmp, _ ->
                tmp.writeBytes(byteArrayOf(1, 2, 3)) // partial write before error
                throw java.io.IOException("ENOSPC: No space left on device")
            }
            assertNull(failedReplace)
            val stillOriginal = TripEventStore.findDocFileInDir(dir, "ev-1")
            assertNotNull(stillOriginal)
            assertEquals("ev-1.pdf", stillOriginal!!.name)
            org.junit.Assert.assertArrayEquals(pdf1, stillOriginal.readBytes())
            assertTrue(dir.listFiles().orEmpty().none { it.name.contains(".tmp.") || it.name.contains(".bak.") })

            // 3. Same-extension replacement failure also preserves original PDF intact
            val failedSameExt = TripEventStore.saveDocBytesToDir(dir, "ev-1", pdf2, "voucher2.pdf", "application/pdf") { _, _ ->
                throw java.io.IOException("I/O write error")
            }
            assertNull(failedSameExt)
            org.junit.Assert.assertArrayEquals(pdf1, TripEventStore.findDocFileInDir(dir, "ev-1")!!.readBytes())

            // 4. Corrupt signature or oversized (>12 MiB) replacement preserves original PDF
            assertNull(TripEventStore.saveDocBytesToDir(dir, "ev-1", "corrupt-bytes".toByteArray(), "bad.png", "image/png"))
            assertNull(TripEventStore.saveDocBytesToDir(dir, "ev-1", ByteArray(12 * 1024 * 1024 + 1), "huge.pdf", "application/pdf"))
            org.junit.Assert.assertArrayEquals(pdf1, TripEventStore.findDocFileInDir(dir, "ev-1")!!.readBytes())

            // 5. Successful PDF -> PNG replacement removes old .pdf ONLY after .png is verified
            val replacedPng = TripEventStore.saveDocBytesToDir(dir, "ev-1", pngValid, "shot.png", "image/png")
            assertNotNull(replacedPng)
            assertEquals("ev-1.png", replacedPng!!.name)
            org.junit.Assert.assertArrayEquals(pngValid, replacedPng.readBytes())
            assertFalse(java.io.File(dir, "ev-1.pdf").exists())
            assertEquals("ev-1.png", TripEventStore.findDocFileInDir(dir, "ev-1")!!.name)

            // 6. Successful PNG -> PDF replacement removes old .png and keeps .pdf
            val replacedPdf = TripEventStore.saveDocBytesToDir(dir, "ev-1", pdf2, "voucher2.pdf", "application/pdf")
            assertNotNull(replacedPdf)
            assertEquals("ev-1.pdf", replacedPdf!!.name)
            org.junit.Assert.assertArrayEquals(pdf2, replacedPdf.readBytes())
            assertFalse(java.io.File(dir, "ev-1.png").exists())

            // 7. Foreign file untouched & findDocFileInDir ignores stray .tmp. files
            assertTrue(foreign.exists())
            java.io.File(dir, "ev-2.pdf.tmp.abc").writeBytes(pdf1)
            assertNull(TripEventStore.findDocFileInDir(dir, "ev-2"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `validateTripEventDates rejects nonexistent calendar dates and inverted ranges and accepts leap day and year crossover`() {
        // Nonexistent dates MUST be rejected
        for (bad in listOf("2027-02-29", "2027-02-31", "2027-04-31", "2027-13-01", "2027-00-10", "2027-01-00", "2027/05/01", "")) {
            val v = validateTripEventDates(bad, null, null)
            assertFalse("Expected invalid startDate: $bad", v.isValid)
            assertNotNull("Expected startError for: $bad", v.startError)
        }
        // Leap day 2028-02-29 MUST be accepted
        assertTrue(validateTripEventDates("2028-02-29", "2028-03-02", "2028-02-28").isValid)
        // New Year crossover MUST be accepted
        assertTrue(validateTripEventDates("2027-12-31", "2028-01-02", "2027-12-30T18:00+02:00").isValid)
        // Single-day booking (endDate == startDate or null) MUST be accepted
        assertTrue(validateTripEventDates("2027-06-15", "2027-06-15", null).isValid)
        assertTrue(validateTripEventDates("2027-06-15", null, null).isValid)
        // Check-out before check-in MUST be rejected
        val inverted = validateTripEventDates("2027-06-15", "2027-06-14", null)
        assertFalse(inverted.isValid)
        assertNull(inverted.startError)
        assertNotNull(inverted.endError)
        // Invalid endDate or freeCancelUntil MUST be rejected
        assertNotNull(validateTripEventDates("2027-06-15", "2027-04-31", null).endError)
        assertNotNull(validateTripEventDates("2027-06-15", "2027-06-18", "2027-02-29").cancelError)
        assertNotNull(validateTripEventDates("2027-06-15", "2027-06-18", "2027-06-14T25:00").cancelError)
        // sanitized() also drops inverted endDate
        val san = TripEvent(title = "Test", startDate = "2027-06-15", endDate = "2027-06-14").sanitized()
        assertNull(san.endDate)
    }
}
