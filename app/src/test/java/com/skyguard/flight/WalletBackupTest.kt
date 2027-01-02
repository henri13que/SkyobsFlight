package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WalletBackupTest {
    @Test
    fun encodeAndDecodeRoundTripCrossPlatformBundle() {
        val original = WalletBackupBundle(
            baggageItems = listOf(
                BaggageItem(
                    id = "b1",
                    passId = "p1",
                    kind = BaggageKind.CHECKED,
                    status = BaggageStatus.IN_TRANSIT,
                    label = "Black Samsonite",
                    tagNumber = "0235123456",
                    weightKg = 19.5,
                    notes = "Fragile",
                ),
            ),
            loungeCards = listOf(
                ProfileLoungeCode(id = "l1", service = "LoungeKey", rawValue = "LK-123456", format = BarcodeDisplayFormat.QR),
            ),
            travelWalletItems = listOf(
                TravelWalletItem(id = "t1", kind = TravelWalletKind.INSURANCE, title = "Travel Insurance", phone = "+79990000000"),
            ),
        )
        val encrypted = WalletBackup.encode(original, "сильный-пароль-2026")
        assertEquals("SkyWal01", encrypted.copyOfRange(0, 8).toString(Charsets.UTF_8))

        val restored = WalletBackup.decode(encrypted, "сильный-пароль-2026")
        assertEquals(1, restored.baggageItems.size)
        assertEquals(BaggageKind.CHECKED, restored.baggageItems[0].kind)
        assertEquals(BaggageStatus.IN_TRANSIT, restored.baggageItems[0].status)
        assertEquals("0235123456", restored.baggageItems[0].tagNumber)
        assertEquals(19.5, restored.baggageItems[0].weightKg ?: 0.0, 0.001)
        assertEquals("LoungeKey", restored.loungeCards[0].service)
        assertEquals(TravelWalletKind.INSURANCE, restored.travelWalletItems[0].kind)

        assertThrows(Exception::class.java) {
            WalletBackup.decode(encrypted, "wrong-password-123")
        }
    }

    @Test
    fun safeMergeProtectsEmptyCategoriesResolvesConflictsByTimestampAndCountsMissingAttachments() {
        val current = WalletBackupBundle(
            baggageItems = listOf(
                BaggageItem(
                    id = "bg-1",
                    passId = "p1",
                    kind = BaggageKind.CHECKED,
                    status = BaggageStatus.RECEIVED,
                    label = "Newer Local Suitcase",
                    updatedAt = 5000L,
                ),
                BaggageItem(
                    id = "bg-local-only",
                    passId = "p1",
                    kind = BaggageKind.CABIN,
                    status = BaggageStatus.AT_HOME,
                    label = "Local Backpack",
                    updatedAt = 1000L,
                ),
            ),
            loungeCards = listOf(
                ProfileLoungeCode(id = "lg-local", service = "LoungeKey", rawValue = "LK-LOCAL", format = BarcodeDisplayFormat.QR),
            ),
            travelWalletItems = listOf(
                TravelWalletItem(id = "tw-local", kind = TravelWalletKind.ESIM, title = "Airalo EU", addedAt = 1000L),
            ),
            tickets = listOf(
                TicketRecord(
                    id = "tk-1",
                    pnr = "ABC123",
                    ticketNumber = "2351234567890",
                    route = "SVO → IST",
                    vendor = "TK",
                    baggageFare = "23kg",
                    price = "200 EUR",
                    addedAt = 2000L,
                    flightDate = "2027-07-01",
                    flightNumber = "TK410",
                ),
            ),
            guestPassIds = setOf("p-guest-local"),
            tripEvents = listOf(
                TripEvent(
                    id = "ev-1",
                    kind = "hotel",
                    title = "Hilton Local",
                    startDate = "2027-07-01",
                    bookingStatus = "paid",
                    addedAt = 9000L,
                ),
            ),
        )

        val incoming = WalletBackupBundle(
            baggageItems = listOf(
                BaggageItem(
                    id = "bg-1",
                    passId = "p1",
                    kind = BaggageKind.CHECKED,
                    status = BaggageStatus.DROPPED,
                    label = "Older Stale Suitcase",
                    updatedAt = 2000L,
                ),
            ),
            loungeCards = emptyList(),
            travelWalletItems = emptyList(),
            tickets = listOf(
                TicketRecord(
                    id = "tk-1",
                    pnr = "ABC123",
                    ticketNumber = "2351234567890",
                    route = "SVO → IST",
                    vendor = "TK",
                    baggageFare = "23kg",
                    price = "200 EUR",
                    addedAt = 2000L,
                    flightDate = "2027-07-01",
                    flightNumber = "TK410",
                ),
            ),
            guestPassIds = setOf("p-guest-backup"),
            tripEvents = listOf(
                TripEvent(
                    id = "ev-1",
                    kind = "hotel",
                    title = "Hilton Local",
                    startDate = "2027-07-01",
                    bookingStatus = "pay_later",
                    addedAt = 3000L,
                ),
                TripEvent(
                    id = "ev-new",
                    kind = "train",
                    title = "Eurostar",
                    startDate = "2027-07-05",
                    docFileName = "eurostar.pdf",
                    docMime = "application/pdf",
                    addedAt = 4000L,
                ),
            ),
        )

        // Encode & decode preserves TicketRecord flightDate/flightNumber and TripEvent docFileName
        val wireBytes = WalletBackup.encode(incoming, "skyobs-merge-pass-2027")
        val decoded = WalletBackup.decode(wireBytes, "skyobs-merge-pass-2027")
        assertEquals("2027-07-01", decoded.tickets.single().flightDate)
        assertEquals("TK410", decoded.tickets.single().flightNumber)
        assertEquals("eurostar.pdf", decoded.tripEvents.first { it.id == "ev-new" }.docFileName)

        // Plan merge: empty categories preserved, newer local edits protected, missing attachments counted
        val plan = WalletBackup.planRestore(decoded, current, existingDocIds = emptySet())
        assertEquals(5, plan.incomingTotal)
        assertEquals(2, plan.newCount) // ev-new + p-guest-backup
        assertEquals(1, plan.matchingCount) // tk-1
        assertEquals(2, plan.conflictingCount) // bg-1 + ev-1
        assertEquals(1, plan.missingAttachmentsCount) // ev-new has docFileName not in existingDocIds
        org.junit.Assert.assertTrue("loungeCards" in plan.missingCategories)
        org.junit.Assert.assertTrue("travelWalletItems" in plan.missingCategories)

        // Empty categories keep existing items in merged bundle
        assertEquals(1, plan.merged.loungeCards.size)
        assertEquals(1, plan.merged.travelWalletItems.size)
        assertEquals(2, plan.merged.baggageItems.size)
        assertEquals("Newer Local Suitcase", plan.merged.baggageItems.first { it.id == "bg-1" }.label)
        assertEquals("paid", plan.merged.tripEvents.first { it.id == "ev-1" }.bookingStatus)
        assertEquals(setOf("p-guest-local", "p-guest-backup"), plan.merged.guestPassIds)

        // Repeat import against merged yields 0 new, 0 conflicts
        val repeat = WalletBackup.planRestore(
            decoded.copy(
                baggageItems = listOf(plan.merged.baggageItems.first { it.id == "bg-1" }),
                tripEvents = plan.merged.tripEvents,
            ),
            plan.merged,
            existingDocIds = setOf("ev-new"),
        )
        assertEquals(0, repeat.newCount)
        assertEquals(0, repeat.conflictingCount)
        assertEquals(0, repeat.missingAttachmentsCount)
    }

    @Test
    fun longMultiSegmentBcbpAndTrailingSpacesSurviveParseAndWalletBackupVerbatim() {
        val seg1Var = "A".repeat(240)
        val seg2Var = "B".repeat(237) + "   "
        val raw577 =
            "M2IVANOV/IVAN         E" +
                "ABC123 JFKISTTK 0002 365Y014A0023 1F0" + seg1Var +
                "ABC123 ISTBEGTK 1081 001Y004C0011 1F0" + seg2Var
        assertEquals(577, raw577.length)
        val parsed = IataBcbpParser.parse(
            rawValue = raw577,
            originalFormat = BarcodeDisplayFormat.PDF417,
            source = "PKPass",
            referenceDate = java.time.LocalDate.of(2026, 12, 31),
        ).copy(displayFormat = BarcodeDisplayFormat.AZTEC)
        assertEquals(raw577, parsed.rawValue)
        assertEquals(2, parsed.segments?.size)

        val encoded = WalletBackup.encode(
            WalletBackupBundle(
                baggageItems = emptyList(),
                loungeCards = emptyList(),
                travelWalletItems = emptyList(),
                boardingPasses = listOf(parsed),
            ),
            "skyobs-g01-pass-2027",
        )
        val decoded = WalletBackup.decode(encoded, "skyobs-g01-pass-2027")
        val restored = decoded.boardingPasses.single()
        assertEquals(577, restored.rawValue.length)
        assertEquals(raw577, restored.rawValue)
        assertEquals(BarcodeDisplayFormat.PDF417, restored.safeOriginalFormat)
        assertEquals(BarcodeDisplayFormat.AZTEC, restored.safeDisplayFormat)
        assertEquals(2, restored.segments?.size)
    }
}
