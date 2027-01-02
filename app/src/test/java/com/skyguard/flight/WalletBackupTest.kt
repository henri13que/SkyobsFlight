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

    @Test
    fun d03AndD05MultiSegmentM3TwoCycleRoundTripAndBcbpStructuralValidation() {
        fun seg(air: String, num: String, day: String, data: String = ""): String =
            "TEST123" + air + "TK " + num + day + "Y006A000011" +
                data.length.toString(16).padStart(2, '0').uppercase() + data
        val data240 = "00" + "X".repeat(238)
        val m3 = "M3" + "TEST/TEST".padEnd(20) + "E" +
            seg("JFKIST", "00002", "365", data240) +
            seg("ISTBEG", "01081", "001", data240) +
            seg("BEGJFK", "00123", "002")
        assertEquals(614, m3.length)
        org.junit.Assert.assertTrue(IataBcbpParser.isStructurallyComplete(m3))

        // D05: truncated M2 (60 chars), overflowing variable length, and invalid hex length are structurally incomplete
        val fullM2 = "M2" + "TEST/TEST".padEnd(20) + "E" + seg("JFKIST", "00002", "365", ">100") + seg("ISTBEG", "01081", "001")
        org.junit.Assert.assertTrue(IataBcbpParser.isStructurallyComplete(fullM2))
        org.junit.Assert.assertFalse(IataBcbpParser.isStructurallyComplete(fullM2.take(60)))
        val truncVar = ("M2" + "TEST/TEST".padEnd(20) + "E" + seg("JFKIST", "00002", "365") + seg("ISTBEG", "01081", "001", "00X")).dropLast(1)
        org.junit.Assert.assertFalse(IataBcbpParser.isStructurallyComplete(truncVar))
        org.junit.Assert.assertFalse(IataBcbpParser.isStructurallyComplete("M2" + "TRAVELER/TEST".padEnd(20) + "E" + "ABC123 ISTJFKTK 0001 340Y012A000010-1"))

        // D03: 2 consecutive encode -> decode cycles preserve M3 614-char payload & all 3 segments
        val parsed = IataBcbpParser.parse(m3, BarcodeDisplayFormat.AZTEC, "PKPass", java.time.LocalDate.of(2026, 12, 31))
        assertEquals(3, parsed.segments?.size)
        var bundle = WalletBackupBundle(emptyList(), emptyList(), emptyList(), boardingPasses = listOf(parsed))
        repeat(2) {
            val bytes = WalletBackup.encode(bundle, "wave-d-m3-pass-2027")
            bundle = WalletBackup.decode(bytes, "wave-d-m3-pass-2027")
            val p = bundle.boardingPasses.single()
            assertEquals(m3, p.rawValue)
            assertEquals(3, p.segments?.size)
            assertEquals("TK123", p.forSegment(2).flightNumber)
            assertEquals("2027-01-02", p.forSegment(2).flightDateIso)
        }

        // D01: trailing-space distinction preserved in WalletBackup.planRestore
        val pNoTrail = IataBcbpParser.parse(fullM2, referenceDate = java.time.LocalDate.of(2026, 12, 31)).copy(id = "p-a")
        val pWithTrail = IataBcbpParser.parse("$fullM2  ", referenceDate = java.time.LocalDate.of(2026, 12, 31)).copy(id = "p-b")
        val mergePlan = WalletBackup.planRestore(
            incoming = WalletBackupBundle(emptyList(), emptyList(), emptyList(), boardingPasses = listOf(pWithTrail)),
            current = WalletBackupBundle(emptyList(), emptyList(), emptyList(), boardingPasses = listOf(pNoTrail)),
        )
        assertEquals(2, mergePlan.merged.boardingPasses.size)
    }

    @Test
    fun d06D07D08NonIataPkPassFormatsEncodingAndGuestPassIdRemap() {
        // D07: parseBarcodeFormat accepts Apple PKPass and ZXing spellings
        assertEquals(BarcodeDisplayFormat.PDF417, WalletBackup.parseBarcodeFormat("PKBarcodeFormatPDF417"))
        assertEquals(BarcodeDisplayFormat.AZTEC, WalletBackup.parseBarcodeFormat("PKBarcodeFormatAztec"))
        assertEquals(BarcodeDisplayFormat.QR, WalletBackup.parseBarcodeFormat("PKBarcodeFormatQR"))
        assertEquals(BarcodeDisplayFormat.PDF417, WalletBackup.parseBarcodeFormat("PDF_417"))
        assertEquals(BarcodeDisplayFormat.QR, WalletBackup.parseBarcodeFormat("qr_code"))

        // D06 + D07: Non-IATA pass + PKPass encoding + Fast Track & Lounge formats round-trip cleanly
        val customNonIata = BoardingPass(
            id = "custom-1",
            rawValue = "NON-IATA-CUSTOM-99 ",
            originalFormat = BarcodeDisplayFormat.AZTEC,
            displayFormat = BarcodeDisplayFormat.QR,
            source = "PKPass",
            pkPassEncoding = "ISO-8859-1",
            fastTrackCode = "FT-123 ",
            fastTrackFormat = BarcodeDisplayFormat.PDF417,
            loungeAccessCode = "LG-456 ",
            loungeFormat = BarcodeDisplayFormat.AZTEC,
            loungeProvider = "Priority Pass",
        )
        val encoded = WalletBackup.encode(
            WalletBackupBundle(emptyList(), emptyList(), emptyList(), boardingPasses = listOf(customNonIata)),
            "wave-d-d06-d07-2027",
        )
        val decoded = WalletBackup.decode(encoded, "wave-d-d06-d07-2027")
        val restored = decoded.boardingPasses.single()
        assertEquals("custom-1", restored.id)
        assertEquals("NON-IATA-CUSTOM-99 ", restored.rawValue)
        assertEquals(BarcodeDisplayFormat.AZTEC, restored.safeOriginalFormat)
        assertEquals(BarcodeDisplayFormat.QR, restored.safeDisplayFormat)
        assertEquals("ISO-8859-1", restored.pkPassEncoding)
        assertEquals("FT-123 ", restored.fastTrackCode)
        assertEquals(BarcodeDisplayFormat.PDF417, restored.safeFastTrackFormat)
        assertEquals("LG-456 ", restored.loungeAccessCode)
        assertEquals(BarcodeDisplayFormat.AZTEC, restored.safeLoungeFormat)

        // D08: Remap guestPassIds and baggage passId when merging identical passes with different IDs
        val raw = "M1IVANOV/IVAN         EABC123 JFKISTTK 0002 365Y014A0023 100"
        val localPass = IataBcbpParser.parse(raw, referenceDate = java.time.LocalDate.of(2026, 12, 31)).copy(id = "local", addedAt = 1000L)
        val otherPass = localPass.copy(id = "other", addedAt = 1000L)
        val bagOnOther = BaggageItem(id = "bg-1", passId = "other", kind = BaggageKind.CHECKED, status = BaggageStatus.DROPPED, label = "Bag", updatedAt = 1000L)

        val plan = WalletBackup.planRestore(
            incoming = WalletBackupBundle(
                baggageItems = listOf(bagOnOther),
                loungeCards = emptyList(),
                travelWalletItems = emptyList(),
                boardingPasses = listOf(otherPass),
                guestPassIds = setOf("other"),
            ),
            current = WalletBackupBundle(
                baggageItems = emptyList(),
                loungeCards = emptyList(),
                travelWalletItems = emptyList(),
                boardingPasses = listOf(localPass),
                guestPassIds = emptySet(),
            ),
        )
        assertEquals(listOf("local"), plan.merged.boardingPasses.map { it.id })
        assertEquals(setOf("local"), plan.merged.guestPassIds)
        assertEquals("local", plan.merged.baggageItems.single().passId)
        assertEquals(1, plan.conflictingCount)

        // Reverse direction: local guest (ts 2000) vs stale incoming personal (ts 1000) keeps guest ownership
        val planReverse = WalletBackup.planRestore(
            incoming = WalletBackupBundle(emptyList(), emptyList(), emptyList(), boardingPasses = listOf(otherPass.copy(addedAt = 1000L)), guestPassIds = emptySet()),
            current = WalletBackupBundle(emptyList(), emptyList(), emptyList(), boardingPasses = listOf(localPass.copy(addedAt = 2000L)), guestPassIds = setOf("local")),
        )
        assertEquals(setOf("local"), planReverse.merged.guestPassIds)
        assertEquals(1, planReverse.conflictingCount)
    }

    @Test
    fun h02HonestWalletRestoreRollbackAndRecoverySnapshot() {
        val origBag = """[{"id":"bag-orig","passId":"p1"}]"""
        val newPayloads = linkedMapOf(
            "baggageItems" to """[{"id":"bag-new","passId":"p2"}]""",
            "loungeCards" to """[{"id":"lc-new"}]""",
            "travelWalletItems" to "[]",
            "boardingPasses" to "[]",
            "tickets" to "[]",
            "guestPassIds" to "[]",
            "tripEvents" to "[]",
        )

        class FakeWalletStorage(
            initial: Map<String, String>,
            var failWrite: (String, String) -> Boolean = { _, _ -> false },
            var failRemove: (String) -> Boolean = { false },
        ) : WalletCategoryStorage {
            val data = initial.toMutableMap()
            var snap: String? = null
            override fun readRaw(category: String): String? = data[category]
            override fun writeRaw(category: String, value: String): Boolean {
                if (failWrite(category, value)) return false
                data[category] = value
                return true
            }
            override fun removeRaw(category: String): Boolean {
                if (failRemove(category)) return false
                data.remove(category)
                return true
            }
            override fun readPreRestoreSnapshot(): String? = snap
            override fun writePreRestoreSnapshot(value: String): Boolean { snap = value; return true }
            override fun clearPreRestoreSnapshot(): Boolean { snap = null; return true }
        }

        // 1. Pre-write failure (first category fails) -> NONE, abortedBeforeWrite=true, original untouched, snapshot cleaned
        val preAbortStorage = FakeWalletStorage(
            initial = mapOf("baggageItems" to origBag),
            failWrite = { cat, _ -> cat == "baggageItems" },
        )
        val preAbort = WalletBackup.applyWithStorage(preAbortStorage, newPayloads, WalletRestoreMode.REPLACE)
        org.junit.Assert.assertFalse(preAbort.ok)
        assertEquals(WalletRollbackState.NONE, preAbort.rollbackState)
        org.junit.Assert.assertTrue(preAbort.abortedBeforeWrite)
        assertEquals(origBag, preAbortStorage.data["baggageItems"])
        org.junit.Assert.assertNull(preAbortStorage.snap)

        // 2. Single mid-batch failure -> COMPLETE rollback verified, original restored, temp snapshot cleaned
        val singleFailStorage = FakeWalletStorage(
            initial = mapOf("baggageItems" to origBag),
            failWrite = { cat, _ -> cat == "loungeCards" },
        )
        val singleFail = WalletBackup.applyWithStorage(singleFailStorage, newPayloads, WalletRestoreMode.REPLACE)
        org.junit.Assert.assertFalse(singleFail.ok)
        assertEquals(WalletRollbackState.COMPLETE, singleFail.rollbackState)
        org.junit.Assert.assertTrue(singleFail.failedRollbackCategories.isEmpty())
        assertEquals(origBag, singleFailStorage.data["baggageItems"])
        org.junit.Assert.assertNull(singleFailStorage.snap)

        // 3. Double failure (write #2 fails AND rollback write #1 fails) -> PARTIAL, exact category reported, snapshot preserved
        val doubleFailStorage = FakeWalletStorage(
            initial = mapOf("baggageItems" to origBag),
            failWrite = { cat, v -> cat == "loungeCards" || (cat == "baggageItems" && v == origBag) },
        )
        val doubleFail = WalletBackup.applyWithStorage(doubleFailStorage, newPayloads, WalletRestoreMode.REPLACE)
        org.junit.Assert.assertFalse(doubleFail.ok)
        assertEquals(WalletRollbackState.PARTIAL, doubleFail.rollbackState)
        assertEquals(listOf("baggageItems"), doubleFail.failedRollbackCategories)
        org.junit.Assert.assertTrue(doubleFail.recoverySnapshotSaved)
        org.junit.Assert.assertNotEquals(origBag, doubleFailStorage.data["baggageItems"])
        val savedSnapBeforeSecond = doubleFailStorage.snap
        org.junit.Assert.assertNotNull(savedSnapBeforeSecond)

        // Repeated failed restore MUST NOT overwrite the last-good pre-restore snapshot
        val repeatFail = WalletBackup.applyWithStorage(doubleFailStorage, newPayloads, WalletRestoreMode.MERGE)
        org.junit.Assert.assertFalse(repeatFail.ok)
        assertEquals(savedSnapBeforeSecond, doubleFailStorage.snap)

        // Retry rollback once storage recovers -> COMPLETE verified recovery
        doubleFailStorage.failWrite = { _, _ -> false }
        val recovered = WalletBackup.recoverFromPreRestoreSnapshot(doubleFailStorage)
        org.junit.Assert.assertTrue(recovered.ok)
        assertEquals(WalletRollbackState.COMPLETE, recovered.rollbackState)
        assertEquals(origBag, doubleFailStorage.data["baggageItems"])
        org.junit.Assert.assertNull(doubleFailStorage.snap)

        // 4. Originally-empty category removeRaw fails during rollback -> PARTIAL, retry removes it
        val emptyOrigStorage = FakeWalletStorage(
            initial = emptyMap(),
            failWrite = { cat, _ -> cat == "loungeCards" },
            failRemove = { cat -> cat == "baggageItems" },
        )
        val emptyDoubleFail = WalletBackup.applyWithStorage(emptyOrigStorage, newPayloads, WalletRestoreMode.REPLACE)
        org.junit.Assert.assertFalse(emptyDoubleFail.ok)
        assertEquals(WalletRollbackState.PARTIAL, emptyDoubleFail.rollbackState)
        assertEquals(listOf("baggageItems"), emptyDoubleFail.failedRollbackCategories)
        org.junit.Assert.assertTrue(emptyDoubleFail.recoverySnapshotSaved)

        emptyOrigStorage.failWrite = { _, _ -> false }
        emptyOrigStorage.failRemove = { false }
        val emptyRecovered = WalletBackup.recoverFromPreRestoreSnapshot(emptyOrigStorage)
        org.junit.Assert.assertTrue(emptyRecovered.ok)
        org.junit.Assert.assertFalse("baggageItems" in emptyOrigStorage.data)
        org.junit.Assert.assertNull(emptyOrigStorage.snap)
    }
}
