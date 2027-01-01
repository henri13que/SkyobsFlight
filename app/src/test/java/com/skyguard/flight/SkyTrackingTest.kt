package com.skyguard.flight

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test
import retrofit2.http.GET

class SkyTrackingTest {
    private val now = 1_800_000_000_000L
    private fun endpoint(offset: Long) = FlightEndpoint(
        lat = 42.0, lon = 19.0, scheduledUtc = Instant.ofEpochMilli(now + offset).toString()
    )
    private val leg = TrackedFlight("test", "TK414", departure = endpoint(-60_000),
        arrival = endpoint(7_200_000), status = FlightStatus.EN_ROUTE)
    private val row = AdsbAircraftDto(hex = "abc123", flight = "THY414", lat = 42.0, lon = 19.0, seenPos = 1.0)
    private val point = row.toAdsbLolTelemetry(now)!!
    private val query = SkyQuery("callsign", "THY414")
    private fun select(vararg rows: AdsbAircraftDto) = leg.selectSkyFix(query, AirplanesLiveResponse(rows.toList()), true, now)

    @Test fun registrationEndpointAndOperationalPriority() {
        assertEquals("v2/registration/{reg}", AdsbFiApi::class.java.methods.single { it.name == "byRegistration" }.getAnnotation(GET::class.java)!!.value)
        assertEquals("THY8XZ", leg.copy(operationalCallsign = "THY8XZ").skyQueries(null).first().value)
        assertEquals(listOf(SkyQuery("hex", "abcdef")), leg.copy(manualModeS = "ABCDEF").skyQueries("123456"))
    }

    @Test fun unknownAircraftRequiresUniqueRecentReachableCallsign() {
        assertEquals("abc123", select(row)?.hex)
        assertNull(select(row, row.copy(hex = "abcdef")))
        assertNull(select(row.copy(flight = "THY999")))
        assertNull(select(row.copy(flight = null)))
        assertNull(select(row.copy(lat = 0.0)))
        assertNull(select(row.copy(seenPos = null, seen = 0.2)))
        assertNull(select(row.copy(seenPos = 121.0)))
        assertNull(leg.selectSkyFix(query, AirplanesLiveResponse(listOf(row), (now - 140000) / 1000.0), false, now))
    }

    @Test fun receiverNeverSuppliesPartialCoordinatesOrTrack() {
        val area = row.copy(lon = null, rrLat = 43.0, rrLon = 20.0, seen = 1.0)
        val fix = select(area)!!
        assertEquals(43.0, fix.point.lat, 0.001)
        assertEquals(20.0, fix.point.lon, 0.001)
        assertTrue(fix.point.receiverArea)
        val saved = leg.copy(aircraftModeS = fix.hex, live = fix.point)
        assertNull(saved.appendSample(fix.point))
        assertNull(saved.routeObservation(now))
        assertFalse(FlightPolling.detectLandingTrigger(saved, now))
    }

    @Test fun oldOpenSkyCannotHideRecentPrecisePosition() {
        val old = point.copy(source = OPEN_SKY_SOURCE, fetchedAt = now - 1200000)
        assertEquals(point, preferredPosition(old, point, now))
        assertEquals(point, preferredPosition(point, old, now))
    }

    @Test fun sameAircraftCanLoseCallsignBrieflyButCannotJumpOrChangeFlights() {
        val live = leg.copy(aircraftModeS = row.hex, live = point.copy(fetchedAt = now - 60_000))
        fun lookup(r: AdsbAircraftDto) = live.selectSkyFix(SkyQuery("hex", "abc123"), AirplanesLiveResponse(listOf(r)), true, now)
        assertNotNull(lookup(row.copy(flight = null)))
        assertNull(lookup(row.copy(flight = "THY999")))
        assertNull(lookup(row.copy(lat = 20.0)))
        assertNull(lookup(row.copy(hex = "aaaaaa")))
    }

    @Test fun accelerateOnlyTelemetryAndBackOffAfterMisses() {
        val state = FlightPollState(attemptedAt = now, openSkyAttemptedAt = now)
        assertEquals(now + 30000, FlightPolling.nextOpenSky(leg, state, now))
        assertFalse(FlightPolling.due(leg, state, now + 30000, false, economy = true))
        assertFalse(FlightPolling.due(leg, state, now + 30000, false, economy = false))
        val early = leg.copy(status = FlightStatus.EXPECTED, departure = endpoint(3600000))
        assertEquals(now + 2700000, FlightPolling.nextSkyWake(early, FlightPollState(), now))
        val tracked = leg.copy(live = point)
        assertEquals(180000L, FlightPolling.trackingInterval(tracked, now))
        assertEquals(listOf(30000L,60000L,120000L,180000L), (1..4).map {
            FlightPolling.trackingInterval(tracked.copy(skyAttempt = SkyAttempt(now, "empty", misses = it)), now)
        })
        assertNull(FlightPolling.nextSkyWake(leg.copy(status = FlightStatus.ARRIVED), state, now))
    }

    @Test fun variFlightCanBeSelectedIndependentlyOfStatusProviders() {
        val key = "test-only".repeat(3)
        for (play in listOf(true, false)) {
            val stored = Edition.keys(ApiKeys("", "", variFlightKey = key, oagKey = "test"), play)
            val vf = stored.forModules(setOf(AppModule.VARIFLIGHT), agent = false)
            assertTrue(vf.variFlightDirect != null && vf.oagKey.isBlank())
            assertNull(stored.forModules(setOf(AppModule.OAG), agent = true).variFlightDirect)
        }
    }

    @Test fun trackingMessagesFollowAppLanguageWithoutReloading() {
        val saved = appLanguageLocale
        try {
            val expected = listOf("Ищем самолёт", "Looking for the aircraft", "Tražimo zrakoplov", "Tražimo avion", "Tražimo avion", "Тражимо авион", "Tražimo avion", "Тражимо авион", "Flugzeug wird gesucht", "Buscando el avión")
            val tags = listOf("ru","en","hr","bs","bs-ME","sr-ME","sr-Latn","sr","de","es")
            val seeking = leg.copy(skyAttempt = SkyAttempt(now, "empty"))
            for ((i, tag) in tags.withIndex()) {
                appLanguageLocale = java.util.Locale.forLanguageTag(tag)
                assertEquals(tag, expected[i], seeking.trackingLabel(now))
                val labels = listOfNotNull(
                    seeking.copy(live = point, skyAttempt = SkyAttempt(now, "ok")).trackingLabel(now),
                    seeking.copy(live = point, skyAttempt = SkyAttempt(now, "ok", recovered = true)).trackingLabel(now),
                    seeking.copy(live = point, skyAttempt = SkyAttempt(now, "empty", misses = 1)).trackingLabel(now),
                    seeking.copy(skyAttempt = SkyAttempt(now, "quota")).trackingLabel(now),
                    tr("Найти через VariFlight", "Search with VariFlight"), tr("Поиск по номеру и дате через VariFlight. Запрос расходует лимит ключа.", "Search by flight number and date with VariFlight. Each search uses your key’s quota."), tr("Положение самолёта обновляется без VariFlight. Ручной поиск и уточнение данных расходуют лимит VariFlight.", "Position updates do not use VariFlight. Manual searches and detail checks use your VariFlight quota."), tr("Уточняем посадку", "Checking for touchdown"),
                )
                assertEquals(tag, 8, labels.distinct().size)
                assertTrue(tag, labels.none { it.isBlank() || it.contains("%s") })
            }
        } finally {
            appLanguageLocale = saved
        }
    }

    @Test fun automaticAirportBoardRoutingPrefersYandexAndFallsBackToVariFlightMcpToday() {
        assertEquals(AirportBoardRoute.YANDEX, chooseAirportBoardSource("IST", "TR", hasVariFlightUniversal = true, hasYandex = true, isToday = true))
        assertEquals(AirportBoardRoute.VARIFLIGHT_LIVE, chooseAirportBoardSource("IST", "TR", hasVariFlightUniversal = true, hasYandex = false, isToday = true))
        assertEquals(AirportBoardRoute.NONE, chooseAirportBoardSource("IST", "TR", hasVariFlightUniversal = true, hasYandex = false, isToday = false))
        assertEquals(AirportBoardRoute.YANDEX, chooseAirportBoardSource("SVO", "RU", hasVariFlightUniversal = true, hasYandex = true, isToday = true))
        assertEquals(AirportBoardRoute.VARIFLIGHT_LIVE, chooseAirportBoardSource("SVO", "RU", hasVariFlightUniversal = true, hasYandex = false, isToday = true))
        assertEquals(AirportBoardRoute.NONE, chooseAirportBoardSource("DXB", "AE", hasVariFlightUniversal = false, hasYandex = false, isToday = true))
    }

    @Test fun variFlightObservationSuppliesAircraftRegHexAndBaggageAndBoardMapsLiveFields() {
        val scheduled = leg.copy(
            departure = FlightEndpoint(iata = "IST", scheduled = "2026-12-30T10:00", timeZoneId = "Europe/Istanbul"),
            arrival = FlightEndpoint(iata = "CDG", scheduled = "2026-12-30T13:30", timeZoneId = "Europe/Paris"),
            status = FlightStatus.EXPECTED,
        )
        val obs = VariFlightObservation(
            observedAt = now / 1000L,
            scheduled = "2026-12-30 10:00:00",
            status = "Boarding",
            terminal = "I",
            gate = "B12",
            desk = "D10-D14",
            arrivalTerminal = "1",
            baggage = "Belt 7",
            aircraftReg = "TC-JOD",
            aircraftModeS = "4ba9c4",
        )
        val enriched = obs.applyTo(scheduled)
        assertEquals("TC-JOD", enriched.aircraftReg)
        assertEquals("4ba9c4", enriched.aircraftModeS)
        assertEquals("Belt 7", enriched.arrival?.baggageBelt)
        assertEquals("B12", enriched.departure?.displayGate)
        assertEquals(FlightStatus.BOARDING, enriched.status)

        val rowJson = com.google.gson.JsonParser.parseString(
            """{"FlightNo":"TK1825","FlightDepcode":"IST","FlightArrcode":"CDG","FlightDeptimePlanDate":"2026-12-30 10:00:00","FlightDeptimeReadyDate":"2026-12-30 10:25:00","FlightArrtimePlanDate":"2026-12-30 13:30:00","FlightState":"Delayed","FlightHTerminal":"I","BoardGate":"F4","AircraftNumber":"TC-LNC","Icao24":"4bb1c3","FlightCompany":"Turkish Airlines"}"""
        ).asJsonObject
        val boardItems = VariFlightDirectClient.mapBoardRows(listOf(rowJson), "IST", true, now)
        assertEquals(1, boardItems.size)
        val item = boardItems.single()
        assertTrue(item.fromVariFlightBoard)
        assertEquals("TK1825", item.number)
        assertEquals("F4", item.movement?.gate)
        assertEquals("I", item.movement?.terminal)
        assertEquals("TC-LNC", item.aircraft?.reg)
        assertEquals("4bb1c3", item.aircraft?.modeS)
    }

    @Test fun apiKeysBackupPreservesSeparateVariFlightApiAndMcpKeysPlusLegacyMigration() {
        val apiKey = "sk_api_testkey_1234567890"
        val mcpKey = "vf_usr_testkey_1234567890"
        val keys = ApiKeys(oagKey = "", rapidApi = "", yandex = "", variFlightKey = apiKey, variFlightMcpKey = mcpKey)
        val bytes = ApiKeysBackup.encode(keys, "skyobs-key-backup-test-2027")
        val decoded = ApiKeysBackup.decode(bytes, "skyobs-key-backup-test-2027")
        assertEquals(apiKey, decoded["variflight"]?.key)
        assertEquals(mcpKey, decoded["variflight_mcp"]?.key)
        val applied = ApiKeysBackup.applyImported(ApiKeys("", ""), decoded)
        assertEquals(apiKey, applied.variFlightKey)
        assertEquals(mcpKey, applied.variFlightMcpKey)
        assertFalse(applied.variFlightUseProxy)
        assertTrue(VariFlightDirectClient.hasUniversalStream(applied.variFlightMcpDirect))
        assertFalse(VariFlightDirectClient.hasUniversalStream(applied.variFlightAviationDirect))

        // Legacy backup that stored vf_usr_ under variflight auto-routes to variFlightMcpKey
        val legacyApplied = ApiKeysBackup.applyImported(
            ApiKeys("", ""),
            mapOf("variflight" to ApiKeysBackup.KeyEntry("vf_usr_legacy_1234567890")),
        )
        assertEquals("vf_usr_legacy_1234567890", legacyApplied.variFlightMcpKey)
        assertEquals("", legacyApplied.variFlightKey)
    }
}
