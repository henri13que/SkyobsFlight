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
}
