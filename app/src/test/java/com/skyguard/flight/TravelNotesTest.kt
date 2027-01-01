package com.skyguard.flight

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TravelNotesTest {
    @Test fun datesAndOffsets() {
        assertEquals(330,shiftMinutes(Instant.parse("2026-01-01T00:00:00Z"),"Europe/London","Asia/Kolkata"))
        assertEquals(270,shiftMinutes(Instant.parse("2026-07-01T00:00:00Z"),"Europe/London","Asia/Kolkata"))
        val today=LocalDate.parse("2026-12-31")
        assertFalse(underYear("2026",today))
        assertFalse(underYear("2025-12-31",today))
        assertTrue(underYear("2026-01-01",today))
        val t=Instant.parse("2026-03-21T02:00:00Z").toEpochMilli()
        assertTrue(windowEvent(t,t+28800000,0.0,0.0,0.0,10.0)?.rising==true)
    }
    @Test fun nightAtHighLatitude() {
        assertTrue(northernNight(Instant.parse("2026-12-20T00:00:00Z").toEpochMilli(),66.0,0.0))
        assertFalse(northernNight(Instant.parse("2026-06-20T12:00:00Z").toEpochMilli(),66.0,0.0))
    }
    @Test fun sampleCompatibility() {
        val old=SkySample("abc123",1000,0.0,0.0)
        assertNull(old.altitudeM)
        val points=listOf(old.copy(time=2000,altitudeM=900),old.copy(time=3000,altitudeM=800))
        assertNull(combineSamples(null,emptyList(),"abc123"))
        assertEquals(1,combineSamples(null,listOf(old),"abc123")?.size)
        assertEquals(listOf(900,800),combineSamples(null,points,"abc123")?.map { it.altitudeM })
        assertNull(combineSamples(null,points,"abc124"))
    }
}
