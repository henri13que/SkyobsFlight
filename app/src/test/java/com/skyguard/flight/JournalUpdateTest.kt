package com.skyguard.flight
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class JournalUpdateTest {
    private val row=JournalLeg("2024-01-01","CDG","JFK","AF123","15:00",420)
    @Test fun diskFailureRestoresJournalAndTracking() {
        val original = listOf("old journal","old plans","old undo")
        var state=original
        for (throws in listOf(true,false)) {
            assertTrue(runCatching {
                commitJournalSnapshot({
                    state=listOf("new journal","new plans","new undo")
                    if(throws) throw java.io.IOException("no space")
                    false
                },{state=original})
            }.isFailure)
            assertEquals(original,state)
        }
        commitJournalSnapshot({state=listOf("saved");true},{fail("unexpected rollback")})
        assertEquals(listOf("saved"),state)
    }
    @Test fun exchangeFixture() {
        val root = listOf(java.io.File(".."),java.io.File(".")).first { it.resolve("docs/myfr24-exchange.csv").isFile }
        fun parse(text:String) = parseMyFr24(text,LocalDate.of(2026,12,19),emptyList()){null}.all
        val rows = parse(root.resolve("docs/myfr24-exchange.csv").readText())
        assertEquals(4,rows.size)
        assertEquals(1,rows.count { it.planned == true })
        val csv = exportJournal(rows)
        assertEquals(rows,parse(csv))
        if (System.getenv("SKYOBS_EXCHANGE_TEST")=="1") {
            val node=ProcessBuilder("node","skyguard-web/exchange-check.mjs").directory(root).redirectError(ProcessBuilder.Redirect.INHERIT).start()
            node.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(csv) }
            val back=node.inputStream.bufferedReader(Charsets.UTF_8).readText()
            assertEquals(0,node.waitFor())
            assertEquals(rows,parse(back))
        }
    }
    @Test fun backupWithUnicodeAndPlans() {
        val rows = listOf(row,row.copy(day="2032-01-01",planned=true,sourceFrom="PARX",csvMinutes=420))
        val password="Учебная копия 123"
        val bytes=JournalBackup.encode(rows,password)
        assertEquals(rows,JournalBackup.decode(bytes,password))
        assertTrue(runCatching { JournalBackup.decode(bytes.copyOf(bytes.size/2),password) }.isFailure)
    }
    @Test fun protectedBackup(){
        val rows=listOf(row.copy(sourceFrom="PARX",note="private",csvMinutes=425))
        val data=JournalBackup.encode(rows,"sample password")
        assertEquals(rows,JournalBackup.decode(data,"sample password"))
        assertTrue(runCatching{JournalBackup.decode(data,"wrong password")}.isFailure)
        data[data.lastIndex]=(data.last().toInt() xor 1).toByte()
        assertTrue(runCatching{JournalBackup.decode(data,"sample password")}.isFailure)
    }
    @Test fun dispute(){
        val fresh=row.copy(number="AA23",model="A320",registration="F-TEST")
        val old=listOf(row)
        assertEquals(1,enrichJournal(old,listOf(fresh)).conflicts.size)
        val change=enrichJournal(old,listOf(fresh),mapOf(fresh to row))
        assertEquals(1,change.models)
        assertEquals(1,change.tails)
        assertEquals(row.number,change.next.single().number)
    }
    @Test fun relinkDayAndDst(){
        fun port(code:String)=AirportEntry(code,"","","","","","",0.0,0.0,timeZoneId=if(code=="CDG") "Europe/Paris" else "UTC")
        val base=row.copy(day="2025-03-30",clock="02:30",arrivalClock="04:00",sourceFrom="PARX",from="AAA",planned=true)
        fun mapped(r:JournalLeg)=remapJournal(listOf(r), mapOf("PARX" to "CDG"),::port).single()
        assertEquals(420,mapped(base).minutes)
        assertEquals(420,mapped(base.copy(day="2025-10-26")).minutes)
        val night=mapped(base.copy(clock="23:30",arrivalClock="00:30"))
        assertEquals(180,night.minutes)
        assertEquals(true,night.planned)
        val restored=remapJournal(listOf(night),mapOf("PARX" to "PARX")) { null }.single()
        assertNull(restored.sourceFrom)
        assertEquals(420,restored.minutes)
        assertEquals("PARX",parseMyFr24(exportJournal(listOf(night)),LocalDate.of(2026,1,1),emptyList()){null}.all.single().sourceFrom)
    }
    @Test fun fullCsvAndFillOnlyBlanks() {
        val input="Date,Flight number,From,To,Dep time,Arr time,Duration,Airline,Aircraft,Registration,Seat number,Seat type,Flight class,Flight reason,Note,Dep_id,Arr_id,Airline_id,Aircraft_id\n"+
            "2024-01-01,AF123,CDG,JFK,15:00,16:00,07:00,Air France (AF/AFR),Airbus A320 (A320),F-TEST,14B,2,1,3,hello,11,22,33,44"
        fun parse(s:String)=parseMyFr24(s,LocalDate.of(2026,1,1),emptyList()){null}.all.single()
        val full=parse(input)
        assertEquals("14B",full.seatNumber)
        assertEquals("44",full.aircraftId)
        assertEquals("A320",full.equipmentCode)
        assertEquals(full,parse(exportJournal(listOf(full))))
        val updated=enrichJournal(listOf(row),listOf(full))
        assertEquals(1,updated.updated)
        assertEquals(full.copy(planned=row.planned),updated.next.single())
        assertEquals(0,enrichJournal(updated.next,listOf(full)).updated)
        val fill=planJournal(listOf(row),listOf(full,full.copy(day="2023-01-01")),false,JournalMode.FILL)
        assertEquals(updated.next,fill.next)
        assertEquals(0,fill.added)
        assertEquals("manual",enrichJournal(listOf(row.copy(model="manual")),listOf(full)).next.single().model)
    }
    @Test fun optionalLocalEnrichmentCheck() {
        val path=System.getenv("SKYOBS_SAMPLE_CSV")?.takeIf { it.isNotBlank() } ?: return
        val assets=listOf(java.io.File("src/main/assets"),java.io.File("app/src/main/assets")).first { it.isDirectory }
        val airports=assets.resolve("airport-registry-2026-12.txt").bufferedReader().useLines(AirportSnapshot::parse)
        val index=airports.flatMap { listOf(it.iata to it,it.icao to it) }.toMap()
        val rules=assets.resolve("journal-aircraft.tsv").useLines { JournalAircraftCatalog(it) }
        val source=parseMyFr24(java.io.File(path).readText(),LocalDate.of(2026,12,21),emptyList(),index::get).all
        val past=source.filter { it.planned!=true }
        val empty=past.map { JournalLeg(it.day,it.from,it.to,it.number,it.clock,it.minutes) }
        val result=planJournal(empty,source,false,JournalMode.FILL)
        assertEquals(0,result.added)
        assertEquals(0,result.removed)
        assertEquals(empty.size,result.next.size)
        assertEquals(0,planJournal(result.next,source,false,JournalMode.FILL).updated)
        val groups=result.next.mapNotNull { rules.classify(it.model) }
        println("Local enrichment rows="+result.next.size+" updated="+result.updated+" models="+groups.size+
            " families="+aircraftCounts(groups,true,null).size+" types="+aircraftCounts(groups,false,null).size+
            " tails="+result.next.count { registrationKey(it.registration)!=null })
    }
    @Test fun noGroupingByReusedCodes() {
        assertEquals("Air Afrique",journalCarrier(row.copy(airline="Air Afrique",number="RK12"),true))
        assertEquals("Ryanair Group",journalCarrier(row.copy(airline="Ryanair UK",number="RK12"),true))
        assertEquals("Aeroflot Group",journalCarrier(row.copy(airline="Pulkovo Aviation"),true))
        assertEquals("Transaero Airlines",journalCarrier(row.copy(airline="Transaero Airlines"),true))
    }
    @Test fun mappingUsesLocalTimeAndProtectsCollisions() {
        val leg=row.copy(from="PARX",arrivalClock="17:00")
        val mapped=remapJournal(listOf(leg),mapOf("PARX" to "CDG")) { code ->
            AirportEntry(code,"","","","","","",0.0,0.0,timeZoneId=if(code=="CDG") "Europe/Paris" else "America/New_York")
        }.single()
        assertEquals(480,mapped.minutes)
        assertEquals("PARX",mapped.sourceFrom)
        assertTrue(runCatching { remapJournal(listOf(leg,row),mapOf("PARX" to "CDG")) }.isFailure)
    }

    @Test fun skyobsRejectsInvalidDateAndClockAndDecodeDetailedSalvagesValidRows() {
        val good = JournalLeg("2027-01-15", "IST", "BEG", "TK1081", "09:30", 105)
        val badDate = JournalLeg("2027-02-31", "IST", "BEG", "TK1081", "10:00", 105)
        val badClock = JournalLeg("2027-01-15", "IST", "BEG", "TK1081", "27:87", 105)
        val password = "skyobs-e01-password-2027"

        assertEquals("day", JournalBackup.validateRowReason(badDate))
        assertEquals("clock", JournalBackup.validateRowReason(badClock))
        assertNull(JournalBackup.validateRowReason(good))

        // Encode rejects impossible dates and invalid clock times before writing
        assertTrue(runCatching { JournalBackup.encode(listOf(badDate), password) }.isFailure)
        assertTrue(runCatching { JournalBackup.encode(listOf(good, badClock), password) }.isFailure)

        // Valid rows round-trip cleanly via both decode and decodeDetailed
        val validBytes = JournalBackup.encode(listOf(good), password)
        assertEquals(listOf(good), JournalBackup.decode(validBytes, password))
        val detailed = JournalBackup.decodeDetailed(validBytes, password)
        assertEquals(listOf(good), detailed.valid)
        assertTrue(detailed.invalid.isEmpty())
        assertEquals(0, detailed.duplicatesSkipped)
    }

    @Test fun e03CrossPlatformWebAndMixedSkyobsCompatibilityAndConflicts() {
        val gson = com.google.gson.Gson()
        // 1. Legacy Web JSON stored locally with future/landing and missing number recovers cleanly via readJournalLeg
        val webPast = readJournalLeg("""{"day":"2026-12-31","from":"JFK","to":"IST","clock":"20:00","future":false,"minutes":600}""", gson)
        assertNotNull(webPast)
        assertEquals(false, webPast!!.planned)
        assertEquals("", webPast.number)

        val webPlan = readJournalLeg("""{"day":"2027-01-01","from":"JFK","to":"IST","number":"TK2","clock":"20:00","landing":"06:00","future":true,"minutes":600}""", gson)
        assertNotNull(webPlan)
        assertEquals(true, webPlan!!.planned)
        assertEquals("06:00", webPlan.arrivalClock)

        // 2. Mixed conflicting row (planned vs future, arrivalClock vs landing) resolves deterministically to planned/arrivalClock
        val conflicts = mutableListOf<JournalBackup.FieldConflict>()
        val mixedObj = com.google.gson.JsonParser.parseString(
            """{"day":"2027-01-02","from":"JFK","to":"IST","number":"TK2","clock":"20:00","planned":true,"future":false,"arrivalClock":"06:00","landing":"07:30"}"""
        ).asJsonObject
        val resolved = JournalBackup.parseCompatLeg(mixedObj, 1, conflicts)
        assertNotNull(resolved)
        assertEquals(true, resolved!!.planned)
        assertEquals("06:00", resolved.arrivalClock)
        assertEquals(2, conflicts.size)

        // 3. Android encode writes BOTH planned/arrivalClock AND Web-compatible future/landing across 2 cycles
        val androidRows = listOf(
            JournalLeg("2026-12-31", "JFK", "IST", "TK2", "20:00", 600, planned = false),
            JournalLeg("2027-01-01", "JFK", "IST", "TK2", "20:00", 600, planned = true, arrivalClock = "06:00"),
        )
        val password = "wave-e-e03-android-2027"
        var current = androidRows
        repeat(2) {
            val encoded = JournalBackup.encode(current, password)
            current = JournalBackup.decode(encoded, password)
            assertEquals(androidRows, current)
        }
    }

    @Test fun e05AndE06StrictDurationDateClockAndErrorClassification() {
        val good = JournalLeg("2028-02-29", "JFK", "IST", "TK2", "20:00", 600, planned = false)
        assertNull(JournalBackup.validateRowReason(good))
        assertEquals("day", JournalBackup.validateRowReason(good.copy(day = "2027-02-29")))
        assertEquals("day", JournalBackup.validateRowReason(good.copy(day = "2027-02-31")))
        assertEquals("clock", JournalBackup.validateRowReason(good.copy(clock = "27:87")))
        assertEquals("arrivalClock", JournalBackup.validateRowReason(good.copy(arrivalClock = "99:99")))
        assertEquals("minutes", JournalBackup.validateRowReason(good.copy(minutes = -10)))
        assertEquals("minutes", JournalBackup.validateRowReason(good.copy(minutes = 2000)))
        assertNull(JournalBackup.validateRowReason(good.copy(minutes = null)))
        assertNull(JournalBackup.validateRowReason(good.copy(minutes = 0)))

        // Year review & CSV export ignore invalid negative / out-of-range durations
        val registry = mapOf(
            "JFK" to AirportEntry("JFK", "KJFK", "JFK", "JFK", "New York", "New York", "US", 40.64, -73.78, timeZoneId = "UTC"),
            "IST" to AirportEntry("IST", "LTFM", "IST", "IST", "Istanbul", "Istanbul", "TR", 41.26, 28.74, timeZoneId = "UTC"),
        )
        val review = buildYearReviewData(
            listOf(good, good.copy(day = "2026-12-30", minutes = -10), good.copy(day = "2026-12-29", minutes = 2000), good.copy(day = "2026-12-28", minutes = null)),
            "2026–2028",
            registry,
        )
        assertEquals(600L, review.totalMinutes)

        // Encrypt raw JSON with string minutes "60", negative -10, invalid landing "99:99", and invalid leap date 2027-02-29
        val password = "wave-e-e05-e06-android-2027"
        fun encryptRaw(jsonText: String): ByteArray {
            val header = "SkyObs01".toByteArray(Charsets.US_ASCII)
            val salt = ByteArray(16) { (it + 1).toByte() }
            val iv = ByteArray(12) { (it + 2).toByte() }
            val spec = javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, 600_000, 256)
            val key = javax.crypto.spec.SecretKeySpec(
                javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded,
                "AES",
            )
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key, javax.crypto.spec.GCMParameterSpec(128, iv))
            cipher.updateAAD(header)
            return header + salt + iv + cipher.doFinal(jsonText.toByteArray(Charsets.UTF_8))
        }

        val rawMixed = encryptRaw(
            """[
              {"day":"2028-02-29","from":"JFK","to":"IST","number":"TK2","clock":"20:00","minutes":0,"planned":false},
              {"day":"2026-12-31","from":"JFK","to":"IST","number":"TK2","clock":"20:00","landing":"99:99","minutes":600},
              {"day":"2026-12-31","from":"JFK","to":"IST","number":"TK2","clock":"20:00","minutes":"60"},
              {"day":"2026-12-31","from":"JFK","to":"IST","number":"TK2","clock":"20:00","minutes":-10},
              {"day":"2027-02-29","from":"JFK","to":"IST","number":"TK2","clock":"20:00","minutes":600}
            ]"""
        )
        assertTrue(runCatching { JournalBackup.decode(rawMixed, password) }.isFailure)
        val detailed = JournalBackup.decodeDetailed(rawMixed, password)
        assertEquals(1, detailed.valid.size)
        assertEquals("2028-02-29", detailed.valid.single().day)
        assertNull(detailed.valid.single().minutes)
        assertEquals(
            listOf(2 to "landing", 3 to "minutes", 4 to "minutes", 5 to "day"),
            detailed.invalid.map { it.line to it.reason },
        )

        // Distinct error classification: format vs password vs decrypted corrupted/empty JSON
        val badFormatErr = runCatching { JournalBackup.decodeDetailed(ByteArray(60), password) }.exceptionOrNull()!!
        assertEquals("format", JournalBackup.classifyDecodeError(badFormatErr))

        val badPassErr = runCatching { JournalBackup.decodeDetailed(rawMixed, "wrong-password-2027") }.exceptionOrNull()!!
        assertEquals("password", JournalBackup.classifyDecodeError(badPassErr))

        val badJsonErr = runCatching { JournalBackup.decodeDetailed(encryptRaw("{corrupted"), password) }.exceptionOrNull()!!
        assertEquals("data", JournalBackup.classifyDecodeError(badJsonErr))

        val emptyJsonErr = runCatching { JournalBackup.decodeDetailed(encryptRaw("[]"), password) }.exceptionOrNull()!!
        assertEquals("data", JournalBackup.classifyDecodeError(emptyJsonErr))
    }

    @Test fun e01AndE09IndexedDedupeDisputedMatchesAnd5000Scaling() {
        val past = JournalLeg("2026-12-31", "JFK", "IST", "TK2", "20:00", 600, planned = false)

        // 1. E01: intra-batch exact duplicate (even with different optional model) collapses to 1
        val batchDup = dedupeJournalImport(emptyList(), listOf(past, past.copy(model = "B77W")))
        assertEquals(1, batchDup.added.size)
        assertEquals(1, batchDup.duplicatesInBatch)
        assertTrue(batchDup.disputed.isEmpty())

        // 2. E01: two real flights on same route & day with different numbers and clocks are BOTH kept
        val morning = JournalLeg("2027-01-15", "IST", "JFK", "TK1", "08:30", 600, planned = false)
        val evening = JournalLeg("2027-01-15", "IST", "JFK", "TK11", "19:15", 600, planned = false)
        val twoFlights = dedupeJournalImport(emptyList(), listOf(morning, evening))
        assertEquals(2, twoFlights.added.size)
        assertEquals(0, twoFlights.duplicatesTotal)
        assertTrue(twoFlights.disputed.isEmpty())

        // 3. E01: disputed matches (conflicting flight number at same clock, conflicting clock for same number, ambiguous blank clock)
        val diffNumSameClock = JournalLeg("2027-01-15", "IST", "JFK", "TK99", "08:30", 600, planned = false)
        val sameNumDiffClock = JournalLeg("2027-01-15", "IST", "JFK", "TK1", "12:00", 600, planned = false)
        val ambiguousNoClock = JournalLeg("2027-01-15", "IST", "JFK", "", null, 600, planned = false)
        val disp = dedupeJournalImport(listOf(morning, evening), listOf(diffNumSameClock, sameNumDiffClock, ambiguousNoClock))
        assertTrue(disp.added.isEmpty())
        assertEquals(0, disp.duplicatesTotal)
        assertEquals(3, disp.disputed.size)

        // 4. E01: JournalBackup.decodeDetailed uses route-indexed alsoMatches dedupe and reports disputedCount
        val password = "wave-e-e01-android-2027"
        val encodedWithDupAndDispute = JournalBackup.encode(
            listOf(morning, morning.copy(model = "A359"), evening, diffNumSameClock),
            password,
        )
        val det = JournalBackup.decodeDetailed(encodedWithDupAndDispute, password)
        assertEquals(2, det.valid.size)
        assertEquals(1, det.duplicatesSkipped)
        assertEquals(1, det.disputedCount)

        // 5. E09: deterministic O(N) comparison counter across 500, 1000, 2500, 5000 unique dates
        val baseDate = LocalDate.of(2010, 1, 1)
        for (n in listOf(500, 1000, 2500, 5000)) {
            val rows = List(n) { i ->
                JournalLeg(baseDate.plusDays(i.toLong()).toString(), "JFK", "IST", "TK2", "20:00", 600, planned = false)
            }
            var freshChecks = 0
            val fresh = dedupeJournalImport(emptyList(), rows) { a, b -> freshChecks++; a.alsoMatches(b) }
            assertEquals(n, fresh.added.size)
            assertEquals(0, freshChecks)

            var repeatChecks = 0
            val repeat = dedupeJournalImport(rows, rows) { a, b -> repeatChecks++; a.alsoMatches(b) }
            assertEquals(0, repeat.added.size)
            assertEquals(n, repeat.duplicatesExisting)
            assertEquals(n, repeatChecks)
        }
    }

    @Test fun e07AndE08ArchiveCandidateGatingAndStructuredCsvDiversion() {
        val now = java.time.Instant.parse("2027-01-02T12:00:00Z").toEpochMilli()
        val dep = FlightEndpoint(iata = "JFK", scheduled = "2027-01-01T10:00:00", scheduledUtc = "2027-01-01T10:00:00Z", timeZoneId = "UTC")
        val arrSched = FlightEndpoint(iata = "IST", scheduled = "2027-01-01T20:00:00", scheduledUtc = "2027-01-01T20:00:00Z", timeZoneId = "UTC")
        val arrActual = arrSched.copy(actual = "2027-01-01T20:00:00", actualUtc = "2027-01-01T20:00:00Z")

        val landed = TrackedFlight(id = "f1", flightNumber = "TK2", date = "2027-01-01", status = FlightStatus.ARRIVED, departure = dep, arrival = arrActual)
        val canceled = TrackedFlight(id = "f2", flightNumber = "TK4", date = "2027-01-01", status = FlightStatus.CANCELED, departure = dep, arrival = arrSched)
        val diverted = TrackedFlight(id = "f3", flightNumber = "TK6", date = "2027-01-01", status = FlightStatus.DIVERTED, departure = dep, arrival = arrSched)
        val unconfirmed = TrackedFlight(id = "f4", flightNumber = "TK8", date = "2027-01-01", status = FlightStatus.SCHEDULED, departure = dep, arrival = arrSched)
        val estimateOnly = landed.copy(id = "f5", flightNumber = "TK10", archivedByEstimate = true)

        // E07: regular journalEntry accepts ONLY confirmed landed flight
        assertNotNull(landed.journalEntry(now))
        assertNull(canceled.journalEntry(now))
        assertNull(diverted.journalEntry(now))
        assertNull(unconfirmed.journalEntry(now))
        assertNull(estimateOnly.journalEntry(now))

        // E07: disputedJournalEntry excludes CANCELED & already-confirmed landed, separates diverted vs unconfirmed
        assertNull(landed.disputedJournalEntry(now))
        assertNull(canceled.disputedJournalEntry(now))
        assertEquals("diverted", diverted.disputedJournalEntry(now)?.second)
        assertEquals("unconfirmed", unconfirmed.disputedJournalEntry(now)?.second)
        assertEquals("unconfirmed", estimateOnly.disputedJournalEntry(now)?.second)

        // E08: Flighty CSV with Diverted To BEG stores structured divertedTo without polluting note or rewriting destination
        val zones = mapOf(
            "JFK" to AirportEntry("JFK", "KJFK", "JFK", "JFK", "New York", "New York", "US", 40.64, -73.78, timeZoneId = "America/New_York"),
            "IST" to AirportEntry("IST", "LTFM", "IST", "IST", "Istanbul", "Istanbul", "TR", 41.26, 28.74, timeZoneId = "Europe/Istanbul"),
            "BEG" to AirportEntry("BEG", "LYBE", "BEG", "BEG", "Belgrade", "Belgrade", "RS", 44.82, 20.30, timeZoneId = "Europe/Belgrade"),
        )
        val csv = listOf(
            "Date,Airline,Flight,From,To,Canceled,Diverted To,Gate Departure (Actual),Gate Arrival (Actual),Notes,Flight Flighty ID",
            "2026-12-31,TK,2,JFK,IST,false,BEG,2026-12-31T20:00,2027-01-01T14:00,Window seat,fl-div-1",
            "2026-12-30,TK,3,JFK,IST,true,,2026-12-30T20:00,,,fl-can-1",
        ).joinToString("\n")
        val parsed = parseMyFr24(csv, LocalDate.of(2027, 1, 2), emptyList(), zones::get)
        assertEquals(1, parsed.rows.size)
        assertEquals(1, parsed.skipped)
        val divLeg = parsed.rows.single()
        assertEquals("IST", divLeg.to)
        assertEquals("BEG", divLeg.divertedTo)
        assertNull(divLeg.plannedTo)
        assertEquals("Window seat", divLeg.note)

        // Explicit confirmation toggles destination to BEG while retaining plannedTo = IST
        val confirmedDiv = divLeg.applyDiversionChoice(true)
        assertEquals("BEG", confirmedDiv.to)
        assertEquals("IST", confirmedDiv.plannedTo)
        assertEquals("BEG", confirmedDiv.divertedTo)
        assertEquals("Window seat", confirmedDiv.note)
        assertTrue(confirmedDiv.diversionNotice()!!.contains("BEG"))
        assertTrue(confirmedDiv.diversionNotice()!!.contains("IST"))

        val keptOrig = confirmedDiv.applyDiversionChoice(false)
        assertEquals("IST", keptOrig.to)
        assertNull(keptOrig.plannedTo)
        assertEquals("BEG", keptOrig.divertedTo)

        // CSV round-trip preserves divertedTo, plannedTo, and clean user note
        val reimported = parseMyFr24(exportJournal(listOf(confirmedDiv)), LocalDate.of(2027, 1, 2), emptyList(), zones::get).all.single()
        assertEquals("BEG", reimported.to)
        assertEquals("BEG", reimported.divertedTo)
        assertEquals("IST", reimported.plannedTo)
        assertEquals("Window seat", reimported.note)
    }
}
