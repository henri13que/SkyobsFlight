package com.skyguard.flight

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class ArchivedTrackTest {
    private val leg = ObservedLeg("AFR188", "ABCDEF", "LFPG", "VHHH", 10000, 13000, null)
    private fun row(time: Int, lat: Double = 48.0) = JsonParser.parseString("[$time,$lat,2.0]").asJsonArray
    private val track = ArchivedTrack("abcdef", "AFR188 ", 10000, 13000,
        listOf(row(10000), row(10100,48.1), row(12900), row(13000)))
    @Test fun coverageGaps() {
        assertEquals(11500L,leg.trackSecond(14000))
        assertEquals(listOf(2,2),track.segments(leg,14000).map { it.size })
        assertEquals(48.0,track.segments(leg,14000).first().first().lat,0.0)
    }
    @Test fun mismatchedIdentityAndTime() {
        assertTrue(track.copy(icao24="123456").segments(leg,14000).isEmpty())
        assertTrue(track.copy(callsign="AFR189").segments(leg,14000).isEmpty())
        assertTrue(track.copy(startTime=12000).segments(leg,14000).isEmpty())
        assertNull(leg.trackSecond(3000000))
    }
    @Test fun invalidPointBreaksTrack() {
        assertTrue(track.copy(path=listOf(row(10000),null,row(10100))).segments(leg,14000).isEmpty())
        assertTrue(track.copy(path=listOf(row(10000),row(10100, 88.0))).segments(leg,14000).isEmpty())
    }
}
