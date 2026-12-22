package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceFreshnessTest {
    @Test fun statusDistinguishesNoProviderNoMatchAndFailure() {
        assertEquals(SourceIssue.NOT_CONFIGURED, statusSourceIssue(false, emptyList()))
        assertEquals(SourceIssue.NO_DATA, statusSourceIssue(true, listOf(Fetch(emptyList<String>()))))
        assertEquals(SourceIssue.NO_DATA, statusSourceIssue(true, listOf(Fetch<String>(null, statusCode = 204))))
        assertEquals(SourceIssue.NO_DATA, statusSourceIssue(true, listOf(Fetch<String>(null, statusCode = 404))))
        assertEquals(SourceIssue.UNAVAILABLE, statusSourceIssue(true, listOf(Fetch<String>(null, statusCode = 429))))
        assertEquals(SourceIssue.UNAVAILABLE, statusSourceIssue(true, listOf(Fetch(emptyList<String>()), Fetch<String>(null))))
    }

    @Test fun statusStaysSavedAfterFailureAndRecoversWithoutChangingSchedule() {
        val current = TrackedFlight("test", "TK0001", statusUpdatedAt = 10_000, statusSource = "AeroDataBox")
        val failed = current.copy(statusIssue = SourceIssue.UNAVAILABLE)
        val schedule = TrackedFlight("test", "TK0001", scheduleUpdatedAt = 20_000, preferYandexSchedule = true)
        val merged = SkyGuardRepository.mergeFresh(failed, schedule)
        assertEquals(10_000L, merged.statusUpdatedAt)
        assertEquals("AeroDataBox", merged.statusSource)
        assertTrue(merged.isSavedStatus(20_000))
        val recovered = SkyGuardRepository.mergeFresh(merged, current.copy(statusUpdatedAt = 21_000))
        assertNull(recovered.statusIssue)
        assertFalse(recovered.isSavedStatus(21_000))
    }

    @Test fun statusFreshnessFollowsPollWindowAndFinalStatusDoesNotAgeOut() {
        val current = TrackedFlight("test", "TK0001", statusUpdatedAt = 10_000, statusSource = "AeroDataBox")
        val interval = requireNotNull(FlightPolling.intervalMillis(current, 10_000))
        assertFalse(current.isSavedStatus(10_000 + interval - 1))
        assertTrue(current.isSavedStatus(10_000 + interval))
        assertFalse(current.copy(status = FlightStatus.ARRIVED).isSavedStatus(10_000 + interval))
    }

    @Test fun weatherFailureUsesOriginalReceiptAndExpiresAfterThreeHours() {
        val receipt = 100_000L
        val fresh = weatherReading(receipt, null, receipt)
        assertFalse(fresh.isSaved(receipt + WEATHER_INTERVAL_MS - 1))
        assertTrue(fresh.isSaved(receipt + WEATHER_INTERVAL_MS))
        val saved = weatherReading(receipt, SourceIssue.UNAVAILABLE, receipt + WEATHER_MAX_AGE_MS)
        assertEquals(receipt, saved.receivedAt)
        assertTrue(saved.isSaved(receipt))
        assertFalse(saved.isExpired(receipt + WEATHER_MAX_AGE_MS))
        assertTrue(saved.isExpired(receipt + WEATHER_MAX_AGE_MS + 1))
        val expired = weatherReading(receipt, SourceIssue.UNAVAILABLE, receipt + WEATHER_MAX_AGE_MS + 1)
        assertNull(expired.receivedAt)
        assertEquals(SourceIssue.UNAVAILABLE, expired.issue)
        assertEquals(SourceIssue.NO_DATA, weatherReading(null, null, receipt).issue)
    }
}
