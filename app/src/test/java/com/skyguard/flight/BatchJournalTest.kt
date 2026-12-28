package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Test

class BatchJournalTest {
    @Test fun selectedOnce() {
        val a = JournalLeg("2026-01-01","BEG","TIV","JU1","15:00",45)
        val b = a.copy(day = "2026-01-02")
        assertEquals(listOf(a,b),selectedJournalLegs(listOf(a,a,b),setOf(a.key,b.key)))
    }
}
