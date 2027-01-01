package com.skyguard.flight

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class InsightTest {
    private fun obj(raw: String) = JsonParser.parseString(raw).asJsonObject
    @Test fun schemaAndFacts() {
        val flight = InsightTarget("TK2","2026-12-31","JFK","IST")
        assertNull(insightArgs(obj("""{"type":"object","properties":{"fnum":{"type":"string"}},"required":["unknown"]}"""),flight))
        assertEquals(mapOf("rate" to 84.0,"delay" to 13.0),insightFacts(Insight.PUNCTUAL,
            obj("""{"structuredContent":{"onTimeRate":0.84,"avgDelayMinutes":13}}""")))
        assertEquals(mapOf("wifi" to 1.0),insightFacts(Insight.SERVICE,
            obj("""{"content":[{"text":"{\"wifi\":true}"}]}""")))
        assertEquals(mapOf("visibility" to 5400.0),insightFacts(Insight.BRIEF,
            obj("""{"structuredContent":{"visibilityM":5400,"windSpeed":50}}""")))
    }

    @Test fun cacheAndStop() = runBlocking {
        var now=100L
        val cache=InsightCache { now }
        val target=InsightTarget(station="IST")
        var calls=0
        suspend fun read(account:String) = cache.load(account, Insight.OPERATIONS,target) { method,_ ->
            calls++
            if(account=="denied") VariFlightDirectResult(null,403)
            else VariFlightDirectResult(obj(if(method=="tools/list")
                """{"tools":[{"name":"getAirportOperationOverview","inputSchema":{"type":"object","properties":{"airportCode":{"type":"string"}}}}]}"""
                else """{"structuredContent":{"cancelCount":0}}"""),200)
        }
        assertEquals(0.0,read("first")?.get("cancel"))
        read("first")
        assertEquals(2,calls)
        now+=1800000
        read("first")
        assertEquals(3,calls)
        read("second")
        assertEquals(5,calls)
        assertNull(read("denied"))
        assertNull(read("denied"))
        assertEquals(6,calls)
    }

    @Test fun catalogAllowlistAndSharedCache() = runBlocking {
        var now = 1_000L
        val cache = InsightCache { now }
        var listCalls = 0
        var toolCalls = 0
        val req: suspend (String, Map<String, Any>) -> VariFlightDirectResult<com.google.gson.JsonObject> = { method, _ ->
            if (method == "tools/list") {
                listCalls++
                VariFlightDirectResult(obj("""{"tools":[
                    {"name":"getFlightStatus","inputSchema":{"type":"object","properties":{"fnum":{"type":"string"}}}},
                    {"name":"getFlightServiceProfile","inputSchema":{"type":"object","properties":{"fnum":{"type":"string"}}}},
                    {"name":"getAircraftRotation","inputSchema":{"type":"object","properties":{"fnum":{"type":"string"}}}},
                    {"name":"getAirportFlightBoard","inputSchema":{"type":"object","properties":{"local":{"type":"string"}}}},
                    {"name":"flight_order_pay","inputSchema":{"type":"object","properties":{}}},
                    {"name":"queryUserFutureTrip","inputSchema":{"type":"object","properties":{}}}
                ]}"""), 200)
            } else {
                toolCalls++
                VariFlightDirectResult(obj("""{"structuredContent":{"hasWifi":true}}"""), 200)
            }
        }
        val report = cache.catalog("acct-5000", req)!!
        assertEquals(6, report.totalTools)
        assertEquals(4, report.supportedCount)
        assertFalse("flight_order_pay" in report.availableTools)
        assertFalse("queryUserFutureTrip" in report.availableTools)
        // Reuses the 24h tools/list cache when loading an insight immediately after inspecting catalog
        val facts = cache.load("acct-5000", Insight.SERVICE, InsightTarget("TK2", "2026-12-31", "JFK", "IST"), req)
        assertEquals(1.0, facts?.get("wifi"))
        assertEquals(1, listCalls)
        assertEquals(1, toolCalls)
        val formatted = formatMcpCatalogReport(report)
        assertTrue(formatted, formatted.contains("4") && formatted.contains("(1/2)") && formatted.contains("(0/10)"))
    }

    @Test fun phase3TrackPlanBRotationStrategyAndFallbacks() = runBlocking {
        var now = 10_000L
        val cache = InsightCache { now }
        val calledTools = mutableListOf<String>()
        val target = InsightTarget("TK2", "2027-03-10", "JFK", "IST", reg = "TC-LGA")
        val trackPoints = (0 until 200).joinToString(",") { i ->
            """{"lat":${40.6 + i * 0.01},"lon":${-73.7 + i * 0.5},"altFt":${30000 + i * 20},"speedKt":480,"time":"2027-03-10 12:${"%02d".format(i % 60)}"}"""
        }
        val req: suspend (String, Map<String, Any>) -> VariFlightDirectResult<com.google.gson.JsonObject> = { method, params ->
            if (method == "tools/list") {
                VariFlightDirectResult(obj("""{"tools":[
                    {"name":"getFlightTrackLine","inputSchema":{"type":"object","properties":{"fnum":{"type":"string"},"date":{"type":"string"}},"required":["fnum"]}},
                    {"name":"getFlightList","inputSchema":{"type":"object","properties":{"dep":{"type":"string"},"arr":{"type":"string"},"date":{"type":"string"}},"required":["dep","arr"]}},
                    {"name":"getFlightByAircraftNumber","inputSchema":{"type":"object","properties":{"aircraftNumber":{"type":"string"},"date":{"type":"string"}},"required":["aircraftNumber"]}},
                    {"name":"getAirportStrategy","inputSchema":{"type":"object","properties":{"airportCode":{"type":"string"}},"required":["airportCode"]}},
                    {"name":"flight_order_pay","inputSchema":{"type":"object","properties":{}}}
                ]}"""), 200)
            } else {
                val toolName = params["name"] as String
                calledTools += toolName
                val body = when (toolName) {
                    "getFlightTrackLine" -> """{"structuredContent":{"points":[{"lat":0,"lon":0},{"lat":999,"lon":10},$trackPoints]}}"""
                    "getFlightList" -> """{"structuredContent":{"list":[
                        {"FlightNo":"TK2","FlightDepcode":"JFK","FlightArrcode":"IST","FlightDeptimePlanDate":"2027-03-10 18:00","FlightState":"Cancel"},
                        {"FlightNo":"TK12","FlightDepcode":"JFK","FlightArrcode":"IST","FlightDeptimePlanDate":"2027-03-10 20:15","FlightArrtimePlanDate":"2027-03-11 13:05","FlightState":"Schedule"},
                        {"FlightNo":"DL72","FlightDepcode":"JFK","FlightArrcode":"IST","FlightDeptimePlanDate":"2027-03-10 19:00","FlightArrtimePlanDate":"2027-03-11 11:45","FlightState":"Delay"},
                        {"FlightNo":"UA99","FlightDepcode":"JFK","FlightArrcode":"IST","FlightDeptimePlanDate":"2027-03-10 21:00","FlightState":"Cancel"}
                    ]}}"""
                    "getFlightByAircraftNumber" -> """{"structuredContent":{"list":[
                        {"FlightNo":"TK1","FlightDepcode":"IST","FlightArrcode":"JFK","FlightDeptimePlanDate":"2027-03-10 08:30","FlightArrtimePlanDate":"2027-03-10 12:15","FlightState":"Arrival","AircraftNumber":"TC-LGA"},
                        {"FlightNo":"TK2","FlightDepcode":"JFK","FlightArrcode":"IST","FlightDeptimePlanDate":"2027-03-10 18:00","FlightArrtimePlanDate":"2027-03-11 10:45","FlightState":"Schedule","AircraftNumber":"TC-LGA"}
                    ]}}"""
                    "getAirportStrategy" -> """{"structuredContent":{"summary":"<b>Terminal 1</b> metro M11 runs every 20 min.\n<script>alert(1)</script>","url":"javascript:alert(1)","guideUrl":"https://www.istairport.com/en/airport/airport-transportation"}}"""
                    else -> "{}"
                }
                VariFlightDirectResult(obj(body), 200)
            }
        }
        // 1. Track falls back to getFlightTrackLine, filters invalid coords, downsamples 200 -> 120
        val trackPayload = cache.loadPayload("pro-acct", Insight.TRACK, target, req)!!
        assertEquals("getFlightTrackLine", calledTools.last())
        assertEquals(120, trackPayload.track?.points?.size)
        assertEquals(200, trackPayload.track?.totalPoints)
        assertTrue((trackPayload.track?.maxAltitudeM ?: 0) > 10_000)
        assertTrue((trackPayload.track?.maxSpeedKmh ?: 0) in 880..900)
        // Cached within 5 min
        assertEquals(trackPayload, cache.loadPayload("pro-acct", Insight.TRACK, target, req))
        assertEquals(1, calledTools.count { it == "getFlightTrackLine" })
        // Refreshes after 5 min
        now += 300_000L
        cache.loadPayload("pro-acct", Insight.TRACK, target, req)
        assertEquals(2, calledTools.count { it == "getFlightTrackLine" })

        // 2. Plan B excludes current flight TK2 & cancelled UA99, sorted chronologically (DL72 then TK12)
        val planB = cache.loadPayload("pro-acct", Insight.PLAN_B, target, req)!!
        assertEquals(listOf("DL72", "TK12"), planB.flights.map { it.number })
        assertEquals(listOf("delayed", "scheduled"), planB.flights.map { it.statusKey })

        // 3. Rotation falls back to getFlightByAircraftNumber using registration
        val rotation = cache.loadPayload("pro-acct", Insight.ROTATION, target, req)!!
        assertEquals("getFlightByAircraftNumber", calledTools.last())
        assertEquals(listOf("TK1", "TK2"), rotation.flights.map { it.number })
        assertEquals("TC-LGA", rotation.flights.first().registration)

        // 4. Strategy strips HTML tags, rejects javascript: URL, keeps https:// guideUrl, caches 24h
        val strategyTarget = InsightTarget(station = "IST")
        val strategy = cache.loadPayload("pro-acct", Insight.STRATEGY, strategyTarget, req)!!
        assertEquals("https://www.istairport.com/en/airport/airport-transportation", strategy.strategy?.guideUrl)
        assertTrue(strategy.strategy?.highlights?.any { "Terminal 1" in it && "<" !in it } == true)
        assertNull(sanitizeHttpsGuideUrl("http://example.com/map"))
        assertNull(sanitizeHttpsGuideUrl("javascript:alert(1)"))
        now += 3_600_000L
        cache.loadPayload("pro-acct", Insight.STRATEGY, strategyTarget, req)
        assertEquals(1, calledTools.count { it == "getAirportStrategy" })

        // 5. GeoJSON LineString track parser
        val geoTrack = parseInsightTrack(obj("""{"structuredContent":{"type":"LineString","coordinates":[[-73.77,40.64,1000],[-30.0,51.2,11000],[28.75,41.27,500]]}}"""))
        assertEquals(3, geoTrack?.points?.size)
        assertEquals(11000, geoTrack?.maxAltitudeM)

        // 6. Plan B client message localized cleanly across all 10 locales
        val prevLocale = java.util.Locale.getDefault()
        try {
            for (tag in listOf("ru", "en", "de", "es", "hr", "bs", "sr-Latn", "sr", "cnr-Latn", "cnr-Cyrl")) {
                java.util.Locale.setDefault(java.util.Locale.forLanguageTag(tag))
                val msg = formatPlanBClientMessage(target, planB.flights)
                assertTrue("$tag missing route", "JFK → IST" in msg)
                assertTrue("$tag missing flights", "DL72" in msg && "TK12" in msg)
                if (tag != "ru" && tag != "sr" && tag != "cnr-Cyrl") {
                    assertFalse("$tag leaked Cyrillic: $msg", Regex("[а-яА-ЯёЁ]").containsMatchIn(msg))
                }
            }
        } finally {
            java.util.Locale.setDefault(prevLocale)
        }
    }

    @Test fun codex4049AuditFixesPlanBTrackDedupScriptStripAndCacheKey() = runBlocking {
        var now = 50_000L
        val cache = InsightCache { now }
        val targetWithReg = InsightTarget("TK2", "2027-03-10", "JFK", "IST", reg = "TC-LGA")
        val targetNoReg = InsightTarget("TK2", "2027-03-10", "JFK", "IST")

        // P2-02: SERVICE cached with reg is hit by peek without reg, and rejected for different owner
        val req: suspend (String, Map<String, Any>) -> VariFlightDirectResult<com.google.gson.JsonObject> = { method, _ ->
            if (method == "tools/list") {
                VariFlightDirectResult(obj("""{"tools":[{"name":"getFlightServiceProfile","inputSchema":{"type":"object","properties":{"fnum":{"type":"string"}},"required":["fnum"]}}]}"""), 200)
            } else {
                VariFlightDirectResult(obj("""{"structuredContent":{"hasWifi":true}}"""), 200)
            }
        }
        cache.loadPayload("acct-1", Insight.SERVICE, targetWithReg, req)
        assertEquals(1.0, cache.peek(Insight.SERVICE, targetNoReg, account = "acct-1")?.get("wifi"))
        assertNull(cache.peek(Insight.SERVICE, targetNoReg, account = "acct-2"))

        // P1-08: structuredContent + content[].text does NOT duplicate points
        val dupTrack = parseInsightTrack(obj("""{
            "structuredContent":{"type":"LineString","coordinates":[[-73.7,40.6,1000],[28.7,41.2,500]]},
            "content":[{"text":"{\"type\":\"LineString\",\"coordinates\":[[-73.7,40.6,1000],[28.7,41.2,500]]}"}]
        }"""))
        assertEquals(2, dupTrack?.points?.size)
        assertEquals(2, dupTrack?.totalPoints)

        // P1-07: Plan B filters TK-0002, wrong route, wrong date, Russian cancelled & already departed
        val planB = insightPayload(
            Insight.PLAN_B,
            obj("""{"structuredContent":{"list":[
                {"FlightNo":"TK-0002","FlightDepcode":"JFK","FlightArrcode":"IST","FlightDeptimePlanDate":"2027-03-10 18:00","FlightState":"Schedule"},
                {"FlightNo":"TK3","FlightDepcode":"FRA","FlightArrcode":"MAD","FlightDeptimePlanDate":"2027-03-10 19:00","FlightState":"Schedule"},
                {"FlightNo":"TK4","FlightDepcode":"JFK","FlightArrcode":"IST","FlightDeptimePlanDate":"2027-03-10 19:30","FlightState":"Отменён"},
                {"FlightNo":"TK5","FlightDepcode":"JFK","FlightArrcode":"IST","FlightDeptimePlanDate":"2027-03-11 19:30","FlightState":"Schedule"},
                {"FlightNo":"TK6","FlightDepcode":"JFK","FlightArrcode":"IST","FlightDeptimePlanDate":"2027-03-10 10:00","FlightState":"Departed"},
                {"FlightNo":"TK12","FlightDepcode":"JFK","FlightArrcode":"IST","FlightDeptimePlanDate":"2027-03-10 20:15","FlightState":"Schedule"}
            ]}}"""),
            targetNoReg,
        )
        assertEquals(listOf("TK12"), planB.flights.map { it.number })

        // P2-04: <script> & <style> inner body removed cleanly
        val strat = parseInsightStrategy(obj("""{"structuredContent":{"summary":"<script>evil()</script><style>.a{}</style>Terminal 1 metro M11"}}"""))
        assertEquals(listOf("Terminal 1 metro M11"), strat?.highlights)
    }

    @Test fun liveUniversalMcp4050EntityItemRiskComfortTrackLinesAndRotation() = runBlocking {
        // Real VariFlight Universal MCP entity/list envelopes captured from c-gw.variflight.com
        val ops = insightFacts(Insight.OPERATIONS, obj("""{"structuredContent":{"kind":"entity","item":{"statusInfo":{"onTimeRate":"87","cancelNum":3}}}}"""))
        assertEquals(87.0, ops["rate"])
        assertEquals(3.0, ops["cancel"])

        val brief = insightFacts(Insight.BRIEF, obj("""{"structuredContent":{"kind":"entity","item":{"genericWeather":{"temper":"9°","seefar":"10km","wind":"NW 18 km/h"}}}}"""))
        assertEquals(9.0, brief["temp"])
        assertEquals(10_000.0, brief["visibility"])
        assertEquals(5.0, brief["wind"])

        val svc = insightFacts(Insight.SERVICE, obj("""{"structuredContent":{"kind":"entity","item":{"comfortScore":86,"arrivalRemoteStandRate":0.25,"flightService":[{"fnum":"SU6428"}]}}}"""))
        assertEquals(86.0, svc["comfort"])
        assertEquals(25.0, svc["remoteStand"])

        val risk = insightFacts(Insight.PUNCTUAL, obj("""{"structuredContent":{"kind":"entity","item":{"analysis":{"risk":{"cancelRisk":"low","advisoryRisk":"high"}}}}}"""))
        assertEquals(0.0, risk["cancelRisk"])
        assertEquals(2.0, risk["advisoryRisk"])

        val trackDetail = parseInsightTrack(obj("""{"structuredContent":{"kind":"entity","item":{"lines":[{"lat":59.8,"lon":30.26,"height":1200,"speed":520,"timestamp":1767276000},{"lat":55.97,"lon":37.41,"height":400,"speed":310,"timestamp":1767280000}]}}}"""))
        assertEquals(2, trackDetail?.totalPoints)
        assertEquals(1200, trackDetail?.maxAltitudeM)
        assertEquals(520, trackDetail?.maxSpeedKmh)

        val trackLine = parseInsightTrack(obj("""{"structuredContent":{"kind":"list","items":[{"coordinates":"30.26,59.80;37.41,55.97"}]}}"""))
        assertEquals(2, trackLine?.totalPoints)

        val planB = insightPayload(
            Insight.PLAN_B,
            obj("""{"structuredContent":{"kind":"list","items":[{"fnum":"FV6518","dep":"LED","arr":"SVO","departurePlanTime":"2027-01-01 18:10:00","arrivalEstimateTime":"2027-01-01 19:45:00","flightStatus":"Schedule"}]}}"""),
            InsightTarget("SU6428", "2027-01-01", "LED", "SVO"),
        )
        assertEquals(1, planB.flights.size)
        assertEquals("18:10", planB.flights[0].depTime)
        assertEquals("19:45", planB.flights[0].arrTime)

        val rot = insightPayload(
            Insight.ROTATION,
            obj("""{"structuredContent":{"kind":"entity","item":{"fnum":"SU6428","aircraftNumber":"RA89113","predecessorFlights":[{"fnum":"SU6427","departureCode":"SVO","arrivalCode":"LED","aircraftNumber":"RA89113","departurePlanTimestamp":1767261600,"arrivalActualTimestamp":1767266400,"flightStatus":"Arrived"}],"currentFlight":{"fnum":"SU6428","departureCode":"LED","arrivalCode":"SVO","aircraftNumber":"RA89113","departurePlanTimestamp":1767272400,"arrivalEstimateTimestamp":1767277800,"flightStatus":"Delay"}}}}"""),
            InsightTarget("SU6428", "2027-01-01", "LED", "SVO"),
        )
        assertEquals(listOf("SU6427", "SU6428"), rot.flights.map { it.number })
        assertTrue(rot.flights.all { !it.depTime.isNullOrBlank() })

        // Empty strategy with Chinese JSON marker must NOT leak raw JSON prose
        val emptyStrat = parseInsightStrategy(obj("""{"content":[{"text":"Airport entry-card strategy: no data\n结果数据（JSON）：{\"kind\":\"entity\",\"item\":null}"}]}"""))
        assertNull(emptyStrat)

        // getAirportStrategy uses country ISO-2 code
        val stratArgs = insightArgs(
            obj("""{"type":"object","properties":{"country":{"type":"string"}},"required":["country"]}"""),
            InsightTarget(station = "BEG", country = "RS"),
            Insight.STRATEGY,
            "getAirportStrategy",
        )
        assertEquals(mapOf("country" to "RS"), stratArgs)

        // getFlightTrackLine uses flightStr format
        val lineArgs = insightArgs(
            obj("""{"type":"object","properties":{"flightStr":{"type":"string"}},"required":["flightStr"]}"""),
            InsightTarget("SU6428", "2027-01-01", "LED", "SVO"),
            Insight.TRACK,
            "getFlightTrackLine",
        )
        assertEquals(mapOf("flightStr" to "SU6428_LED_SVO_2027-01-01_0"), lineArgs)
    }
}
